package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 对账批次头（mip_recon_month）：一次对账一行。
 *
 * <p>左边是局端 3201 给的总账，右边是 mip_settle_order 里我方成功settle的合计；
 * 相等就是平，不等再用 3202 拉明细定位到具体结算单。
 */
@Data
@TableName("mip_recon_month")
public class ReconMonth {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private LocalDate begnDate;
    private LocalDate endDate;
    private Integer ourCount;
    private BigDecimal ourTotal;
    private BigDecimal ourFund;
    private Integer theirCount;
    private BigDecimal theirTotal;
    private BigDecimal theirFund;
    private Integer diffCount;
    private BigDecimal diffAmount;
    /** 0-不平 1-平 2-已确认 */
    private Integer status;
    /** 0-未拉 3202 明细 1-已拉 */
    private Integer detailChecked;
    private Integer costMs;
    private String errMsg;
    private String confirmedBy;
    private LocalDateTime confirmedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
