package com.mig.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.entity.ReconDiff;
import com.mig.entity.ReconMonth;
import com.mig.entity.SettleOrder;
import com.mig.mapper.ReconDiffMapper;
import com.mig.mapper.ReconMonthMapper;
import com.mig.mapper.SettleOrderMapper;
import com.mig.vo.ReconMonthVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 对账执行器：3201 比总数，不平再 3202 定位到单。
 *
 * <p>为什么必须做：前置机有「我方数」（mip_settle_order）之前，对账只能拿流水条数瞎猜；
 * 有了单之后，3201 的日汇总才能和我方逐日对上，3202 才能逐张勾对。
 *
 * <p>口径：
 * <ul>
 *   <li>我方只取 status=1（成功）的单与局端比；已撤销单单独以 STATUS 差异暴露。</li>
 *   <li>局端 3202 只回成功单，所以「局端有记录」即视为其状态为成功。</li>
 *   <li>同一天重复跑是幂等的：头按 (begn_date, end_date) 唯一，差异先删后写。</li>
 * </ul>
 */
@Slf4j
@Service
public class ReconService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final GatewayForwardService forwardService;
    private final SettleOrderMapper orderMapper;
    private final ReconMonthMapper monthMapper;
    private final ReconDiffMapper diffMapper;
    private final ReconPersistService persistService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ReconService(GatewayForwardService forwardService,
                        SettleOrderMapper orderMapper,
                        ReconMonthMapper monthMapper,
                        ReconDiffMapper diffMapper,
                        ReconPersistService persistService) {
        this.forwardService = forwardService;
        this.orderMapper = orderMapper;
        this.monthMapper = monthMapper;
        this.diffMapper = diffMapper;
        this.persistService = persistService;
    }

    /**
     * 跑一次对账。
     *
     * @param begin 账期起（含）
     * @param end   账期止（含）
     */
    public ReconMonthVO run(LocalDate begin, LocalDate end) {
        if (begin == null || end == null) {
            throw new IllegalArgumentException("账期不能为空");
        }
        if (begin.isAfter(end)) {
            throw new IllegalArgumentException("账期起不能晚于账期止");
        }
        long start = System.currentTimeMillis();

        ReconMonth header = monthMapper.selectOne(Wrappers.<ReconMonth>lambdaQuery()
                .eq(ReconMonth::getBegnDate, begin)
                .eq(ReconMonth::getEndDate, end)
                .last("LIMIT 1"));
        if (header == null) {
            header = new ReconMonth();
            header.setBegnDate(begin);
            header.setEndDate(end);
        }
        header.setErrMsg(null);
        header.setDetailChecked(0);
        header.setDiffCount(0);
        header.setDiffAmount(ZERO);

        List<ReconDiff> diffs = new ArrayList<>();
        String body = "{\"begn_date\":\"" + begin + "\",\"end_date\":\"" + end + "\"}";
        try {
            // 1) 局端总账
            JsonNode their = biz(forwardService.forward("3201", body));
            if (their == null || their.path("infcode").asInt(-1) != 0) {
                header.setStatus(0);
                header.setErrMsg(their == null ? "3201 回执不是合法报文" : err(their));
                header.setCostMs((int) (System.currentTimeMillis() - start));
                persistService.save(header, diffs, true);
                return toVO(header);
            }
            int theirCount = 0;
            BigDecimal theirTotal = ZERO;
            BigDecimal theirFund = ZERO;
            for (JsonNode row : their.path("billlist")) {
                theirCount += row.path("cnt").asInt(0);
                theirTotal = theirTotal.add(dec(row, "total_amount"));
                theirFund = theirFund.add(dec(row, "insurance_pay"));
            }
            header.setTheirCount(theirCount);
            header.setTheirTotal(theirTotal.setScale(2, RoundingMode.HALF_UP));
            header.setTheirFund(theirFund.setScale(2, RoundingMode.HALF_UP));

            // 2) 我方数
            List<SettleOrder> ours = orderMapper.selectList(Wrappers.<SettleOrder>lambdaQuery()
                    .ge(SettleOrder::getSettleTime, begin.atStartOfDay())
                    .lt(SettleOrder::getSettleTime, end.plusDays(1).atStartOfDay()));
            List<SettleOrder> oursOk = ours.stream().filter(o -> o.getStatus() != null && o.getStatus() == 1).toList();
            header.setOurCount(oursOk.size());
            header.setOurTotal(sum(oursOk, false));
            header.setOurFund(sum(oursOk, true));

            boolean equal = header.getOurCount().equals(header.getTheirCount())
                    && header.getOurTotal().compareTo(header.getTheirTotal()) == 0;
            header.setStatus(equal ? 1 : 0);

            // 3) 不平才拉明细，逐单定位
            if (!equal) {
                JsonNode detail = biz(forwardService.forward("3202", body));
                if (detail != null && detail.path("infcode").asInt(-1) == 0) {
                    diffs = diffOf(ours, detail.path("billlist"), begin);
                    header.setDetailChecked(1);
                } else {
                    header.setErrMsg("3201 不平，但 3202 明细未取到：" + (detail == null ? "回执非法" : err(detail)));
                }
            }
            header.setDiffCount(header.getDetailChecked() == 1 ? diffs.size() : 0);
            header.setDiffAmount(diffs.stream()
                    .map(d -> d.getDiffAmount() == null ? ZERO : d.getDiffAmount().abs())
                    .reduce(ZERO, BigDecimal::add));
        } catch (Exception e) {
            log.error("[对账] {} ~ {} 执行失败", begin, end, e);
            header.setStatus(0);
            header.setErrMsg(truncate("对账执行异常：" + e.getMessage()));
        }
        header.setCostMs((int) (System.currentTimeMillis() - start));
        persistService.save(header, diffs, true);
        return toVO(header);
    }

    /** 逐单勾对：局端清单 vs 我方结算单 */
    private List<ReconDiff> diffOf(List<SettleOrder> ours, JsonNode billList, LocalDate periodBegin) {
        Map<String, SettleOrder> ourMap = new HashMap<>();
        for (SettleOrder o : ours) {
            if (o.getSettleNo() != null) {
                ourMap.put(o.getSettleNo(), o);
            }
        }
        List<ReconDiff> diffs = new ArrayList<>();
        for (JsonNode row : billList) {
            String settleNo = text(row, "receipt_no", "receiptNo", "settlement_no", "settlementNo", "trade_no");
            String tradeNo = text(row, "trade_no", "tradeNo");
            BigDecimal theirAmount = dec(row, "total_amount").setScale(2, RoundingMode.HALF_UP);
            SettleOrder o = settleNo == null ? null : ourMap.remove(settleNo);
            if (o == null) {
                diffs.add(build(periodBegin, settleNo, tradeNo, "THEIR_ONLY", null, theirAmount,
                        theirAmount.negate(), null, "1"));
                continue;
            }
            if (o.getStatus() != null && o.getStatus() == 2) {
                diffs.add(build(periodBegin, settleNo, tradeNo, "STATUS", o.getTotalAmount(), theirAmount,
                        sub(o.getTotalAmount(), theirAmount), "2", "1"));
                continue;
            }
            BigDecimal ourAmount = o.getTotalAmount() == null ? ZERO : o.getTotalAmount().setScale(2, RoundingMode.HALF_UP);
            if (ourAmount.compareTo(theirAmount) != 0) {
                diffs.add(build(periodBegin, settleNo, tradeNo, "AMOUNT", ourAmount, theirAmount,
                        ourAmount.subtract(theirAmount), String.valueOf(o.getStatus()), "1"));
            }
        }
        // 剩下的：我方成功、局端没有
        ourMap.values().stream()
                .filter(o -> o.getStatus() != null && o.getStatus() == 1)
                .forEach(o -> diffs.add(build(periodBegin, o.getSettleNo(), o.getTradeNo(), "OURS_ONLY",
                        o.getTotalAmount(), null,
                        o.getTotalAmount() == null ? ZERO : o.getTotalAmount(),
                        String.valueOf(o.getStatus()), null)));
        return diffs;
    }

    private ReconDiff build(LocalDate begin, String settleNo, String tradeNo, String type,
                            BigDecimal our, BigDecimal their, BigDecimal diff, String ourStatus, String theirStatus) {
        ReconDiff d = new ReconDiff();
        d.setBegnDate(begin);
        d.setSettleNo(settleNo);
        d.setTradeNo(tradeNo);
        d.setDiffType(type);
        d.setOurTotal(our);
        d.setTheirTotal(their);
        d.setDiffAmount(diff);
        d.setOurStatus(ourStatus);
        d.setTheirStatus(theirStatus);
        d.setHandleStatus(0);
        return d;
    }

    /** 确认对账（财务口径：这一期认了，不再改） */
    public ReconMonthVO confirm(Long id, String operator) {
        ReconMonth row = monthMapper.selectById(id);
        if (row == null) {
            throw new IllegalArgumentException("对账批次不存在");
        }
        row.setStatus(2);
        row.setConfirmedBy(operator);
        row.setConfirmedAt(LocalDateTime.now());
        persistService.save(row, List.of(), false);
        return toVO(row);
    }

    public List<ReconDiff> diffs(Long reconId) {
        return diffMapper.selectList(Wrappers.<ReconDiff>lambdaQuery()
                .eq(ReconDiff::getReconId, reconId)
                .orderByAsc(ReconDiff::getDiffType)
                .orderByAsc(ReconDiff::getId));
    }

    public void handleDiff(Long id, Integer handleStatus, String note) {
        ReconDiff d = diffMapper.selectById(id);
        if (d == null) {
            throw new IllegalArgumentException("差异工单不存在");
        }
        d.setHandleStatus(handleStatus);
        d.setHandleNote(note);
        d.setHandledAt(LocalDateTime.now());
        diffMapper.updateById(d);
    }

    private BigDecimal sum(List<SettleOrder> list, boolean fund) {
        BigDecimal s = ZERO;
        for (SettleOrder o : list) {
            s = s.add(fund ? nvl(o.getFundPay()) : nvl(o.getTotalAmount()));
        }
        return s.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal nvl(BigDecimal v) {
        return v == null ? ZERO : v;
    }

    private BigDecimal sub(BigDecimal a, BigDecimal b) {
        return nvl(a).subtract(nvl(b)).setScale(2, RoundingMode.HALF_UP);
    }

    private JsonNode biz(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode data = root.path("data");
            return data.isObject() ? data : root;
        } catch (Exception e) {
            return null;
        }
    }

    private String err(JsonNode biz) {
        String e = biz.path("errMsg").asText("");
        return e.isBlank() ? "局端返回 infcode=" + biz.path("infcode").asText("?") : e;
    }

    private BigDecimal dec(JsonNode node, String key) {
        JsonNode v = node.path(key);
        if (v.isMissingNode() || v.isNull()) {
            return ZERO;
        }
        try {
            return new BigDecimal(v.asText("0"));
        } catch (Exception e) {
            return ZERO;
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

    private String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 500 ? s.substring(0, 500) : s;
    }

    private ReconMonthVO toVO(ReconMonth row) {
        ReconMonthVO vo = new ReconMonthVO();
        org.springframework.beans.BeanUtils.copyProperties(row, vo);
        return vo;
    }
}
