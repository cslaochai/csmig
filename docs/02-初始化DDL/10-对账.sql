-- =====================================================================
-- csmig 初始化 DDL · 对账
-- 范围：对账批次头、差异工单
-- 库：mip_gateway    表数：2
-- 说明：3201 拿「局端总账」，与 mip_settle_order 的「我方数」比；
--       不平再用 3202 拉明细，逐张结算单定位差异，落成差异工单。
--       真实项目就是「一张对账头 + 一张差异表」，不按批次/明细/确认拆四张。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_recon_month  对账批次头
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_month (
    id             BIGINT        NOT NULL COMMENT '主键ID',
    begn_date      DATE          NOT NULL COMMENT '账期起（含）',
    end_date       DATE          NOT NULL COMMENT '账期止（含）',
    our_count      INT           NOT NULL DEFAULT 0 COMMENT '我方结算笔数（status=1）',
    our_total      DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '我方医疗费合计',
    our_fund       DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '我方基金支付合计',
    their_count    INT           NOT NULL DEFAULT 0 COMMENT '局端结算笔数（3201 汇总）',
    their_total    DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '局端医疗费合计',
    their_fund     DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '局端基金支付合计',
    diff_count     INT           NOT NULL DEFAULT 0 COMMENT '差异笔数（明细定位后回填）',
    diff_amount    DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '差异金额绝对值合计',
    status         TINYINT       NOT NULL DEFAULT 0 COMMENT '0-不平 1-平 2-已确认',
    detail_checked TINYINT       NOT NULL DEFAULT 0 COMMENT '0-未拉 3202 明细 1-已拉',
    cost_ms        INT           NULL COMMENT '两次上送合计耗时',
    err_msg        VARCHAR(500)  NULL COMMENT '失败原因',
    confirmed_by   VARCHAR(64)   NULL COMMENT '确认人',
    confirmed_at   DATETIME      NULL COMMENT '确认时间',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_range (begn_date, end_date),
    KEY idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账批次头';

-- ---------------------------------------------------------------------
-- mip_recon_diff  差异工单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_diff (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    recon_id      BIGINT        NOT NULL COMMENT '所属对账批次（mip_recon_month.id）',
    begn_date     DATE          NULL COMMENT '账期起（冗余，便于按日筛）',
    settle_no     VARCHAR(64)   NULL COMMENT '医保结算单号（局端 receiptNo）',
    trade_no      VARCHAR(64)   NULL COMMENT 'HIS 交易流水号',
    diff_type     VARCHAR(16)   NOT NULL COMMENT 'THEIR_ONLY-局端有我方无 OURS_ONLY-我方有局端无 AMOUNT-金额不符 STATUS-状态不符',
    our_total     DECIMAL(14,2) NULL COMMENT '我方金额',
    their_total   DECIMAL(14,2) NULL COMMENT '局端金额',
    diff_amount   DECIMAL(14,2) NULL COMMENT '差额（我方-局端）',
    our_status    VARCHAR(32)   NULL COMMENT '我方状态（1-成功 2-撤销）',
    their_status  VARCHAR(32)   NULL COMMENT '局端状态（3202 只回成功单，故有记录即成功）',
    handle_status TINYINT       NOT NULL DEFAULT 0 COMMENT '0-待处理 1-已处理 2-已忽略',
    handle_note   VARCHAR(500)  NULL COMMENT '处理说明',
    handled_at    DATETIME      NULL COMMENT '处理时间',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_recon_settle_type (recon_id, settle_no, diff_type),
    KEY idx_recon (recon_id),
    KEY idx_handle (handle_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账差异工单';
