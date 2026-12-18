package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 结算费用明细（mip_settle_detail）：结算单下逐条费用。
 *
 * <p>明细来源是前置机转发的 2207/2304 报文体 items（预付/结算时 HIS 上送的费用行），
 * 不是局端回执——局端回执只给分项合计。所以它是「我方报了多少」的留档，
 * 正好和 3202 明细账（局端认为多少）对得上，差异才是真差异。
 */
@Data
@TableName("mip_settle_detail")
public class SettleDetail {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long orderId;
    private String settleNo;
    private Integer itemSeq;
    /** DRUG-药品 DIAG-诊疗 MAT-耗材 IVD-试剂 OTHER-其他 */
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
    private LocalDateTime createdAt;
}
