-- =====================================================================
-- csmig 初始化 DDL · 补偿
-- 范围：重发任务、冲正/撤销
-- 库：mip_gateway    表数：2
-- 说明：现在的重发只是「又落一行日志」，没人知道还有多少笔挂着。本域把补偿做成显式队列：
--       mip_resend_task 负责「这笔失败单处理到哪一步」，mip_reversal 负责「这笔成功单怎么退回去」。
--       资金类交易（2207/2304/2208/2305/2601/4102）仍禁止在前置机重发，
--       拦截时置 blocked=1 并记审计 RESEND_BLOCKED，任务本身保留可追溯。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- 注意：重发不修改原流水，原行永远是事实；新流水通过 last_log_id 关联。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_resend_task  重发/补偿任务
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_resend_task (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    src_log_id    BIGINT       NOT NULL COMMENT '原失败流水ID（mip_gateway_log.id）',
    msg_type      VARCHAR(64)  NOT NULL COMMENT '报文类型（冗余，列表不必回表）',
    trade_no      VARCHAR(64)  NOT NULL COMMENT '业务幂等号（冗余）',
    reason        VARCHAR(200) NULL COMMENT '失败原因快照（建任务时从原流水抄一份）',
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0-待核查 1-已核查待重发 2-已重发 3-已放弃',
    blocked       TINYINT      NOT NULL DEFAULT 0 COMMENT '1-资金类交易被拦截，不允许在前置机重发',
    attempt_count INT          NOT NULL DEFAULT 0 COMMENT '已重发次数',
    last_log_id   BIGINT       NULL COMMENT '最近一次重发产生的流水ID（mip_gateway_log.id）',
    operator      VARCHAR(64)  NULL COMMENT '发起人账号',
    checker       VARCHAR(64)  NULL COMMENT '核查人账号（资金类必须人工核查后放行）',
    remark        VARCHAR(500) NULL COMMENT '处理说明',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    checked_at    DATETIME     NULL COMMENT '核查时间',
    finished_at   DATETIME     NULL COMMENT '结束时间（已重发/已放弃）',
    PRIMARY KEY (id),
    KEY idx_status_time (status, created_at),
    KEY idx_src_log (src_log_id),
    KEY idx_trade (trade_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='重发补偿任务';

-- ---------------------------------------------------------------------
-- mip_reversal  冲正/撤销
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_reversal (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    reversal_no   VARCHAR(64)   NOT NULL COMMENT '撤销/冲正流水号（局端回执）',
    orig_settle_no VARCHAR(64)  NOT NULL COMMENT '原结算单号（mip_settle_order.settle_no）',
    orig_trade_no VARCHAR(64)   NULL COMMENT '原结算交易号',
    org_code      VARCHAR(64)   NULL COMMENT '定点机构/院区编码',
    settle_type   VARCHAR(16)   NULL COMMENT 'OUTP-门诊 INP-住院',
    amount        DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '冲正金额（应等于原结算基金支付+账户支付）',
    reason        VARCHAR(200)  NULL COMMENT '撤单原因：患者退费/结算错误/重复结算/其他',
    status        TINYINT       NOT NULL DEFAULT 0 COMMENT '0-已受理 1-成功 2-失败',
    req_log_id    BIGINT        NULL COMMENT '撤销交易流水ID（mip_gateway_log.id）',
    reversal_time DATETIME      NULL COMMENT '撤销完成时间',
    err_msg       VARCHAR(500)  NULL COMMENT '失败原因',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_reversal_no (reversal_no),
    KEY idx_orig_settle (orig_settle_no),
    KEY idx_status_time (status, reversal_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='冲正撤销记录';