package com.mig.vo;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 目录对照概览（/admin/dict-map/overview）：一眼看清对照率，以及该先补哪几条。
 */
@Data
public class DictMapOverviewVO implements Serializable {

    /** 对照行总数（有院内码的当前版本行） */
    private long total;

    /** 已对照数 */
    private long matched;

    /** 未对照数 */
    private long unmatched;

    /** 对照率（百分数，如 87.50 表示 87.5%） */
    private BigDecimal matchRate;

    /** 按目录类型分组的对照情况 */
    private List<DictTypeStatVO> types;

    /** 待对照清单 TOP 10（按被结算撞见次数降序，撞得最多的先补） */
    private List<DictCacheVO> topPending;
}
