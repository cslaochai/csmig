package com.mig.support;

import com.mig.vo.CryptoCertVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;

import java.io.InputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 证书台账解析：把 classpath 里的 PEM 变成页面上能看懂的证书行。
 *
 * <p>只读、不改证书；解析失败也返回一行（状态 ERROR），避免页面因为某张证书坏掉整页空白。
 */
@Slf4j
public class CertInspector {

    static {
        if (java.security.Security.getProvider("BC") == null) {
            java.security.Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        }
    }

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 到期前预警天数：给信息科留出向医保局申请换证的时间 */
    public static final long EXPIRING_DAYS = 90;

    private CertInspector() {
    }

    /**
     * 解析证书（支持 PEM 里带多张，取第一张）。
     *
     * @param resource 证书资源，可为 null（未配置）
     * @param name     页面名称
     * @param purpose  用途说明
     */
    public static CryptoCertVO inspect(Resource resource, String name, String purpose) {
        CryptoCertVO vo = base(name, purpose, resource);
        if (resource == null) {
            vo.setStatus("MISSING");
            vo.setStatusText("未配置");
            return vo;
        }
        try (InputStream in = resource.getInputStream()) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509", "BC");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(in);
            vo.setSubject(cert.getSubjectX500Principal().getName());
            vo.setIssuer(cert.getIssuerX500Principal().getName());
            vo.setSerial(cert.getSerialNumber().toString(16).toUpperCase());
            vo.setAlgorithm(cert.getSigAlgName());
            LocalDateTime from = cert.getNotBefore().toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
            LocalDateTime to = cert.getNotAfter().toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
            vo.setValidFrom(from.format(DT));
            vo.setValidTo(to.format(DT));
            long days = Duration.between(LocalDateTime.now(), to).toDays();
            vo.setDaysLeft(days);
            if (days < 0) {
                vo.setStatus("EXPIRED");
                vo.setStatusText("已过期 " + (-days) + " 天");
            } else if (days <= EXPIRING_DAYS) {
                vo.setStatus("EXPIRING");
                vo.setStatusText("即将到期（剩 " + days + " 天，请提前换证）");
            } else {
                vo.setStatus("VALID");
                vo.setStatusText("有效（剩 " + days + " 天）");
            }
        } catch (Exception e) {
            log.warn("[证书台账] 解析失败 {}：{}", name, e.getMessage());
            vo.setStatus("ERROR");
            vo.setStatusText("解析失败：" + e.getMessage());
        }
        return vo;
    }

    /** 纯公钥（没有证书外壳，因此没有有效期） */
    public static CryptoCertVO publicKey(Resource resource, String name, String purpose) {
        CryptoCertVO vo = base(name, purpose, resource);
        if (resource == null) {
            vo.setStatus("MISSING");
            vo.setStatusText("未配置（退回预共享 SM4）");
            return vo;
        }
        vo.setAlgorithm("SM2");
        vo.setStatus("PUBLIC_KEY");
        vo.setStatusText("已配置（公钥无有效期）");
        return vo;
    }

    private static CryptoCertVO base(String name, String purpose, Resource resource) {
        CryptoCertVO vo = new CryptoCertVO();
        vo.setName(name);
        vo.setPurpose(purpose);
        vo.setSource(resource == null ? "-" : String.valueOf(resource.getDescription()).replace("class path resource [", "").replace("]", ""));
        return vo;
    }
}
