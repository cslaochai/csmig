package com.mig.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.config.GatewayConfig;
import com.mig.entity.DictCache;
import com.mig.entity.GatewayLog;
import com.mig.entity.SettleDetail;
import com.mig.entity.SettleOrder;
import com.mig.mapper.GatewayLogMapper;
import com.mig.mapper.SettleDetailMapper;
import com.mig.mapper.SettleOrderMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * 结算回执落单：把 2207/2304 的回执变成一张结算单，把 2208/2305 改回撤销态。
 *
 * <p>这是前置机从「报文搬运」变成「有底账」的分界线：在此之前，结算完就什么都不剩；
 * 在此之后，退费能找原单、对账能有我方数、申诉能有凭证。
 *
 * <p>口径：
 * <ul>
 *   <li>只在局端回执成功（infcode=0）时落单，失败不落——失败没有单据可谈。</li>
 *   <li>结算单号取回执 receiptNo（局端生成），不用 HIS 的 tradeNo 顶替，否则两套编号搅在一起没法勾对。</li>
 *   <li>明细取本次上送的 items（我方报了多少），不是回执合计，正好与 3202 明细账对比。</li>
 *   <li>同一 settle_no 重复回执只更新不新增，HIS 重发不会产生两张单。</li>
 * </ul>
 */
@Slf4j
@Service
public class SettleRecordService {

    private static final Set<String> SETTLE_TYPES = Set.of("2207", "2304");
    private static final Set<String> CANCEL_TYPES = Set.of("2208", "2305");

    private final SettleOrderMapper orderMapper;
    private final SettleDetailMapper detailMapper;
    private final GatewayLogMapper gatewayLogMapper;
    private final GatewayConfig.HeadProps headProps;
    private final DictMapService dictMapService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SettleRecordService(SettleOrderMapper orderMapper,
                               SettleDetailMapper detailMapper,
                               GatewayLogMapper gatewayLogMapper,
                               GatewayConfig.HeadProps headProps,
                               DictMapService dictMapService) {
        this.orderMapper = orderMapper;
        this.detailMapper = detailMapper;
        this.gatewayLogMapper = gatewayLogMapper;
        this.headProps = headProps;
        this.dictMapService = dictMapService;
    }

    /** 转发成功后统一入口；落单失败由调用方吞掉，不影响已经返回给 HIS 的回执 */
    @Transactional(rollbackFor = Exception.class)
    public void record(String msgType, String requestBody, String response) {
        if (SETTLE_TYPES.contains(msgType)) {
            recordSettle(msgType, requestBody, response);
        } else if (CANCEL_TYPES.contains(msgType)) {
            recordCancel(msgType, requestBody, response);
        }
    }

    private void recordSettle(String msgType, String requestBody, String response) {
        JsonNode biz = bizNode(response);
        JsonNode req = businessNode(requestBody);
        if (biz == null || biz.path("infcode").asInt(-1) != 0) {
            // 结算失败不落单，但照样留观察：因为码没对上而被拒单，恰恰是最该暴露的那一类
            observeOnly(req, text(req, "tradeNo"));
            return;
        }
        String tradeNo = text(biz, "tradeNo");
        if (tradeNo == null || tradeNo.isBlank()) {
            tradeNo = text(req, "tradeNo");
        }
        String settleNo = firstText(biz, "receiptNo", "settlementNo", null);
        if (settleNo == null || settleNo.isBlank()) {
            settleNo = tradeNo;
        }
        if (settleNo == null || settleNo.isBlank()) {
            log.warn("[结算落单] {} 回执既无 receiptNo 也无 tradeNo，跳过", msgType);
            return;
        }

        SettleOrder exist = orderMapper.selectOne(Wrappers.<SettleOrder>lambdaQuery()
                .eq(SettleOrder::getSettleNo, settleNo).last("LIMIT 1"));
        boolean fresh = exist == null;
        SettleOrder o = fresh ? new SettleOrder() : exist;

        o.setSettleNo(settleNo);
        o.setSettlementNo(text(biz, "settlementNo"));
        o.setTradeNo(tradeNo);
        o.setHisSettleNo(text(req, "settleNo", "hisSettleNo"));
        o.setOrgCode(headProps.getMedinsCode());
        o.setVisitNo(text(req, "visitNo", "mdtrt_id", "mdtrtId"));
        o.setPatientId(text(req, "patientId", "psn_no", "psnNo"));
        o.setPatientName(text(biz, "name") == null ? text(req, "patientName") : text(biz, "name"));
        o.setIdCardMask(mask(text(req, "idCard", "certno")));
        o.setSettleType("2207".equals(msgType) ? "OUTP" : "INP");
        o.setMedType(text(req, "medType", "med_type", "encounterType"));
        o.setTotalAmount(dec(biz, "total"));
        o.setFundPay(dec(biz, "insurancePay"));
        o.setAcctPay(dec(biz, "personalAccount"));
        o.setCashPay(dec(biz, "cashPay"));
        o.setSelfPay(dec(biz, "selfPay"));
        o.setStatus(1);
        o.setReqLogId(lastLogId(msgType, tradeNo));
        o.setSettleTime(LocalDateTime.now());

        if (fresh) {
            orderMapper.insert(o);
            saveDetails(o, req);
        } else {
            orderMapper.updateById(o);
        }
        log.info("[结算落单] {} {} settle_no={} total={} fund={}", msgType,
                fresh ? "新增" : "更新", settleNo, o.getTotalAmount(), o.getFundPay());
    }

