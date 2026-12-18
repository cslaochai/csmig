package com.mig.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.config.GatewayConfig;
import com.mig.entity.GatewayLog;
import com.mig.entity.SignLog;
import com.mig.mapper.GatewayLogMapper;
import com.mig.mapper.SignLogMapper;
import com.mig.support.StandardHeaderAssembler;
import com.mig.vo.SignStatusVO;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 医保签到会话（9001 签到 / 9002 签退）。
 *
 * <p>为什么要有它：国标报文头第 17 位 {@code sign_no} 由签到下发，之后每笔交易都要带；
 * 规范原文要求「建立安全会话通道后才能调用其他交易接口，签退后不允许再调用」。
 * 没有签到，第一笔业务就会被局端退回，而且错误信息通常只说流水号无效。
 *
 * <p>谁在签：没有人点按钮。三个入口——
 * ① 网关启动时（ApplicationReady，只在本日会话无效时签）；
 * ② 每日 06:30 定时；
 * ③ 营业时段每 5 分钟巡检补签。
 * 签到成功后 {@code sign_no} 进内存并注入报文头；连续失败达上限就停手等人处理，
 * 不再每 5 分钟往库里刷一条失败流水。
 *
 * <p>会话是内存态、历史进 mip_sign_log：重启后先按当日最后一条成功签到恢复，
 * 恢复不了才重签，避免无意义地重复签到。
 */
@Slf4j
@Service
public class SignService {

    public static final String SIGN_IN = "9001";
    public static final String SIGN_OUT = "9002";

    /** 连续失败上限：达到就停止自动重签，等人处理 */
    private static final int MAX_FAIL_STREAK = 5;

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final GatewayForwardService forwardService;
    private final SignLogMapper signLogMapper;
    private final GatewayLogMapper gatewayLogMapper;
    private final GatewayConfig.SignProps props;
    private final GatewayConfig.HeadProps headProps;
    private final StandardHeaderAssembler headerAssembler;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private volatile String signNo;
    private volatile LocalDate signDate;
    private volatile boolean signedOut = true;
    private volatile LocalDateTime signedAt;
    private volatile int failStreak = 0;

    public SignService(GatewayForwardService forwardService,
                       SignLogMapper signLogMapper,
                       GatewayLogMapper gatewayLogMapper,
                       GatewayConfig.SignProps props,
                       GatewayConfig.HeadProps headProps,
                       StandardHeaderAssembler headerAssembler) {
        this.forwardService = forwardService;
        this.signLogMapper = signLogMapper;
        this.gatewayLogMapper = gatewayLogMapper;
        this.props = props;
        this.headProps = headProps;
        this.headerAssembler = headerAssembler;
    }

    @PostConstruct
    public void init() {
        headerAssembler.setSignNoSupplier(this::currentSignNo);
        warmUp();
    }

    /** 重启后按当日最后一条成功签到恢复会话，恢复不了就等启动签到去签 */
    private void warmUp() {
        try {
            SignLog last = signLogMapper.selectOne(Wrappers.<SignLog>lambdaQuery()
                    .eq(SignLog::getSignType, SIGN_IN)
                    .eq(SignLog::getSignDate, LocalDate.now())
                    .eq(SignLog::getSuccess, 1)
                    .orderByDesc(SignLog::getId)
                    .last("LIMIT 1"));
            if (last != null && last.getSignNo() != null && !last.getSignNo().isBlank()) {
                signNo = last.getSignNo();
                signDate = last.getSignDate();
                signedAt = last.getSignTime();
                signedOut = false;
                log.info("[签到] 恢复当日会话 sign_no={}（{}）", signNo, signedAt);
            }
        } catch (Exception e) {
            log.warn("[签到] 恢复当日会话失败，改由启动签到重建：{}", e.getMessage());
        }
    }

