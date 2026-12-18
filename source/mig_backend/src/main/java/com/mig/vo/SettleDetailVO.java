package com.mig.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 结算明细项（/admin/settle/{id} 详情内的费用行）。
 */
@Data
public class SettleDetailVO {
    private Long id;
    private Integer itemSeq;
    private String itemType;
    private String hisCode;
    private String hisName;
    private String mediCode;
    private String mediName;
    private String spec;
    private String unit;
    private BigDecimal qty;
    private BigDecimal price;
    private BigDecimal amount;
    private BigDecimal selfPayRatio;
    private BigDecimal fundPay;
}
