package com.mig.auth.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 登录口令传输加密配置（yml 的 mig.security.sm2.* 段，对齐 cslk 的 his.security.sm2.*）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "mig.security.sm2")
public class PasswordCryptoProperties {

    /**
     * 16 进制 SM2 私钥（64 个 hex 字符）。必填，缺失或格式非法直接启动失败。
     */
    private String privateKey = "";

    /**
     * 16 进制 SM2 公钥（130 个 hex 字符，含 04 前缀）。留空则从私钥推导；
     * 配了就必须与私钥同源，否则启动失败。
     */
    private String publicKey = "";
}
