package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 事前事中审核台账（mip_precheck）：3101/3102 一次审核落一条结论。
 *
 * <p>与 mip_gateway_log 的区别：流水记「行」，报文原文；本表记「次」，
 * 把响应里的 result / vola_cnt / volainfo 拆成能按规则聚合的列。
 *
 * <p>与 mip_settle_order 的区别：审核结论在收费之前产生，本次可能就没人来结算；
 * 本表不依赖结算单存在，也不与结算单一一对应。
 *
 * <p>口径：只落局端给了明确审核结论的（响应含 result）；通道异常不留。
 */
@Data
@TableName("mip_precheck")
public class PrecheckRecord {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 就诊/业务号（mdtrt_id），3103 按它回写处置结果 */
    private String bizNo;
    /** 3101-事前 3102-事中 */
    private String msgType;
    private String stage;
    private String patientId;
    private String patientName;
    private String idCardMask;
    private String deptCode;
    private String deptName;
    private String tradeNo;
    /** 本次送审明细条数 */
    private Integer itemCnt;
    private BigDecimal feeTotal;
    private Integer volaCnt;
    private BigDecimal volaAmt;
    /** 0-通过 1-存在违规 */
    private Integer result;
    /** 命中规则编码，逗号分隔 */
    private String ruleCodes;
    /** 违规明细原样 JSON 字符串 */
    private String volainfo;
    /** 0-未处置 1-已处置 */
    private Integer handleStatus;
    private String handleOpinion;
    private Long reqLogId;
    private LocalDateTime createdAt;
}
