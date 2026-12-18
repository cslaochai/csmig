package com.mig.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.entity.GatewayLog;
import com.mig.entity.PrecheckRecord;
import com.mig.mapper.GatewayLogMapper;
import com.mig.mapper.PrecheckRecordMapper;
import com.mig.vo.PrecheckStatsVO;
import com.mig.vo.PrecheckVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 事前事中审核（3101/3102）落台账 + 3103 医生反馈回写。
 *
 * <p>为什么要在前置机做这件事：局端回执里的 result/vola_cnt/volainfo 只在报文里出现一次，
 * 转发完就只剩 mip_gateway_log 的原文。医保办要按规则、按科室复盘「哪条规则老触发」，
 * 只能人肉数 JSON。此处把一次审核拆成一行结论，规则明细留在 JSON 列里，
 * 用 MySQL 8 的 JSON_TABLE 直接聚合，不额外拆子表。
 *
 * <p>口径：
 * <ul>
 *   <li>只落响应里带 result 的——通道异常、签到未过没有审核结论，留流水就够。</li>
 *   <li>3103 反馈按 biz_no 回写未处置的违规单，不覆盖已处置的。</li>
 * </ul>
 */
@Slf4j
@Service
public class PrecheckService {

    private static final Set<String> AUDIT_TYPES = Set.of("3101", "3102");
    private static final String FEEDBACK_TYPE = "3103";

    private final PrecheckRecordMapper precheckMapper;
    private final GatewayLogMapper gatewayLogMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PrecheckService(PrecheckRecordMapper precheckMapper, GatewayLogMapper gatewayLogMapper) {
        this.precheckMapper = precheckMapper;
        this.gatewayLogMapper = gatewayLogMapper;
    }

    /** 转发成功后统一入口；失败由调用方吞掉，不影响已返回 HIS 的回执 */
    public void record(String msgType, String requestBody, String response) {
        if (FEEDBACK_TYPE.equals(msgType)) {
            recordFeedback(requestBody);
            return;
        }
        if (!AUDIT_TYPES.contains(msgType)) {
            return;
        }
        JsonNode biz = bizNode(response);
        JsonNode req = businessNode(requestBody);
        if (biz == null || !biz.has("result")) {
            return;
        }

        PrecheckRecord r = new PrecheckRecord();
        r.setBizNo(text(req, "mdtrt_id", "mdtrtId", "visitNo"));
        r.setMsgType(msgType);
        r.setStage("3101".equals(msgType) ? "事前" : "事中");
        r.setPatientId(text(req, "patientId", "psn_no", "psnNo"));
        r.setPatientName(text(req, "psn_name", "psnName", "patientName"));
        r.setIdCardMask(mask(text(req, "certno", "id_card", "idCard")));
        r.setDeptCode(text(req, "dept_code", "deptCode"));
        r.setDeptName(text(req, "dept_name", "deptName"));
        r.setTradeNo(text(req, "tradeNo"));
        r.setItemCnt(arraySize(req.path("feedetail")));
        r.setFeeTotal(dec(biz, "fee_totl"));
        r.setVolaCnt(biz.path("vola_cnt").asInt(0));
        r.setResult("1".equals(biz.path("result").asText("0")) ? 1 : 0);

        // 违规明细：金额求和、规则编码去重，原文整段留在 JSON 列
        BigDecimal volaAmt = BigDecimal.ZERO;
        Set<String> ruleCodes = new LinkedHashSet<>();
        JsonNode volainfo = biz.path("volainfo");
        if (volainfo.isArray()) {
            for (JsonNode v : volainfo) {
                volaAmt = volaAmt.add(dec(v, "vola_amt"));
                String code = text(v, "rule_code");
                if (code != null) {
                    ruleCodes.add(code);
                }
            }
            r.setVolainfo(volainfo.toString());
        }
        r.setVolaAmt(volaAmt);
        r.setRuleCodes(ruleCodes.isEmpty() ? null : trim(String.join(",", ruleCodes), 255));
        r.setHandleStatus(0);
        r.setReqLogId(lastLogId(msgType, r.getTradeNo()));
        r.setCreatedAt(LocalDateTime.now());

        precheckMapper.insert(r);
        log.info("[事前审核] {} {} biz_no={} 明细 {} 条 金额 {} 违规 {} 条", msgType,
                r.getStage(), r.getBizNo(), r.getItemCnt(), r.getFeeTotal(), r.getVolaCnt());
    }

    /** 3103：医生对审核提示的处置结果，回写到对应就诊的未处置违规单 */
    private void recordFeedback(String requestBody) {
        JsonNode in = businessNode(requestBody);
        String bizNo = text(in, "mdtrt_id", "biz_no", "bizNo");
        if (bizNo == null) {
            return;
        }
        int handle = "1".equals(text(in, "handle_type", "handleType")) ? 1 : 0;
        String opinion = trim(text(in, "handle_opinion", "handleOpinion"), 500);
        int n = precheckMapper.update(null, Wrappers.<PrecheckRecord>lambdaUpdate()
                .eq(PrecheckRecord::getBizNo, bizNo)
                .eq(PrecheckRecord::getResult, 1)
                .eq(PrecheckRecord::getHandleStatus, 0)
                .set(PrecheckRecord::getHandleStatus, handle)
                .set(PrecheckRecord::getHandleOpinion, opinion));
        log.info("[事前审核] 3103 反馈 biz_no={} handle={} 回写 {} 条", bizNo, handle, n);
    }