    private void recordCancel(String msgType, String requestBody, String response) {
        JsonNode biz = bizNode(response);
        if (biz == null || biz.path("infcode").asInt(-1) != 0) {
            return;
        }
        JsonNode req = businessNode(requestBody);
        String origTradeNo = text(req, "origTradeNo", "orig_trade_no", "tradeNo");
        String receiptNo = text(biz, "receiptNo");

        SettleOrder o = null;
        if (origTradeNo != null && !origTradeNo.isBlank()) {
            o = orderMapper.selectOne(Wrappers.<SettleOrder>lambdaQuery()
                    .eq(SettleOrder::getTradeNo, origTradeNo)
                    .orderByDesc(SettleOrder::getId).last("LIMIT 1"));
        }
        if (o == null && receiptNo != null && !receiptNo.isBlank()) {
            o = orderMapper.selectOne(Wrappers.<SettleOrder>lambdaQuery()
                    .eq(SettleOrder::getSettleNo, receiptNo).last("LIMIT 1"));
        }
        if (o == null) {
            log.warn("[结算落单] {} 撤销找不到原单（origTradeNo={}），可能原结算发生在本机上线/重启之前",
                    msgType, origTradeNo);
            return;
        }
        o.setStatus(2);
        o.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(o);
        log.info("[结算落单] {} 撤销 settle_no={} status=2", msgType, o.getSettleNo());
    }

    /** 只做目录观察，不落单（结算失败路径用） */
    private void observeOnly(JsonNode req, String tradeNo) {
        try {
            List<DictMapService.DetailItem> detailItems = collectItems(req);
            if (!detailItems.isEmpty()) {
                dictMapService.resolve(detailItems, tradeNo);
            }
        } catch (Exception e) {
            log.debug("[结算落单] 失败单目录观察跳过：{}", e.getMessage());
        }
    }

    /** 上送明细 → 目录匹配所需的字段 */
    private List<DictMapService.DetailItem> collectItems(JsonNode req) {
        JsonNode items = req.path("items");
        List<DictMapService.DetailItem> out = new ArrayList<>();
        if (!items.isArray()) {
            return out;
        }
        for (JsonNode item : items) {
            out.add(new DictMapService.DetailItem(
                    text(item, "hisCode", "itemCode"),
                    text(item, "hisName", "name"),
                    text(item, "ybCode", "mediCode"),
                    text(item, "name", "mediName"),
                    text(item, "spec"),
                    text(item, "unit")));
        }
        return out;
    }

    private void saveDetails(SettleOrder order, JsonNode req) {
        JsonNode items = req.path("items");
        if (!items.isArray() || items.isEmpty()) {
            return;
        }
        // 一次把本条单的明细拿去做目录匹配：补分类、补自付比例，并把没对上的记成待对照
        List<DictMapService.DetailItem> detailItems = collectItems(req);
        DictMapService.Lookup lookup = dictMapService.resolve(detailItems, order.getTradeNo());

        int seq = 1;
        Iterator<JsonNode> it = items.elements();
        int idx = 0;
        while (it.hasNext()) {
            JsonNode item = it.next();
            DictMapService.DetailItem di = detailItems.get(idx++);
            SettleDetail d = new SettleDetail();
            d.setOrderId(order.getId());
            d.setSettleNo(order.getSettleNo());
            d.setItemSeq(seq++);
            d.setHisCode(di.hisCode());
            d.setHisName(di.hisName());
            d.setMediCode(di.mediCode());
            d.setMediName(di.mediName());
            d.setSpec(di.spec());
            d.setUnit(di.unit());

            // 已对照 → 用对照表的类型；没对照 → 退回医保码所属目录类型；都没有才算 OTHER
            DictCache hit = lookup.matched(di.hisCode());
            String dictType = hit != null ? hit.getDictType() : lookup.typeOf(di.mediCode());
            d.setItemType(DictMapService.toItemType(dictType));

            BigDecimal qty = dec(item, "qty");
            BigDecimal price = dec(item, "price");
            d.setQty(qty);
            d.setPrice(price);
            d.setAmount(qty.multiply(price).setScale(2, java.math.RoundingMode.HALF_UP));

            // 上送没给自付比例时，用目录里登记的比例兜底
            BigDecimal ratio = dec(item, "selfRatio");
            if (!item.hasNonNull("selfRatio") && hit != null && hit.getSelfRatio() != null) {
                ratio = hit.getSelfRatio();
            }
            d.setSelfPayRatio(ratio);
            d.setFundPay(BigDecimal.ZERO);
            detailMapper.insert(d);
        }
    }

    /** 取本次调用对应的报文流水ID，便于从单据反查原始报文 */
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

    /** HIS 上送体：可能是平铺业务体，也可能已经被包成标准报文（顶层 infno + data） */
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

    private String firstText(JsonNode node, String... keys) {
        for (String k : keys) {
            if (k == null) {
                continue;
            }
            String v = node.path(k).asText("");
            if (!v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private String text(JsonNode node, String... keys) {
        return firstText(node, keys);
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

    /** 身份证只留前6后4，明文不落库 */
    private String mask(String idCard) {
        if (idCard == null || idCard.length() < 10) {
            return null;
        }
        return idCard.substring(0, 6) + "********" + idCard.substring(idCard.length() - 4);
    }
}
