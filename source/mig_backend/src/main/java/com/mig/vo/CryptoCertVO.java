package com.mig.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * 密钥与证书台账行：页面直接展示，不再用静态清单糊弄。
 */
@Data
public class CryptoCertVO implements Serializable {

    /** 名称（页面左侧列） */
    private String name;

    /** 用途（签名 / 验签 / 加密会话密钥 / 信任链） */
    private String purpose;

    /** 证书主体 DN；纯公钥时为空 */
    private String subject;

    /** 颁发者 DN */
    private String issuer;

    /** 序列号（16 进制） */
    private String serial;

    /** 签名算法（如 SM3withSM2） */
    private String algorithm;

    /** 生效时间 yyyy-MM-dd HH:mm */
    private String validFrom;

    /** 到期时间 yyyy-MM-dd HH:mm */
    private String validTo;

    /** 剩余天数；纯公钥或解析失败为 null */
    private Long daysLeft;

    /** VALID / EXPIRING（≤30 天）/ EXPIRED / PUBLIC_KEY / MISSING / ERROR */
    private String status;

    /** 状态中文说明 */
    private String statusText;

    /** 来源文件（classpath 相对路径，便于运维定位） */
    private String source;
}
