package com.mig.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mig.config.GatewayConfig;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 国标报文头装配：把 HIS 上送的平铺业务体包成「报文头 + 报文体(data)」的标准报文。
 *
 * <p>对齐《定点医药机构接口规范（基线版）》报头：infno 交易编号、msgid 发送方报文ID、
 * mdtrtarea_admvs 就医地区划、insuplc_admdvs 参保地区划、recer_sys_code 接收方系统代码、
 * infver 接口版本、signtype 签名类型、cainfo 数字签名，业务字段统一进 {@code data} 节点。
 *
 * <p>归属：机构备案号、区划、版本等通道要素由前置机持有并装配；HIS 只传业务要素，不碰头结构。
 *
 * <p>签名口径（演示阶段）：本端安全信封已用 SM2(SM3withSM2) 对整包签名；国标头 {@code cainfo}
 * 是另一套「对 data 字段排序后签名」，本轮先留占位，对接真实局端时再按规范补排序签名。
 */
@Slf4j
public class StandardHeaderAssembler {

    private static final DateTimeFormatter MSGID_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final GatewayConfig.HeadProps headProps;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 当前签到流水号来源（由 SignService 在启动时注入）。
     * 签到交易本身不带 sign_no，签到之后的每笔交易都要带；supplier 返回 null 时留空，
     * 由 SignService 的未签到拦截提前拦住，不会把空值发到局端。
     */
    private volatile java.util.function.Supplier<String> signNoSupplier;

    /** msgid 当日顺序号：演示环境单机内存序号，按日重置，不依赖 Redis */
    private final AtomicLong seq = new AtomicLong(0);
    private volatile String seqDay = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE);

    public StandardHeaderAssembler(GatewayConfig.HeadProps headProps) {
        this.headProps = headProps;
    }

    /** 由 SignService 在启动时注入，用于把当日签到流水号带进报文头 */
    public void setSignNoSupplier(java.util.function.Supplier<String> signNoSupplier) {
        this.signNoSupplier = signNoSupplier;
    }

    /**
     * 业务体平铺 JSON → 国标标准报文（头 + data）。
     *
     * @param infno         交易编号（即 msgType）
     * @param businessJson  HIS 上送的业务体明文；为空按空对象处理
     * @return 标准报文 JSON 字符串
     */
    public String assemble(String infno, String businessJson) {
        JsonNode bodyNode = unwrapStandard(parseBody(businessJson));

        ObjectNode head = objectMapper.createObjectNode();
        head.put("infno", infno);
        head.put("msgid", nextMsgid());
        head.put("mdtrtarea_admvs", headProps.getMdtrtareaAdmvs());
        head.put("insuplc_admdvs", headProps.getInsuplcAdmdvs());
        head.put("recer_sys_code", headProps.getRecerSysCode());
        head.put("infver", headProps.getInfver());
        head.put("signtype", "SM2");
        // 报文头第 17 位：交易签到流水号。签到/签退自身不带，其余交易一律带当日签到的 sign_no
        if (!"9001".equals(infno) && !"9002".equals(infno)) {
            String signNo = signNoSupplier == null ? null : signNoSupplier.get();
            head.put("sign_no", signNo == null ? "" : signNo);
        }
        // 占位：生产按国标对 data 字段 ASCII 排序拼 k=v& 串后做 SM2 签名回填
        head.put("cainfo", "");
        head.set("data", bodyNode);
        return head.toString();
    }

    /** 发送方报文ID：机构编号(12) + yyyyMMddHHmmss(14) + 4 位顺序号，共 30 位 */
    private String nextMsgid() {
        String medinsCode = headProps.getMedinsCode() == null ? "" : headProps.getMedinsCode();
        // 机构编号不足 12 位右补零（首字符是机构分类标识，不左补零）；超出 12 位截断，保证 msgid 定长口径
        String code = String.format("%-12s", medinsCode).replace(' ', '0');
        if (code.length() > 12) {
            code = code.substring(0, 12);
        }
        long s = nextSeq();
        return code + LocalDateTime.now().format(MSGID_TIME) + String.format("%04d", s % 10000);
    }

    private synchronized long nextSeq() {
        String today = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        if (!today.equals(seqDay)) {
            seqDay = today;
            seq.set(0);
        }
        return seq.incrementAndGet();
    }

    /**
     * 入参已经是带标准头的完整报文（顶层有 infno + data）时，取出其 data 业务体再重新装头，
     * 避免再套一层 data 导致局端只查一层 data 时找不到 certno / tradeNo 等字段。
     */
    private JsonNode unwrapStandard(JsonNode node) {
        JsonNode cur = node;
        while (cur != null && cur.isObject() && cur.hasNonNull("infno") && cur.path("data").isObject()) {
            cur = cur.get("data");
        }
        return cur == null || cur.isNull() ? objectMapper.createObjectNode() : cur;
    }

    private JsonNode parseBody(String businessJson) {
        if (businessJson == null || businessJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(businessJson);
            return node == null || node.isNull() ? objectMapper.createObjectNode() : node;
        } catch (Exception e) {
            // 业务体不是合法 JSON：原样作为 data 字符串保留，不阻断通道
            log.warn("[国标报头] 业务体解析失败，按空对象装配：{}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }
}
