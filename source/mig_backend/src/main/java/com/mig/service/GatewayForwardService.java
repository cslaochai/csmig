package com.mig.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mig.config.CryptoProperties;
import com.mig.config.GatewayConfig;
import com.mig.entity.GatewayLog;
import com.mig.entity.IdempotentRecord;
import com.mig.mapper.GatewayLogMapper;
import com.mig.mapper.IdempotentRecordMapper;
import com.mig.support.SecMessageCrypto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/**
 * 前置机核心转发：HIS 院内明文上送 → 局端段加签加密 → 转发医保局 → 回执局端段验签解密 → 明文返回 HIS。
 *
 * <p>分段口径（对齐真实医院部署）：HIS↔前置同属院内可信域，正常走内网明文 JSON；
 * 前置↔医保局为跨机构段，crypto.enabled=true 时走 SM2 签名 + SM4 数字信封，false（开发期）明文透传。
 *
 * <p>日志口径：{@code request_body}/{@code response_body} 一律落业务明文，供页面直接排障；
 * 若上送或回执本身是密文信封，原文另存 {@code request_raw}/{@code response_raw}，页面按需展开。
 * 历史上（旧版本）落过密文的记录仍原样保留，页面会标注「密文」。
 *
 * <p>重试口径：管理端不提供手工重发，重试在通道内按报文类型自动执行——
 * 连接未建立（报文没出本机）任何类型都重试；读超时/5xx（结果未知）只重试无副作用的查询类，
 * 资金类与写类不重放。确需重发时由 HIS 侧发起新请求，靠 (msg_type, trade_no) 幂等守卫兜住。
 */
@Slf4j
public class GatewayForwardService {

