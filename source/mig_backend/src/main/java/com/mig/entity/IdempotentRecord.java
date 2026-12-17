package com.mig.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 交易幂等键（mip_idempotent）：同一 (msg_type, trade_no) 只放行一次到局端。
 */
@Data
@TableName("mip_idempotent")
public class IdempotentRecord {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String msgType;
    private String tradeNo;
    /** 0-处理中 1-成功 2-失败 3-已撤销 */
    private Integer state;
    /** 首笔落库的流水ID（mip_gateway_log.id） */
    private Long logId;
    private LocalDateTime firstSeen;
    private LocalDateTime updatedAt;
}