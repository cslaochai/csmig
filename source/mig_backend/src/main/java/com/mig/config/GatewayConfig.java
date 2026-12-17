package com.mig.config;

import com.mig.service.GatewayForwardService;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class GatewayConfig {

    @Bean
    @ConfigurationProperties(prefix = "mig.upstream")
    public UpstreamProps upstreamProps() {
        return new UpstreamProps();
    }

    @Bean("upstreamRestClient")
    public RestClient upstreamRestClient(UpstreamProps props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.getConnectTimeoutMs());
        factory.setReadTimeout(props.getReadTimeoutMs());
        return RestClient.builder().baseUrl(props.getBaseUrl()).requestFactory(factory).build();
    }

    @Bean
    public com.mig.support.StandardHeaderAssembler standardHeaderAssembler(HeadProps headProps) {
        return new com.mig.support.StandardHeaderAssembler(headProps);
    }

    @Bean
    public GatewayForwardService gatewayForwardService(RestClient upstreamRestClient,
                                                       com.mig.mapper.GatewayLogMapper logMapper,
                                                       com.mig.mapper.IdempotentRecordMapper idempotentMapper,
                                                       UpstreamProps props,
                                                       com.mig.config.CryptoProperties cryptoProps,
                                                       com.mig.support.StandardHeaderAssembler assembler,
                                                       com.mig.config.InsureInterfaceCatalog catalog) {
        return new GatewayForwardService(upstreamRestClient, logMapper, idempotentMapper,
                props, cryptoProps, assembler, catalog);
    }

    /** 国标报文头参数（mig.head.*）：机构备案号、区划、接口版本由前置机持有并装配 */
    @Bean
    @ConfigurationProperties(prefix = "mig.head")
    public HeadProps headProps() {
        return new HeadProps();
    }

    public static class UpstreamProps {
        private String baseUrl;
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 30000;
        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public int getConnectTimeoutMs() { return connectTimeoutMs; }
        public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }
        public int getReadTimeoutMs() { return readTimeoutMs; }
        public void setReadTimeoutMs(int readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }
    }

    public static class HeadProps {
        /** 定点医疗机构编码（12 位，msgid 前缀） */
        private String medinsCode;
        /** 就医地医保区划（6 位） */
        private String mdtrtareaAdmvs;
        /** 参保地医保区划（6 位） */
        private String insuplcAdmdvs;
        /** 接收方系统代码 */
        private String recerSysCode;
        /** 接口规范版本号，如 V1.2.02 */
        private String infver = "V1.2.02";
        public String getMedinsCode() { return medinsCode; }
        public void setMedinsCode(String medinsCode) { this.medinsCode = medinsCode; }
        public String getMdtrtareaAdmvs() { return mdtrtareaAdmvs; }
        public void setMdtrtareaAdmvs(String mdtrtareaAdmvs) { this.mdtrtareaAdmvs = mdtrtareaAdmvs; }
        public String getInsuplcAdmdvs() { return insuplcAdmdvs; }
        public void setInsuplcAdmdvs(String insuplcAdmdvs) { this.insuplcAdmdvs = insuplcAdmdvs; }
        public String getRecerSysCode() { return recerSysCode; }
        public void setRecerSysCode(String recerSysCode) { this.recerSysCode = recerSysCode; }
        public String getInfver() { return infver; }
        public void setInfver(String infver) { this.infver = infver; }
    }
}