    /** 审核台账分页 */
    public IPage<PrecheckVO> page(LocalDate begin, LocalDate end, Integer result,
                                  String stage, String bizNo, long pageNum, long pageSize) {
        IPage<PrecheckRecord> p = precheckMapper.selectPage(new Page<>(pageNum, pageSize),
                Wrappers.<PrecheckRecord>lambdaQuery()
                        .ge(begin != null, PrecheckRecord::getCreatedAt, begin == null ? null : begin.atStartOfDay())
                        .lt(end != null, PrecheckRecord::getCreatedAt, end == null ? null : end.plusDays(1).atStartOfDay())
                        .eq(result != null, PrecheckRecord::getResult, result)
                        .eq(stage != null && !stage.isBlank(), PrecheckRecord::getStage, stage)
                        .eq(bizNo != null && !bizNo.isBlank(), PrecheckRecord::getBizNo, bizNo)
                        .orderByDesc(PrecheckRecord::getCreatedAt));
        return p.convert(this::toVO);
    }

    public Map<String, Object> overview(LocalDate begin, LocalDate end) {
        LocalDate bd = begin == null ? LocalDate.now().withDayOfMonth(1) : begin;
        LocalDate ed = end == null ? LocalDate.now() : end;
        LocalDateTime b = bd.atStartOfDay();
        LocalDateTime e = ed.plusDays(1).atStartOfDay();
        Map<String, Object> raw = precheckMapper.overview(b, e);
        long total = num(raw, "totalCnt");
        long vola = num(raw, "volaCnt");
        PrecheckStatsVO vo = new PrecheckStatsVO();
        vo.setTotalCnt(total);
        vo.setVolaCnt(vola);
        vo.setPendingCnt(num(raw, "pendingCnt"));
        vo.setVolaAmt(dec(raw, "volaAmt"));
        vo.setFeeTotal(dec(raw, "feeTotal"));
        vo.setVolaRate(total == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(vola * 100.0 / total).setScale(2, java.math.RoundingMode.HALF_UP));
        vo.setBegin(b.toLocalDate());
        vo.setEnd(e.toLocalDate().minusDays(1));
        return Map.of("overview", vo, "rules", rules(bd, ed));
    }

    public List<Map<String, Object>> rules(LocalDate begin, LocalDate end) {
        LocalDateTime b = (begin == null ? LocalDate.now().withDayOfMonth(1) : begin).atStartOfDay();
        LocalDateTime e = (end == null ? LocalDate.now() : end).plusDays(1).atStartOfDay();
        return precheckMapper.statsByRule(b, e);
    }

    private PrecheckVO toVO(PrecheckRecord r) {
        PrecheckVO vo = new PrecheckVO();
        vo.setId(r.getId());
        vo.setBizNo(r.getBizNo());
        vo.setMsgType(r.getMsgType());
        vo.setStage(r.getStage());
        vo.setPatientName(r.getPatientName());
        vo.setIdCardMask(r.getIdCardMask());
        vo.setDeptCode(r.getDeptCode());
        vo.setDeptName(r.getDeptName());
        vo.setTradeNo(r.getTradeNo());
        vo.setItemCnt(r.getItemCnt());
        vo.setFeeTotal(r.getFeeTotal());
        vo.setVolaCnt(r.getVolaCnt());
        vo.setVolaAmt(r.getVolaAmt());
        vo.setResult(r.getResult());
        vo.setHandleStatus(r.getHandleStatus());
        vo.setHandleOpinion(r.getHandleOpinion());
        vo.setCreatedAt(r.getCreatedAt());
        vo.setRuleCodes(r.getRuleCodes() == null ? List.of() : List.of(r.getRuleCodes().split(",")));
        vo.setVolainfo(parseArray(r.getVolainfo()));
        return vo;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseArray(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, List.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private int arraySize(JsonNode node) {
        return node.isArray() ? node.size() : 0;
    }

    private Long lastLogId(String msgType, String tradeNo) {
        try {
            GatewayLog last = gatewayLogMapper.selectOne(Wrappers.<GatewayLog>lambdaQuery()
                    .eq(GatewayLog::getMsgType, msgType)
                    .eq(tradeNo != null && !tradeNo.isBlank(), GatewayLog::getTradeNo, tradeNo)
                    .orderByDesc(GatewayLog::getId)
                    .last("LIMIT 1"));
            return last == null ? null : last.getId();
        } catch (Exception e) {
            return null;
        }
    }

    /** {code,data:{...}} 或直接 {...} */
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

    /** HIS 上送体：可能平铺，也可能已包成标准报文（顶层 infno + data） */
    private JsonNode businessNode(String raw) {
        if (raw == null || raw.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            JsonNode cur = node;
            while (cur != null && cur.isObject() && cur.hasNonNull("infno") && cur.path("data").isObject()) {
                cur = cur.get("data");
            }
            return cur == null || cur.isNull() ? objectMapper.createObjectNode() : cur;
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private String text(JsonNode node, String... keys) {
        for (String k : keys) {
            String v = node.path(k).asText("");
            if (!v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private BigDecimal dec(JsonNode node, String key) {
        JsonNode v = node.path(key);
        if (v.isMissingNode() || v.isNull()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(v.asText("0"));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal dec(Map<String, Object> row, String key) {
        Object v = row == null ? null : row.get(key);
        if (v == null) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private long num(Map<String, Object> row, String key) {
        Object v = row == null ? null : row.get(key);
        if (v == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return 0L;
        }
    }

    private String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** 证件号只留前6后4，明文不落库 */
    private String mask(String idCard) {
        if (idCard == null || idCard.length() < 10) {
            return null;
        }
        return idCard.substring(0, 6) + "********" + idCard.substring(idCard.length() - 4);
    }
}
