package com.mig.service;

import com.mig.config.GatewayConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

/**
 * 签到守护：启动签、每日定时签、营业时段巡检补签。
 *
 * <p>这三条都没有人工按钮。运维要看的是「今天签上没有、为什么没签上」，
 * 那由 /admin/sign/status 回答。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SignScheduler {

    /** 巡检窗口：门诊开诊前到夜间收口之间 */
    private static final LocalTime WATCH_FROM = LocalTime.of(6, 0);
    private static final LocalTime WATCH_TO = LocalTime.of(22, 0);

    private final SignService signService;
    private final GatewayConfig.SignProps props;

    /** 启动签：只在本日会话无效时签，避免重启就把局端流水刷乱 */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (!props.isEnabled() || !props.isOnStartup()) {
            return;
        }
        if (signService.isSessionValid()) {
            return;
        }
        SignService.SignResult r = signService.signIn("网关启动");
        if (!r.success) {
            log.error("[签到] 启动签到失败：{}；在签上之前业务交易会被拒绝", r.errMsg);
        }
    }

    /** 每日定时签：默认 06:30，早于门诊开诊，留出处置时间 */
    @Scheduled(cron = "${mig.sign.cron:0 30 6 * * ?}")
    public void dailySignIn() {
        if (!props.isEnabled()) {
            return;
        }
        signService.signIn("每日定时");
    }

    /** 巡检补签：营业时段内每 5 分钟看一眼，没会话就补（连续失败会被 SignService 拦下） */
    @Scheduled(cron = "0 */5 * * * ?")
    public void watch() {
        if (!props.isEnabled() || !props.isEnforce()) {
            return;
        }
        LocalTime now = LocalTime.now();
        if (now.isBefore(WATCH_FROM) || now.isAfter(WATCH_TO)) {
            return;
        }
        if (signService.isSessionValid()) {
            return;
        }
        signService.signIn("巡检补签");
    }
}
