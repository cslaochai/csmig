package com.mig.controller;

import com.mig.common.Result;
import com.mig.config.InsureInterfaceCatalog;
import com.mig.config.InsureInterfaceCatalog.InterfaceDef;
import com.mig.service.GatewayForwardService;
import com.mig.service.PrecheckService;
import com.mig.service.SettleRecordService;
import com.mig.service.SignService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

/**
 * 前置机统一入口：HIS 所有医保请求都打到这里，按报文类型转发上游。
 *
 * <p>路径与 csmis 对齐：/gateway/{msgType} 透传，msgType 即国标交易编号。
 * 前置机不提供任何语义化别名路由——/insure/person/query 这类非标通道已下线，参保核验统一走 1101。
 * 编号合法性以 insure-interface-catalog.yml 为准：不在清单里、或清单标注本机构不适用的（如药店 2101），
 * 直接回错误，不向局端发一眼就知道要被退的报文。
 * /gateway/dayBill 是院内运维取数口（GET 无体，不进国密信封），对总账的规范交易是 3201。
 */
@Slf4j
@RestController
public class GatewayController {

    private final GatewayForwardService forwardService;
    private final InsureInterfaceCatalog catalog;
    private final SignService signService;
    private final SettleRecordService settleRecordService;
    private final PrecheckService precheckService;

    public GatewayController(GatewayForwardService forwardService, InsureInterfaceCatalog catalog,
                             SignService signService, SettleRecordService settleRecordService,
                             PrecheckService precheckService) {
        this.forwardService = forwardService;
        this.catalog = catalog;
        this.signService = signService;
        this.settleRecordService = settleRecordService;
        this.precheckService = precheckService;
    }

    /**
     * 通用报文转发：/gateway/2201、/gateway/2303、/gateway/2401、/gateway/4101…
     */
    @PostMapping("/gateway/{msgType}")
    public Object gateway(@PathVariable String msgType, @RequestBody(required = false) String body) {
        InterfaceDef def = catalog.find(msgType);
        if (def == null) {
            log.warn("[前置机] 拦截非规范交易编号 {}，报文未上送", msgType);
            return Result.error(400, "非规范交易编号 " + msgType + "，不在医保接口清单内");
        }
        if (!def.isApplicable()) {
            log.warn("[前置机] 拦截本机构不适用交易 {} {}，报文未上送", msgType, def.getName());
            return Result.error(400, "交易 " + msgType + "（" + def.getName() + "）不适用于本机构");
        }
        if (!def.isEnabled()) {
            log.warn("[前置机] 交易 {} 已在清单中停用，报文未上送", msgType);
            return Result.error(400, "交易 " + msgType + "（" + def.getName() + "）已停用");
        }
        // 签到/签退：走会话服务，保证「局端会话状态」与「本地会话状态」一致
        if (SignService.SIGN_IN.equals(msgType) || SignService.SIGN_OUT.equals(msgType)) {
            SignService.SignResult r = SignService.SIGN_IN.equals(msgType)
                    ? signService.signIn("HIS 主动签到")
                    : signService.signOut("HIS 主动签退");
            return r.raw != null ? r.raw : Result.error(502, "签到通道异常：" + r.errMsg);
        }
        // 未签到不放行：与其让局端逐笔退回，不如在这里就说清楚原因
        if (!signService.ensureSession(msgType)) {
            log.warn("[前置机] 未签到，交易 {} 已拦截", msgType);
            return Result.error(503, "医保前置机今日未签到，交易 " + msgType
                    + " 已拒绝（原因见 /admin/sign/status）");
        }
        String response = forwardService.forward(msgType, body);
        // 结算/撤销回执落单：落单失败只记日志，不影响已返回给 HIS 的回执
        try {
            settleRecordService.record(msgType, body, response);
        } catch (Exception e) {
            log.warn("[结算落单] {} 落单失败（回执已返回 HIS）：{}", msgType, e.getMessage());
        }
        // 审核结论落台账：3101/3102 落结论，3103 回写医生处置
        try {
            precheckService.record(msgType, body, response);
        } catch (Exception e) {
            log.warn("[事前审核] {} 落库失败（回执已返回 HIS）：{}", msgType, e.getMessage());
        }
        return response;
    }

    /** 日对账（HIS 拉对方账）：GET 无请求体，透传明文，不进国密信封 */
    @GetMapping("/gateway/dayBill")
    public String dayBill(@RequestParam String billDate) {
        return forwardService.forwardDayBill(billDate);
    }
}