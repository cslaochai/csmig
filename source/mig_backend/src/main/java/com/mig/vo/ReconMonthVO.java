package com.mig.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 对账批次（/admin/recon/*）。
 */
@Data
public class ReconMonthVO {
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
    private Integer detailChecked;
    private Integer costMs;
    private String errMsg;
    private String confirmedBy;
    private LocalDateTime confirmedAt;
    private LocalDateTime createdAt;
}
