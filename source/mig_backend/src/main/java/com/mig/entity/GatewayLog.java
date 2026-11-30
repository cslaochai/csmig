package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("mip_gateway_log")
public class GatewayLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String msgType;
    private String tradeNo;
    private Integer success;
    private Integer costMs;
    private String requestBody;
    /** HIS 原始请求：仅当上送是密文信封时留档，明文上送为空 */
    private String requestRaw;
    private String responseBody;
    /** 医保局原始回执：仅当回执是密文信封时留档，明文回执为空 */
    private String responseRaw;
    private String errMsg;
    private LocalDateTime createdAt;
}
