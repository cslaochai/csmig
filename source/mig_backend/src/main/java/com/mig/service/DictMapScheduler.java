package com.mig.service;

import com.mig.config.GatewayConfig;
import com.mig.vo.DictSyncResultVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 目录对照的每日同步：从局端拉 1316，把对照关系对齐。
 *
 * <p>为什么必须定时：医保目录每年调整、耗材换规格、国谈药落地，局端的对照关系会变；
 * 本地不跟着变，就会出现「上次能报、这次报不了」这种最难查的故障。
 *
 * <p>失败不抛：同步不上只影响对照率，不能影响当天结算；日志留痕，管理端可手工再触发。
 */
@Slf4j
@Component
public class DictMapScheduler {

    private final DictMapService dictMapService;
    private final GatewayConfig.DictProps dictProps;

    public DictMapScheduler(DictMapService dictMapService, GatewayConfig.DictProps dictProps) {
        this.dictMapService = dictMapService;
        this.dictProps = dictProps;
    }

    @Scheduled(cron = "${mig.dict.sync-cron:0 10 2 * * ?}")
    public void dailySync() {
        if (!dictProps.isEnabled()) {
            return;
        }
        try {
            DictSyncResultVO vo = dictMapService.syncFromUpstream();
            if (vo.getErrMsg() != null) {
                log.warn("[目录对照] 每日同步失败：{}", vo.getErrMsg());
            } else {
                log.info("[目录对照] 每日同步完成：总 {} 新增 {} 更新 {}", vo.getTotal(), vo.getInserted(), vo.getUpdated());
            }
        } catch (Exception e) {
            log.warn("[目录对照] 每日同步异常：{}", e.getMessage());
        }
    }
}
