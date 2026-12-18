package com.mig.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mig.entity.DictCache;
import com.mig.vo.DictTypeStatVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface DictCacheMapper extends BaseMapper<DictCache> {

    /**
     * 对照情况按目录类型统计（只统计有院内码的对照行，纯目录行不算进对照率分母）。
     */
    @Select("""
            SELECT dict_type AS dictType,
                   COUNT(*) AS total,
                   COALESCE(SUM(match_status = 1), 0) AS matched
            FROM mip_dict_cache
            WHERE his_code IS NOT NULL
            GROUP BY dict_type
            """)
    List<DictTypeStatVO> selectTypeStats();

    /**
     * 批量落「结算撞见但没对上」的行。单条 insert 循环在百条明细时太慢，
     * 但一次结算的未对照项通常只有个位数，这里用一条多值 insert 兜住。
     */
    @Insert("""
            <script>
            INSERT INTO mip_dict_cache
                (id, dict_type, his_code, his_name, medi_code, medi_name, match_status,
                 pay_class, self_ratio, limit_price, spec, unit,
                 eff_date, exp_date, cur_flag, source, sync_ver, seen_cnt, last_seen_at, remark)
            VALUES
            <foreach collection="list" item="i" separator=",">
                (#{i.id}, #{i.dictType}, #{i.hisCode}, #{i.hisName}, #{i.mediCode}, #{i.mediName}, #{i.matchStatus},
                 #{i.payClass}, #{i.selfRatio}, #{i.limitPrice}, #{i.spec}, #{i.unit},
                 #{i.effDate}, #{i.expDate}, #{i.curFlag}, #{i.source}, #{i.syncVer}, #{i.seenCnt},
                 #{i.lastSeenAt}, #{i.remark})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("list") List<DictCache> list);

    /**
     * 待对照行被再次撞见：次数 +1、记时间。一条 UPDATE 覆盖整批，
     * 因为对这一批行的操作完全相同（都是 +1）。
     */
    @Update("""
            <script>
            UPDATE mip_dict_cache
               SET seen_cnt = seen_cnt + 1, last_seen_at = #{now}
             WHERE id IN
             <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int touchSeen(@Param("ids") List<Long> ids, @Param("now") LocalDateTime now);
}
