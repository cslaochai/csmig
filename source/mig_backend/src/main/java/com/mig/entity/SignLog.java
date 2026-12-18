package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 签到签退流水（mip_sign_log）：9001/9002 每次调用的结果留痕。
 *
 * <p>会话状态由 SignService 持有，本表是它的历史与证据：今天几点签的、sign_no 是多少、
 * 失败是因为局端回错还是通道断了。对账/排障时按 (sign_date, sign_type) 一查即知。
 */
@Data
@TableName("mip_sign_log")
public class SignLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /** 9001-签到 9002-签退 */
    private String signType;
    /** 归属业务日（本机日期） */
    private LocalDate signDate;
    /** 局端下发签到流水号 */
    private String signNo;
    /** 局端回执签到时间 */
    private LocalDateTime signTime;
    /** 定点机构编码 */
    private String orgCode;
    /** 0-失败 1-成功 */
    private Integer success;
    private Integer costMs;
    /** 对应报文流水 mip_gateway_log.id */
    private Long logId;
    private String errMsg;
    private LocalDateTime createdAt;
}
