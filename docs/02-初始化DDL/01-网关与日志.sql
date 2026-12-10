-- =====================================================================
-- csmig 初始化 DDL · 网关与日志
-- 范围：前置机请求/响应流水
-- 库：mip_gateway    表数：1
-- 说明：HIS→医保局每笔调用落一行，对账、排查重复扣费、审计的唯一事实来源。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
--       主键由 MyBatis-Plus 雪花生成，不带 AUTO_INCREMENT。
-- 来源：source/mig_backend/src/main/resources/db/schema.sql
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_gateway_log  前置机网关日志
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_gateway_log (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    msg_type      VARCHAR(64)  NULL COMMENT '报文类型（交易编号；dayBill 为运维口；历史含 insurePersonQuery 等旧别名）',
    trade_no      VARCHAR(64)  NOT NULL COMMENT '业务幂等号（从报文 tradeNo 提取，取不到记 -）',
    success       TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    cost_ms       INT          NULL COMMENT '上游耗时毫秒（含加解密与网络往返）',
    request_body  MEDIUMTEXT   NULL COMMENT 'HIS请求业务明文（密文信封已解封）',
    request_raw   MEDIUMTEXT   NULL COMMENT 'HIS原始请求（仅密文信封留档）',
    response_body MEDIUMTEXT   NULL COMMENT '医保局响应业务明文（密文信封已解封）',
    response_raw  MEDIUMTEXT   NULL COMMENT '医保局原始回执（仅密文信封留档）',
    err_msg       VARCHAR(500) NULL COMMENT '失败原因',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '落库时间',
    PRIMARY KEY (id),
    KEY idx_trade_no (trade_no),
    KEY idx_msg_type_time (msg_type, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='前置机网关日志';
