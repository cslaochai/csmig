package com.mig.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 签到会话状态（/admin/sign/status）。
 */
@Data
public class SignStatusVO {
    /** 签到守护总开关 */
    private Boolean enabled;
    /** 未签到是否拒绝业务交易 */
    private Boolean enforce;
    /** 今日定时签到 cron */
    private String cron;
    /** 定点机构编码 */
    private String orgCode;
    /** 当前是否有有效会话（= 今天能不能交易） */
    private Boolean sessionValid;
    /** 当前会话的签到流水号 */
    private String signNo;
    private LocalDate signDate;
    private LocalDateTime signedAt;
    /** 今日签到成功/失败次数 */
    private Long todaySuccess;
    private Long todayFail;
    /** 连续失败次数，达到上限后不再自动补签 */
    private Integer failStreak;
    /** 今日最后一次失败原因 */
    private String lastErrMsg;
    /** 一句话结论 */
    private String message;
}
