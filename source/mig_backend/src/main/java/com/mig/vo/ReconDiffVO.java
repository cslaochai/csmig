package com.mig.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 对账差异工单项。
 */
@Data
public class ReconDiffVO {
    private Long id;
    private Long reconId;
    private LocalDate begnDate;
    private String settleNo;
    private String tradeNo;
    private String diffType;
    private BigDecimal ourTotal;
    private BigDecimal theirTotal;
    private BigDecimal diffAmount;
    private String ourStatus;
    private String theirStatus;
    private Integer handleStatus;
    private String handleNote;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;
    /** 差异类型中文，前端直接展示 */
    private String diffTypeText;

    public String getDiffTypeText() {
        if (diffType == null) {
            return "";
        }
        return switch (diffType) {
            case "THEIR_ONLY" -> "局端有、我方无";
            case "OURS_ONLY" -> "我方有、局端无";
            case "AMOUNT" -> "金额不符";
            case "STATUS" -> "状态不符";
            default -> diffType;
        };
    }
}
