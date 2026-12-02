package com.mig.controller;

import com.mig.service.GatewayForwardService;
import org.springframework.web.bind.annotation.*;

/**
 * 前置机统一入口：HIS 所有医保请求都打到这里，按报文类型转发上游。
 *
 * <p>路径与 csmis 对齐：/gateway/{msgType} 透传，msgType 即国标交易编号。
 * 前置机不提供任何语义化别名路由——/insure/person/query 这类非标通道已下线，
 * 参保核验统一走 1101。
 * /gateway/dayBill 是院内运维取数口（GET 无体，不进国密信封），对总账的规范交易是 3201。
 */
@RestController
public class GatewayController {

    private final GatewayForwardService forwardService;

    public GatewayController(GatewayForwardService forwardService) {
        this.forwardService = forwardService;
    }

    /**
     * 通用报文转发：/gateway/2201、/gateway/2303、/gateway/2401、/gateway/4101…
     */
    @PostMapping("/gateway/{msgType}")
    public String gateway(@PathVariable String msgType, @RequestBody(required = false) String body) {
        return forwardService.forward(msgType, body);
    }

    /** 日对账（HIS 拉对方账）：GET 无请求体，透传明文，不进国密信封 */
    @GetMapping("/gateway/dayBill")
    public String dayBill(@RequestParam String billDate) {
        return forwardService.forwardDayBill(billDate);
    }
}
