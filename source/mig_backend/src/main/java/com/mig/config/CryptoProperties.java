package com.mig.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 前置机报文安全配置（mig.crypto.*）。
 *
 * <p>分段口径：HIS↔前置同属院内可信域，走内网明文 JSON，不做报文级国密；
 * 前置↔医保局为跨机构段，由本配置控制 SM2 签名 + SM4 数字信封。局端密钥不进院内。
 * 签名：发医保局用本端证书签名；回执验医保局证书链。
 */
@Data
@Component
@ConfigurationProperties(prefix = "mig.crypto")
public class CryptoProperties {

    /** 局端段国密开关：false=明文透传（开发期）；true=局端段验签 + SM4 加密转发 */
    private boolean enabled = false;

    /** 局端段 SM4 会话密钥（32 位十六进制，与医保局端一致；配了局端公钥时仅作兜底） */
    private String sm4KeyMss = "";

    /**
     * 医保局端 SM2 公钥 PEM（前置 → 局端方向的数字信封用）。
     *
     * <p>配置后该段的会话密钥不再预共享：每次转发随机生成 SM4 密钥，用这把局端公钥 SM2 加密
     * 后随信封携带（{@code keyEnc}），局端用自己的私钥解。跨机构不需要同步任何对称密钥。
     * 留空则退回 {@link #sm4KeyMss} 预共享模式（仅限内网联调）。</p>
     */
    private Resource mssPublicKey;

    /** 本端 SM2 签名私钥 PEM（classpath 资源路径） */
    private Resource privateKey;

    /** 本端证书链 PEM（叶子 + SUB_CA，csssl 签发） */
    private Resource certChain;

    /** 信任根：csssl 根证书 PEM */
    private Resource rootCa;

    /** 信任链：csssl SUB_CA 证书 PEM */
    private Resource subCa;

    /** 报文时间窗（秒），超窗按重放拒绝 */
    private int clockSkewSeconds = 300;

    /**
     * 演示用：模拟本端证书状态 VALID｜EXPIRED｜REVOKED（默认 VALID）。
     * 非 VALID 时局端段封装直接拒绝，便于演示证书失效链路；真实过期以证书 notAfter 为准。
     */
    private String simulateCertStatus = "VALID";

    /**
     * 演示用：吊销的证书序列号（十六进制，逗号分隔）。
     * 验签时对端证书序列号命中即拒绝（替代 CRL 的轻量模拟）。
     */
    private String revokedSerials = "";
}
