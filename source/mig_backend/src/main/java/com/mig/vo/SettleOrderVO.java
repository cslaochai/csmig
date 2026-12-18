package com.mig.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 结算单列表项（/admin/settle/page）。
 */
@Data
public class SettleOrderVO {
    private Long id;
    private String settleNo;
    private String settlementNo;
    private String tradeNo;
    private String visitNo;
    private String patientName;
    private String idCardMask;
    /** OUTP-门诊 INP-住院 */
    private String settleType;
    private String medType;
    private String orgCode;
    private java.math.BigDecimal totalAmount;
    private java.math.BigDecimal fundPay;
    private java.math.BigDecimal acctPay;
    private java.math.BigDecimal cashPay;
    private java.math.BigDecimal selfPay;
    /** 0-已受理 1-结算成功 2-已撤销 3-已退费 */
    private Integer status;
    private Long reqLogId;
    private LocalDateTime settleTime;
    private LocalDateTime createdAt;
}
