package com.mig.service;

import com.mig.entity.ReconDiff;
import com.mig.entity.ReconMonth;
import com.mig.mapper.ReconDiffMapper;
import com.mig.mapper.ReconMonthMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 对账落库：头 + 差异一次性写完。
 *
 * <p>单独成类是为了让事务真的生效——同一个类里自调用 @Transactional 是无效的。
 * 每次都「先删旧差异、再写新差异」，所以重复跑同一天不会堆垃圾。
 */
@Slf4j
@Service
public class ReconPersistService {

    private final ReconMonthMapper monthMapper;
    private final ReconDiffMapper diffMapper;

    public ReconPersistService(ReconMonthMapper monthMapper, ReconDiffMapper diffMapper) {
        this.monthMapper = monthMapper;
        this.diffMapper = diffMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public void save(ReconMonth header, List<ReconDiff> diffs, boolean replaceDiffs) {
        if (header.getId() == null) {
            monthMapper.insert(header);
        } else {
            monthMapper.updateById(header);
        }
        if (!replaceDiffs) {
            return;
        }
        diffMapper.delete(Wrappers.<ReconDiff>lambdaQuery().eq(ReconDiff::getReconId, header.getId()));
        for (ReconDiff d : diffs) {
            d.setReconId(header.getId());
            diffMapper.insert(d);
        }
        log.info("[对账] {} ~ {} 落库：我方{}笔 局端{}笔 差异{}笔", header.getBegnDate(), header.getEndDate(),
                header.getOurCount(), header.getTheirCount(), diffs.size());
    }
}
