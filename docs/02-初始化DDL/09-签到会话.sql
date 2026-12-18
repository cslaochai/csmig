-- =====================================================================
-- csmig 初始化 DDL · 签到会话
-- 范围：签到/签退流水
-- 库：mip_gateway    表数：1
-- 说明：9001 签到拿到 sign_no，后续每笔交易报文头都要带它（国标报文头第 17 位）。
--       本表只回答一件事：今天这个机构有没有把会话建起来、什么时候建的、为什么没建起来。
--       会话状态本身在内存里（SignService），本表是它的历史与证据，不是驱动源。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_sign_log  签到签退流水
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_sign_log (
    id         BIGINT       NOT NULL COMMENT '主键ID',
    sign_type  VARCHAR(8)   NOT NULL COMMENT '9001-签到 9002-签退',
    sign_date  DATE         NOT NULL COMMENT '归属业务日（本机日期；跨零点由定时任务重签）',
    sign_no    VARCHAR(64)  NULL COMMENT '局端下发的签到流水号；后续交易报文头 sign_no 取此值',
    sign_time  DATETIME     NULL COMMENT '局端回执的签到时间',
    org_code   VARCHAR(32)  NULL COMMENT '定点机构编码（mig.head.medins-code）',
    success    TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    cost_ms    INT          NULL COMMENT '局端往返耗时（毫秒）',
    log_id     BIGINT       NULL COMMENT '对应报文流水 mip_gateway_log.id',
    err_msg    VARCHAR(500) NULL COMMENT '失败原因（局端 errMsg 或通道异常）',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_date_type (sign_date, sign_type, success),
    KEY idx_sign_no (sign_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='签到签退流水';
