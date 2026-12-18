package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 医保结算单（mip_settle_order）：2207/2304 成功后由前置机按回执落成一张单。
 *
 * <p>与 mip_gateway_log 的区别：流水记「行」（一次调用一行），本表记「单」（一次结算一张）。
 * 有了单才有：退费找原单、对账比总数、申诉拿证据、重复扣费核查。
 *
 * <p>口径：本表是前置机观测到的结果，不是账务主账；主账仍在 HIS 收费域。
 */
@Data
@TableName("mip_settle_order")
public class SettleOrder {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 医保结算单号（局端回执 receiptNo） */
    private String settleNo;
    /** 医保结算清单号（4101 口径） */
    private String settlementNo;
    /** HIS 交易流水号（2207/2304 上送值，2208/2305 按它找原单） */
    private String tradeNo;
    private String hisSettleNo;
    private String orgCode;
    private String visitNo;
    private String patientId;
    private String patientName;
    private String idCardMask;
    /** OUTP-门诊 INP-住院 */
    private String settleType;
    private String medType;
    private BigDecimal totalAmount;
    private BigDecimal fundPay;
    private BigDecimal acctPay;
    private BigDecimal cashPay;
    private BigDecimal selfPay;
    /** 0-已受理 1-结算成功 2-已撤销 3-已退费 */
    private Integer status;
    private Long reqLogId;
    private LocalDateTime settleTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
