package com.mig.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mig.entity.PrecheckRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface PrecheckRecordMapper extends BaseMapper<PrecheckRecord> {

    /**
     * 按规则聚合：哪条规则触发最多、涉及多少钱、波及多少次审核。
     *
     * <p>用 JSON_TABLE 把 volainfo 展开，避免为了统计再去拆一张规则明细表——
     * 规则条数不固定，拆表反而让一次审核变成 N 行。
     */
    @Select("""
            SELECT jt.rule_code                        AS ruleCode,
                   jt.rule_name                        AS ruleName,
                   COUNT(*)                            AS hitCnt,
                   COUNT(DISTINCT p.biz_no)            AS caseCnt,
                   ROUND(SUM(IFNULL(jt.vola_amt, 0)), 2) AS volaAmt
            FROM mip_precheck p
                     JOIN JSON_TABLE(p.volainfo, '$[*]' COLUMNS (
                        rule_code VARCHAR(64) PATH '$.rule_code',
                        rule_name VARCHAR(64) PATH '$.rule_name',
                        vola_amt  DECIMAL(12, 2) PATH '$.vola_amt'
                        )) jt
            WHERE p.created_at >= #{begin}
              AND p.created_at < #{end}
              AND p.result = 1
            GROUP BY jt.rule_code, jt.rule_name
            ORDER BY hitCnt DESC
            """)
    List<Map<String, Object>> statsByRule(@Param("begin") LocalDateTime begin,
                                          @Param("end") LocalDateTime end);

    /** 审核概览：总次数、违规次数、违规率、涉及金额 */
    @Select("""
            SELECT COUNT(*)                                      AS totalCnt,
                   SUM(CASE WHEN result = 1 THEN 1 ELSE 0 END)   AS volaCnt,
                   ROUND(SUM(IFNULL(vola_amt, 0)), 2)            AS volaAmt,
                   ROUND(SUM(IFNULL(fee_total, 0)), 2)           AS feeTotal,
                   SUM(CASE WHEN result = 1 AND handle_status = 0 THEN 1 ELSE 0 END) AS pendingCnt
            FROM mip_precheck
            WHERE created_at >= #{begin}
              AND created_at < #{end}
            """)
    Map<String, Object> overview(@Param("begin") LocalDateTime begin,
                                 @Param("end") LocalDateTime end);
}