    private static final MediaType JSON_UTF8 = new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8);
    private static final String MSG_DAY_BILL = "dayBill";
    /** mip_idempotent.state 口径：0-处理中 1-成功 2-失败 */
    private static final int IDEM_PROCESSING = 0;
    private static final int IDEM_SUCCESS = 1;
    private static final int IDEM_FAIL = 2;

    private final RestClient upstream;
    private final GatewayLogMapper logMapper;
    private final IdempotentRecordMapper idempotentMapper;
    private final CryptoProperties cryptoProps;
    private final GatewayConfig.RetryProps retryProps;
    private final com.mig.support.StandardHeaderAssembler headerAssembler;
    /** 交易编号清单：局端路径、查询方向与敏感标记都从这里取，不在代码里散着写 */
    private final com.mig.config.InsureInterfaceCatalog catalog;
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** 前置→局端方向：局端公钥 + 本端签名私钥 */
    private volatile SecMessageCrypto mssSide;
    /** HIS→前置方向：只持本端私钥，用于解开 HIS 上送的信封（没有则退回原样透传） */
    private volatile SecMessageCrypto inboundSide;

    public GatewayForwardService(RestClient upstream, GatewayLogMapper logMapper,
                                 IdempotentRecordMapper idempotentMapper,
                                 GatewayConfig.UpstreamProps props, CryptoProperties cryptoProps,
                                 GatewayConfig.RetryProps retryProps,
                                 com.mig.support.StandardHeaderAssembler headerAssembler,
                                 com.mig.config.InsureInterfaceCatalog catalog) {
        this.upstream = upstream;
        this.logMapper = logMapper;
        this.idempotentMapper = idempotentMapper;
        this.cryptoProps = cryptoProps;
        this.retryProps = retryProps;
        this.headerAssembler = headerAssembler;
        this.catalog = catalog;
        log.info("[前置机] 启动，上游平台：{}，局端段国密：{}，上送自动重试：{}",
                props.getBaseUrl(), cryptoProps.isEnabled() ? "SM2签名+SM4加密（数字信封）" : "明文透传（开发期）",
                retryProps.isEnabled() ? ("最多 " + retryProps.getMaxAttempts() + " 次尝试") : "关闭");
        warnCertExpiry();
    }

    /** 启动自检：院方签名证书到期前 90 天告警，过期则直接报 ERROR（过期后医保局验签全拒） */
    private void warnCertExpiry() {
        try {
            var cert = com.mig.support.CertInspector.inspect(cryptoProps.getCertChain(),
                    "院方签名证书（csmig）", "前置→医保局报文 SM2 签名（私钥不出本机）");
            if ("EXPIRED".equals(cert.getStatus())) {
                log.error("[前置机] 院方签名证书已过期（到期时间 {}），医保局验签将拒绝全部业务，请立即换证", cert.getValidTo());
            } else if ("EXPIRING".equals(cert.getStatus())) {
                log.warn("[前置机] 院方签名证书将于 {} 到期，剩余 {} 天，请提前联系信息科换证",
                        cert.getValidTo(), cert.getDaysLeft());
            }
        } catch (Exception e) {
            log.warn("[前置机] 证书到期自检失败：{}", e.getMessage());
        }
    }

    /** 院内上送 → 局端段封装转发 → 回执解密后明文回 HIS */
    public String forward(String msgType, String body) {
        String inbound = body == null ? "" : body;
        // 院内段信封：能解开则得到业务体；明文平铺不是信封，plainRequest 同样为 null
        String plainRequest = null;
        // 是信封但解不开：原样透传，不再重复包头
        boolean passthroughEnvelope = false;
        if (isEnvelope(inbound)) {
            try {
                plainRequest = inboundSide().unpackEnvelope(inbound);
            } catch (Exception e) {
                log.warn("[前置机] HIS 段信封解封失败，按密文原文留档：{}", e.getMessage());
                passthroughEnvelope = true;
            }
        }
        // 明文平铺 / 已解信封都装配国标头；仅信封解不开时透传原文
        String businessBody = plainRequest != null ? plainRequest : inbound;
        String standardRequest = passthroughEnvelope ? null : headerAssembler.assemble(msgType, businessBody);
        String outboundBody = standardRequest != null ? standardRequest : inbound;
        String requestForLog = outboundBody;
        String requestRawForLog = plainRequest != null ? inbound : null;

        String tradeNo = extractTradeNo(requestForLog);
        // 幂等防重：同一 (报文类型, 交易号) 成功过就回放原回执，处理中拒绝重复提交，
        // 失败允许重试。避免 HIS 超时重发把同一笔结算重复穿到局端。
        String duplicateReceipt = idempotentGuard(msgType, tradeNo);
        if (duplicateReceipt != null) {
            return duplicateReceipt;
        }
        long start = System.currentTimeMillis();
        Long logId = null;
        String upstreamRaw = null;
        String bizReceipt = null;
        String errMsg = null;
        int success = 0;
        // 实际尝试次数（含首次），由 postWithRetry 回填，失败时写进错误信息便于 HIS 排障
        int[] attempts = {1};
        boolean readOnly = isQueryType(msgType);

        try {
            if (cryptoProps.isEnabled() && !MSG_DAY_BILL.equals(msgType)) {
                if (passthroughEnvelope) {
                    // 院内上送已是信封但本端解不开：直接透传，避免再包一层变成双层信封
                    log.warn("[前置机] 来文为密文信封且无法解封，按原样透传 msgType={}", msgType);
                    upstreamRaw = postWithRetry(msgType, upstreamPath(msgType), inbound, readOnly, attempts);
                    bizReceipt = unwrapOutbound(upstreamRaw);
                } else {
                    // 局端段：加签加密上送（国标报文整体进安全信封），回执验签解密
                    String outbound = mssSide().buildEnvelope(standardRequest);
                    upstreamRaw = postWithRetry(msgType, upstreamPath(msgType), outbound, readOnly, attempts);
                    // 局端正常会回信封；校验失败/参数错误时回的是明文 JSON，这里按「是信封才解」处理
                    bizReceipt = unwrapOutbound(upstreamRaw);
                }
            } else {
                // 开发期明文透传 / dayBill GET 无业务体（对账走专线，生产加 TLS）
                upstreamRaw = postWithRetry(msgType, upstreamPath(msgType), outboundBody, readOnly, attempts);
                bizReceipt = upstreamRaw;
            }
            success = isSuccess(bizReceipt) ? 1 : 0;
            if (success == 0) {
                errMsg = extractErrMsg(bizReceipt);
            }
            return bizReceipt;
        } catch (RestClientException e) {
            errMsg = "上游平台连接失败：" + e.getMessage() + retryHint(attempts[0]);
            log.error("[前置机] 转发失败 msgType={} tradeNo={} err={}", msgType, tradeNo, e.getMessage());
            bizReceipt = plainError(errMsg);
            return bizReceipt;
        } catch (Exception e) {
            errMsg = "局端报文安全处理失败：" + e.getMessage();
            log.error("[前置机] 转发异常 msgType={} tradeNo={} err={}", msgType, tradeNo, e.getMessage());
            bizReceipt = plainError(errMsg);
            return bizReceipt;
        } finally {
            int costMs = (int) (System.currentTimeMillis() - start);
            String responseRaw = upstreamRaw != null && !upstreamRaw.equals(bizReceipt) ? upstreamRaw : null;
            logId = saveLog(msgType, tradeNo, success, costMs, requestForLog, bizReceipt, errMsg,
                    requestRawForLog, responseRaw);
            markIdempotent(msgType, tradeNo, success, logId);
        }
    }

    /**
     * 日对账 GET 转发：HIS 侧 queryDayBill 不加封、局端侧 /gateway/dayBill 也是明文 GET，
     * 全程不进国密信封（对账数据按账期走专线/内网，生产再加 TLS）。失败不封信封原样回结构化 JSON，
     * HIS 侧按 code!=200 感知。
     */
    public String forwardDayBill(String billDate) {
        long start = System.currentTimeMillis();
        String response = null;
        int success = 0;
        String errMsg = null;
        int[] attempts = {1};
        try {
            response = withRetry(MSG_DAY_BILL, true, attempts, () -> getUtf8(uriBuilder -> uriBuilder.path("/gateway/dayBill")
                    .queryParam("billDate", billDate).build()));
            success = isSuccess(response) ? 1 : 0;
            if (success == 0) {
                errMsg = extractErrMsg(response);
            }
            return response;
        } catch (RestClientException e) {
            errMsg = "上游平台连接失败：" + e.getMessage() + retryHint(attempts[0]);
            log.error("[前置机] 日对账转发失败 billDate={} err={}", billDate, e.getMessage());
            return plainError(errMsg);
        } finally {
            saveLog(MSG_DAY_BILL, "-", success, (int) (System.currentTimeMillis() - start),
                    "-", response == null ? plainError(errMsg) : response, errMsg, null, null);
        }
    }

    /**
     * 医保局端路径：默认按交易编号走 /gateway/{编号}，局端不为任何语义名单独开路由。
     * 清单里给某个编号配了 upstream-path 时以配置为准（个别省要求加前缀）。
     */
    private String upstreamPath(String msgType) {
        com.mig.config.InsureInterfaceCatalog.InterfaceDef def = catalog.find(msgType);
        if (def != null && def.getUpstreamPath() != null && !def.getUpstreamPath().isBlank()) {
            return def.getUpstreamPath();
        }
        return "/gateway/" + msgType;
    }

    // ---------- 上送自动重试（管理端无手工重发入口，重试只在这里做） ----------

    private String postWithRetry(String msgType, String path, String body, boolean readOnly, int[] attemptBox) {
        return withRetry(msgType, readOnly, attemptBox, () -> postUtf8(path, body));
    }

    /**
     * 通道内重试：同一份报文（同一 msgid/信封）原样重发，避免局端把重试当新交易。
     *
     * <p>可重试口径：
     * <ul>
     *   <li>连接未建立（连接被拒/域名解析失败/不可达）：报文没出本机，任何类型重放都不会重复入账；</li>
     *   <li>读超时、5xx（结果未知）：只重放无副作用的查询类；</li>
     *   <li>资金类交易（结算/退费/撤销/冲正）一律不重放，结果未知交 HIS 结算台账核查后自行发起；</li>
     *   <li>4xx 与业务失败（infcode≠0）不重试：报文或业务本身被拒，重发不会变通。</li>
     * </ul>
     *
     * @param attemptBox 单元素数组，回填实际尝试次数（含首次），供失败时写进错误信息
     */
    private String withRetry(String msgType, boolean readOnly, int[] attemptBox,
                            java.util.function.Supplier<String> call) {
        int maxAttempts = retryProps.isEnabled() ? Math.max(1, retryProps.getMaxAttempts()) : 1;
        boolean funds = catalog.sensitive(msgType);
        for (int attempt = 1; ; attempt++) {
            attemptBox[0] = attempt;
            try {
                return call.get();
            } catch (RestClientException e) {
                if (attempt >= maxAttempts || !retryable(e, readOnly, funds)) {
                    throw e;
                }
                long waitMs = Math.max(0L, (long) retryProps.getBackoffMs() * attempt);
                log.warn("[前置机] 上送失败（{}），{}ms 后自动重试 第 {}/{} 次 msgType={} err={}",
                        notDelivered(e) ? "连接未建立" : "结果未知",
                        waitMs, attempt + 1, maxAttempts, msgType, e.getMessage());
                pause(waitMs);
            }
        }
    }

    private boolean retryable(RestClientException e, boolean readOnly, boolean funds) {
        // 4xx：报文格式/权限本身有问题，重发也不会通
        if (e instanceof org.springframework.web.client.HttpClientErrorException) {
            return false;
        }
        // 报文没出本机，重放安全（含资金类）
        if (notDelivered(e)) {
            return true;
        }
        // 结果未知：只重放无副作用的查询类，资金类与写类交回 HIS 决定
        return readOnly && !funds;
    }

    /** 是否「连接未建立」：请求根本没送达局端，可安全重放 */
    private static boolean notDelivered(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof java.net.ConnectException
                    || t instanceof java.net.NoRouteToHostException
                    || t instanceof java.net.UnknownHostException) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    private void pause(long waitMs) {
        if (waitMs <= 0) {
            return;
        }
        try {
            Thread.sleep(waitMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    /** 失败信息后缀：让 HIS 知道前置机已经自动试过几次 */
    private static String retryHint(int attempts) {
        return attempts > 1 ? "（前置机已自动重试 " + (attempts - 1) + " 次）" : "";
    }

    /** 查询类交易（direction=query）：无副作用，超时后重放安全 */
    private boolean isQueryType(String msgType) {
        com.mig.config.InsureInterfaceCatalog.InterfaceDef def = catalog.find(msgType);
        return def != null && "query".equals(def.getDirection());
    }

    /** 失败回执：明文返回结构化 JSON，不封安全信封 */
    private String plainError(String errMsg) {
        return "{\"code\":500,\"message\":\"" + escape(errMsg) + "\",\"data\":null}";
    }

    /**
     * 读上游响应统一按 UTF-8 解码。
     *
     * <p>RestClient 的 String 转换在对方响应头未声明 charset 时会落到 ISO-8859-1，
     * 中文回执（失败原因、患者姓名）会整段变成乱码——这也是之前「报文不对」的一部分。
     */
    private String postUtf8(String path, String body) {
        log.debug("[前置机] → {} 请求体前200：{}", path,
                body == null ? "null" : (body.length() > 200 ? body.substring(0, 200) : body));
        // 用字节体而不是 String：String 交给 RestClient 时可能被 Jackson 二次序列化成带引号的 JSON 字符串，
        // 局端 readTree 出来是 TextNode，就会报「不支持的报文安全版本：」这种看似版本错的怪错。
        byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = upstream.post()
                .uri(path)
                .contentType(JSON_UTF8)
                .accept(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(byte[].class);
        return decode(bytes);
    }

    private String getUtf8(java.util.function.Function<org.springframework.web.util.UriBuilder, java.net.URI> uri) {
        byte[] bytes = upstream.get()
                .uri(uri)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(byte[].class);
        return decode(bytes);
    }

    private String decode(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    /** 是否为 CSSSL 安全信封（只看版本字段，不解析业务） */
    private boolean isEnvelope(String body) {
        if (body == null || !body.contains(SecMessageCrypto.VERSION)) return false;
        try {
            return SecMessageCrypto.VERSION.equals(objectMapper.readTree(body).path("version").asText(null));
        } catch (Exception e) {
            return false;
        }
    }

    /** 尝试解局端回执：不是信封就原样返回 */
    private String unwrapOutbound(String body) {
        if (!isEnvelope(body)) return body;
        try {
            return mssSide().unpackEnvelope(body);
        } catch (Exception e) {
            log.warn("[前置机] 局端回执解封失败，按密文原文留档：{}", e.getMessage());
            return body;
        }
    }

    private SecMessageCrypto mssSide() {
        if (mssSide == null) {
            synchronized (this) {
                if (mssSide == null) {
                    // 局端段：配了局端公钥就走数字信封（一次一密的 SM4 密钥由局端公钥 SM2 加密随报文携带），
                    // 跨机构不需要同步任何对称密钥；没配则退回预共享 sm4-key-mss
                    mssSide = new SecMessageCrypto(cryptoProps, cryptoProps.getSm4KeyMss(),
                            cryptoProps.getMssPublicKey());
                    log.info("[前置机] 局端段安全通道就绪（前置↔医保局，{}）",
                            cryptoProps.getMssPublicKey() == null ? "预共享 SM4" : "SM2 数字信封");
                }
            }
        }
        return mssSide;
    }

    private SecMessageCrypto inboundSide() {
        if (inboundSide == null) {
            synchronized (this) {
                if (inboundSide == null) {
                    inboundSide = new SecMessageCrypto(cryptoProps, null, null);
                }
            }
        }
        return inboundSide;
    }

    /** 从业务报文里粗提 tradeNo（用于日志关联，失败不阻断） */
    private String extractTradeNo(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(body);
            String t = node.path("tradeNo").asText(null);
            if (t != null) return t;
            return node.path("data").path("tradeNo").asText(null);
        } catch (Exception e) {
            return null;
        }
    }

    /** 判断业务回执是否成功（code=200且data.infcode=0） */
    private boolean isSuccess(String response) {
        if (response == null) return false;
        try {
            JsonNode root = objectMapper.readTree(response);
            int code = root.path("code").asInt(-1);
            if (code != 200) return false;
            JsonNode data = root.path("data");
            if (data.isMissingNode() || data.isNull()) return true;
            return data.path("infcode").asInt(0) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private String extractErrMsg(String response) {
        if (response == null) return null;
        try {
            JsonNode root = objectMapper.readTree(response);
            JsonNode data = root.path("data");
            if (data.has("errMsg")) return data.path("errMsg").asText();
            return root.path("message").asText(null);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 幂等守卫：
     * <ul>
     *   <li>无实际交易号（空/-）直接放行；</li>
     *   <li>已成功 → 回放原回执，不再穿局端；</li>
     *   <li>处理中 → 拒绝重复提交；</li>
     *   <li>失败/已撤销 → 允许重试，重置为处理中。</li>
     * </ul>
     *
     * @return null 表示放行本次转发；非 null 表示直接作为回执返回
     */
    private String idempotentGuard(String msgType, String tradeNo) {
        if (tradeNo == null || tradeNo.isBlank() || "-".equals(tradeNo)) {
            return null;
        }
        String type = truncate(msgType, 64);
        String no = truncate(tradeNo, 64);
        IdempotentRecord existing = findIdempotent(type, no);
        if (existing != null) {
            int state = existing.getState() == null ? IDEM_PROCESSING : existing.getState();
            if (state == IDEM_SUCCESS) {
                String replay = replayOf(existing);
                if (replay != null) {
                    log.info("[前置机] 幂等命中，回放原回执 msgType={} tradeNo={}", type, no);
                    return replay;
                }
            }
            if (state == IDEM_PROCESSING) {
                return plainError("重复交易：同一交易号正在处理中，请勿重复提交");
            }
            // 失败 / 已撤销：允许重试
            existing.setState(IDEM_PROCESSING);
            existing.setUpdatedAt(LocalDateTime.now());
            idempotentMapper.updateById(existing);
            return null;
        }
        IdempotentRecord row = new IdempotentRecord();
        row.setMsgType(type);
        row.setTradeNo(no);
        row.setState(IDEM_PROCESSING);
        row.setFirstSeen(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        try {
            idempotentMapper.insert(row);
            return null;
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发重复：另一请求已先占位
            IdempotentRecord race = findIdempotent(type, no);
            if (race != null && race.getState() != null && race.getState() == IDEM_SUCCESS) {
                String replay = replayOf(race);
                if (replay != null) {
                    return replay;
                }
            }
            return plainError("重复交易：同一交易号正在处理中，请勿重复提交");
        }
    }

    private IdempotentRecord findIdempotent(String type, String no) {
        return idempotentMapper.selectOne(new LambdaQueryWrapper<IdempotentRecord>()
                .eq(IdempotentRecord::getMsgType, type)
                .eq(IdempotentRecord::getTradeNo, no)
                .last("LIMIT 1"));
    }

    /** 原成功回执原文；查不到则返回 null（退化为按新交易处理） */
    private String replayOf(IdempotentRecord row) {
        if (row.getLogId() == null) {
            return null;
        }
        GatewayLog orig = logMapper.selectById(row.getLogId());
        if (orig == null || orig.getResponseBody() == null || orig.getResponseBody().isBlank()) {
            return null;
        }
        return orig.getResponseBody();
    }

    private void markIdempotent(String msgType, String tradeNo, int success, Long logId) {
        if (tradeNo == null || tradeNo.isBlank() || "-".equals(tradeNo)) {
            return;
        }
        try {
            IdempotentRecord row = findIdempotent(truncate(msgType, 64), truncate(tradeNo, 64));
            if (row == null) {
                return;
            }
            row.setState(success == 1 ? IDEM_SUCCESS : IDEM_FAIL);
            if (logId != null) {
                row.setLogId(logId);
            }
            row.setUpdatedAt(LocalDateTime.now());
            idempotentMapper.updateById(row);
        } catch (Exception e) {
            log.warn("[前置机] 幂等状态更新失败 msgType={} tradeNo={} err={}", msgType, tradeNo, e.getMessage());
        }
    }

    private Long saveLog(String msgType, String tradeNo, int success, int costMs,
                         String requestBody, String responseBody, String errMsg,
                         String requestRaw, String responseRaw) {
        try {
            GatewayLog row = new GatewayLog();
            row.setMsgType(truncate(msgType, 32));
            row.setTradeNo(tradeNo == null || tradeNo.isEmpty() ? "-" : truncate(tradeNo, 64));
            row.setSuccess(success);
            row.setCostMs(costMs);
            // 业务明文优先落库；密文原文单独留档，页面不默认展示
            row.setRequestBody(truncate(requestBody, 16384));
            row.setRequestRaw(truncate(requestRaw, 16384));
            row.setResponseBody(truncate(responseBody, 16384));
            row.setResponseRaw(truncate(responseRaw, 16384));
            row.setErrMsg(errMsg);
            logMapper.insert(row);
            return row.getId();
        } catch (Exception e) {
            log.warn("[前置机] 日志落库失败 msgType={} tradeNo={} err={}", msgType, tradeNo, e.getMessage());
            return null;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s;
        return s.substring(0, max) + "...[truncated]";
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\"", "'").replace("\\", "\\\\").replace("\n", " ");
    }
}