    /** 当前是否持有一个有效的当日会话 */
    public boolean isSessionValid() {
        return props.isEnabled()
                && signNo != null
                && !signedOut
                && LocalDate.now().equals(signDate);
    }

    /** 报文头取 sign_no 的唯一来源：会话无效就返回 null，由装配器留空 */
    public String currentSignNo() {
        return isSessionValid() ? signNo : null;
    }

    /**
     * 交易前置门禁：无效会话先补签一次，补不上就拒绝这笔交易。
     *
     * @param msgType 交易编号；签到/签退自身不受门禁约束
     * @return true=可以发车
     */
    public boolean ensureSession(String msgType) {
        if (!props.isEnabled() || !props.isEnforce()) {
            return true;
        }
        if (SIGN_IN.equals(msgType) || SIGN_OUT.equals(msgType)) {
            return true;
        }
        if (isSessionValid()) {
            return true;
        }
        if (failStreak >= MAX_FAIL_STREAK) {
            log.error("[签到] 已连续失败 {} 次，停止自动补签；请检查证书/机构状态后手动签到", failStreak);
            return false;
        }
        synchronized (this) {
            if (isSessionValid()) {
                return true;
            }
            SignResult r = doSign(SIGN_IN, "交易前补签 " + msgType);
            return r.success;
        }
    }

    /** 手动/自动签到（9001） */
    public SignResult signIn(String reason) {
        return doSign(SIGN_IN, reason);
    }

    /** 签退（9002）：签退后当日交易一律不再放行 */
    public SignResult signOut(String reason) {
        return doSign(SIGN_OUT, reason);
    }

    private synchronized SignResult doSign(String signType, String reason) {
        SignResult result = new SignResult();
        if (!props.isEnabled()) {
            result.success = true;
            result.errMsg = "签到开关未启用（mig.sign.enabled=false）";
            return result;
        }
        long start = System.currentTimeMillis();
        SignLog row = new SignLog();
        row.setSignType(signType);
        row.setSignDate(LocalDate.now());
        row.setOrgCode(headProps.getMedinsCode());
        try {
            String raw = forwardService.forward(signType, "{}");
            result.raw = raw;
            JsonNode biz = bizNode(raw);
            result.success = biz != null && biz.path("infcode").asInt(-1) == 0;
            row.setCostMs((int) (System.currentTimeMillis() - start));
            if (result.success) {
                row.setSuccess(1);
                String no = biz.path("sign_no").asText("");
                row.setSignNo(no.isBlank() ? null : no);
                row.setSignTime(parseTime(biz.path("sign_time").asText(null)));
                result.signNo = row.getSignNo();
                if (SIGN_IN.equals(signType)) {
                    signNo = row.getSignNo();
                    signDate = row.getSignDate();
                    signedAt = row.getSignTime() == null ? LocalDateTime.now() : row.getSignTime();
                    signedOut = false;
                    failStreak = 0;
                    log.info("[签到] 成功 sign_no={}（{}）", signNo, reason);
                } else {
                    signedOut = true;
                    log.info("[签退] 成功（{}），当日交易到此为止", reason);
                }
            } else {
                row.setSuccess(0);
                row.setErrMsg(truncate(biz == null ? "局端回执不是合法报文" : errOf(biz)));
                failStreak++;
                log.error("[{}] 失败：{}（{}）；连续失败 {} 次", signType, row.getErrMsg(), reason, failStreak);
            }
            result.errMsg = row.getErrMsg();
        } catch (Exception e) {
            row.setCostMs((int) (System.currentTimeMillis() - start));
            row.setSuccess(0);
            row.setErrMsg(truncate("签到通道异常：" + e.getMessage()));
            failStreak++;
            result.success = false;
            result.errMsg = row.getErrMsg();
            log.error("[{}] 异常：{}（{}）；连续失败 {} 次", signType, e.getMessage(), reason, failStreak);
        }
        row.setLogId(lastLogId(signType));
        try {
            signLogMapper.insert(row);
        } catch (Exception e) {
            log.warn("[签到] 流水落库失败：{}", e.getMessage());
        }
        return result;
    }

