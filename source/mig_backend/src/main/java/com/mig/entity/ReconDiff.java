package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 对账差异工单（mip_recon_diff）：不平的那几张单。
 *
 * <p>差异类型只有四种，覆盖真实对账里 99% 的情况：
 * <ul>
 *   <li>THEIR_ONLY 局端有、我方无——前置机没落单（重启前结算、落单失败）</li>
 *   <li>OURS_ONLY 我方有、局端无——我们落了单但局端没认，要查原报文</li>
 *   <li>AMOUNT 金额不符——费用上传与结算口径不一致</li>
 *   <li>STATUS 状态不符——我方已撤销，局端仍记成功（或反之）</li>
 * </ul>
 */
@Data
@TableName("mip_recon_diff")
public class ReconDiff {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long reconId;
    private LocalDate begnDate;
    private String settleNo;
    private String tradeNo;
    /** THEIR_ONLY / OURS_ONLY / AMOUNT / STATUS */
    private String diffType;
    private BigDecimal ourTotal;
    private BigDecimal theirTotal;
    private BigDecimal diffAmount;
    private String ourStatus;
    private String theirStatus;
    /** 0-待处理 1-已处理 2-已忽略 */
    private Integer handleStatus;
    private String handleNote;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;
}
