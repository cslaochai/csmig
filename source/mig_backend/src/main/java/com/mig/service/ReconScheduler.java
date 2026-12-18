package com.mig.service;

import com.mig.config.GatewayConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 日对账：每天 01:30 对昨天跑一次 3201（不平自动拉 3202 定位）。
 *
 * <p>真实医院就是这么跑的：夜间账结完，凌晨对前一日，早上财务看到的是「平/不平 + 差哪几张」。
 * 手动补跑由 /admin/recon/run 指定账期。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconScheduler {

    private final ReconService reconService;
    private final GatewayConfig.ReconProps props;

    @Scheduled(cron = "${mig.recon.cron:0 30 1 * * ?}")
    public void daily() {
        if (!props.isEnabled()) {
            return;
        }
        LocalDate day = LocalDate.now().minusDays(1);
        try {
            var vo = reconService.run(day, day);
            if (vo.getStatus() != null && vo.getStatus() == 1) {
                log.info("[对账] {} 平：我方{}笔 局端{}笔", day, vo.getOurCount(), vo.getTheirCount());
            } else {
                log.warn("[对账] {} 不平：我方{}笔/{}元 局端{}笔/{}元 差异{}笔 {}",
                        day, vo.getOurCount(), vo.getOurTotal(), vo.getTheirCount(), vo.getTheirTotal(),
                        vo.getDiffCount(), vo.getErrMsg() == null ? "" : vo.getErrMsg());
            }
        } catch (Exception e) {
            log.error("[对账] {} 执行异常", day, e);
        }
    }
}