    /** 管理端状态：一眼看清今天能不能交易、为什么不能 */
    public SignStatusVO status() {
        SignStatusVO vo = new SignStatusVO();
        vo.setEnabled(props.isEnabled());
        vo.setEnforce(props.isEnforce());
        vo.setCron(props.getCron());
        vo.setOrgCode(headProps.getMedinsCode());
        vo.setSessionValid(isSessionValid());
        vo.setSignNo(isSessionValid() ? signNo : null);
        vo.setSignDate(signDate);
        vo.setSignedAt(signedAt);
        vo.setFailStreak(failStreak);
        try {
            LocalDate today = LocalDate.now();
            vo.setTodaySuccess(signLogMapper.selectCount(Wrappers.<SignLog>lambdaQuery()
                    .eq(SignLog::getSignDate, today).eq(SignLog::getSignType, SIGN_IN).eq(SignLog::getSuccess, 1)));
            vo.setTodayFail(signLogMapper.selectCount(Wrappers.<SignLog>lambdaQuery()
                    .eq(SignLog::getSignDate, today).eq(SignLog::getSignType, SIGN_IN).eq(SignLog::getSuccess, 0)));
            SignLog lastFail = signLogMapper.selectOne(Wrappers.<SignLog>lambdaQuery()
                    .eq(SignLog::getSignDate, today).eq(SignLog::getSignType, SIGN_IN).eq(SignLog::getSuccess, 0)
                    .orderByDesc(SignLog::getId).last("LIMIT 1"));
            if (lastFail != null) {
                vo.setLastErrMsg(lastFail.getErrMsg());
            }
        } catch (Exception e) {
            log.debug("[签到] 状态统计失败：{}", e.getMessage());
        }
        if (!props.isEnabled()) {
            vo.setMessage("签到守护未启用，交易直接转发");
        } else if (vo.getSessionValid()) {
            vo.setMessage("今日会话有效，业务可正常交易");
        } else if (signedOut && signNo != null) {
            vo.setMessage("已签退，当日交易已关闭");
        } else {
            vo.setMessage("今日未签到，业务交易将被拒绝");
        }
        return vo;
    }

    /** 取本次签到对应的报文流水ID（forward 已在返回前落库） */
    private Long lastLogId(String signType) {
        try {
            GatewayLog last = gatewayLogMapper.selectOne(Wrappers.<GatewayLog>lambdaQuery()
                    .eq(GatewayLog::getMsgType, signType)
                    .orderByDesc(GatewayLog::getId)
                    .last("LIMIT 1"));
            return last == null ? null : last.getId();
        } catch (Exception e) {
            return null;
        }
    }

    /** 从回执里取业务节点：{code,data:{...}} 或直接 {...} */
    private JsonNode bizNode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            if (root == null || root.isNull()) {
                return null;
            }
            JsonNode data = root.path("data");
            return data.isObject() ? data : root;
        } catch (Exception e) {
            return null;
        }
    }

    private String errOf(JsonNode biz) {
        String err = biz.path("errMsg").asText("");
        if (err.isBlank()) {
            err = biz.path("warnMsg").asText("");
        }
        if (err.isBlank()) {
            err = "局端返回 infcode=" + biz.path("infcode").asText("?");
        }
        return err;
    }

    private LocalDateTime parseTime(String text) {
        if (text == null || text.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(text.replace('T', ' ').substring(0, Math.min(19, text.length())), DT);
        } catch (Exception e) {
            return LocalDateTime.now();
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return null;
        }
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    /** 一次签到的结果；raw 保留局端原文，供 HIS 主动调 9001 时透传 */
    public static class SignResult {
        public boolean success;
        public String signNo;
        public String errMsg;
        public String raw;
    }
}
