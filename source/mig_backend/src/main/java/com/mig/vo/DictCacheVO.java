package com.mig.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 医保目录匹配行（/admin/dict/page、/admin/dict-map/* 列表）。
 */
@Data
public class DictCacheVO implements Serializable {

    /**
     * 目录ID
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /**
     * 目录类型（DRUG-药品 DIAG-诊疗项目 MAT-医用耗材 IVD-体外诊断试剂）
     */
    private String dictType;

    /**
     * 院内编码
     */
    private String hisCode;

    /**
     * 院内名称
     */
    private String hisName;

    /**
     * 医保编码
     */
    private String mediCode;

    /**
     * 医保名称
     */
    private String mediName;

    /**
     * 匹配状态（0-未对照 1-已对照）
     */
    private Integer matchStatus;

    /**
     * 医保类别（甲/乙/丙）
     */
    private String payClass;

    /**
     * 先自付比例（0.1000 表示 10%）
     */
    private BigDecimal selfRatio;

    /**
     * 医保限价，空为不限价
     */
    private BigDecimal limitPrice;

    /**
     * 规格
     */
    private String spec;

    /**
     * 计价单位
     */
    private String unit;

    /**
     * 本条对照生效日
     */
    private LocalDate effDate;

    /**
     * 失效日，空为至今有效
     */
    private LocalDate expDate;

    /**
     * 版本标记（1-当前 0-历史）
     */
    private Integer curFlag;

    /**
     * 来源（1-人工 2-3301上传 3-1316同步 4-结算时撞见）
     */
    private Integer source;

    /**
     * 被结算撞见次数（待对照清单按此排序）
     */
    private Integer seenCnt;

    /**
     * 最近一次被结算撞见时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastSeenAt;

    /**
     * 备注/未对照原因
     */
    private String remark;

    /**
     * 目录更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
