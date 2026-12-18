package com.mig.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 审核概览：一段时间内审了多少次、错多少、还挂着多少没处置 */
@Data
public class PrecheckStatsVO {
    private LocalDate begin;
    private LocalDate end;
    /** 审核总次数 */
    private long totalCnt;
    /** 存在违规的次数 */
    private long volaCnt;
    /** 违规率（%） */
    private BigDecimal volaRate;
    /** 违规涉及金额 */
    private BigDecimal volaAmt;
    /** 送审金额合计 */
    private BigDecimal feeTotal;
    /** 违规但医生尚未反馈的次数 */
    private long pendingCnt;
}
