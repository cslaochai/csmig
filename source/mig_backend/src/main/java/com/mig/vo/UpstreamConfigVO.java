package com.mig.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 医保上游网关配置（/admin/config 系统配置页）。
 */
@Data
public class UpstreamConfigVO implements Serializable {

    /**
     * 上级医保平台接口地址
     */
    private String upstreamUrl;

    /**
     * 连接超时（毫秒）
     */
    private Integer connectTimeoutMs;

    /**
     * 读取超时（毫秒）
     */
    private Integer readTimeoutMs;

    /**
     * 局端段国密是否开启（true=SM2 签名 + SM4 数字信封）
     */
    private Boolean cryptoEnabled;

    /**
     * 当前运行模式（生产/开发）
     */
    private String cryptoMode;

    /**
     * 报文时间窗（秒），超出按重放拒绝
     */
    private Integer clockSkewSeconds;
}
