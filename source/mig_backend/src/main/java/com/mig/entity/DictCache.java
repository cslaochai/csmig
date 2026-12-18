package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 医保目录与院内对照。
 *
 * <p>一张表两种行，靠 hisCode 是否为空区分：
 * <ul>
 *   <li>hisCode 为空：目录下载（1301/1302/1303）落进来的医保侧目录行，回答「医保有什么」。</li>
 *   <li>hisCode 非空：院内码 ↔ 医保码的对照关系，回答「我们报的这个码，局端算成什么」。</li>
 * </ul>
 *
 * <p>换码不覆盖：老行 curFlag=0 + expDate=当天，新行另起一条 effDate=当天，
 * 这样历史结算单永远能查到当时的对照口径（飞检要的就是这个）。
 */
@Data
@TableName("mip_dict_cache")
public class DictCache {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 目录类型：DRUG-药品 DIAG-诊疗项目 MAT-医用耗材 IVD-体外诊断试剂 OTHER-待归类 */
    private String dictType;

    /** 院内编码（为空表示只有医保侧，尚未与院内码对照） */
    private String hisCode;

    /** 院内名称（对照时的快照，院内改名后仍可回溯） */
    private String hisName;

    /** 医保编码 */
    private String mediCode;

    /** 医保名称 */
    private String mediName;

    /** 0-未对照 1-已对照 */
    private Integer matchStatus;

    /** 医保类别：甲/乙/丙 */
    private String payClass;

    /** 先自付比例，0.1000 表示 10% */
    private BigDecimal selfRatio;

    /** 医保限价，空为不限价 */
    private BigDecimal limitPrice;

    /** 规格快照（7片/盒 与 28片/盒 必须能区分，否则就是官方通报的错配） */
    private String spec;

    /** 计价单位 */
    private String unit;

    /** 本条对照生效日 */
    private LocalDate effDate;

    /** 失效日，空为至今有效 */
    private LocalDate expDate;

    /** 1-当前版本 0-历史版本 */
    private Integer curFlag;

    /** 1-人工 2-3301上传 3-1316同步 4-结算时撞见（待对照） */
    private Integer source;

    /** 目录版本号（增量同步水位） */
    private String syncVer;

    /** 被结算撞见次数（source=4 时用于排补录优先级） */
    private Integer seenCnt;

    /** 最近一次被结算撞见时间 */
    private LocalDateTime lastSeenAt;

    /** 备注/未对照原因 */
    private String remark;

    private LocalDateTime updatedAt;
}
