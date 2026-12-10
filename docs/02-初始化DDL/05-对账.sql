-- =====================================================================
-- csmig 初始化 DDL · 对账
-- 范围：对账批次、局端对账明细、对账差异、对账确认
-- 库：mip_gateway    表数：4
-- 说明：现在 dayBill 只是转发 + 导 CSV，「账平不平」没有落点。本域把对账做成闭环：
--       批次（mip_recon_batch）→ 局端明细（mip_recon_detail）→ 差异（mip_recon_diff）
--       → 确认签字（mip_recon_confirm）。
--       差异是唯一需要人处理的表，状态机 + 处理人 + 结论三件齐全才算闭环。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
--       对账粒度到「日 × 结算单」；不做逐笔交易对账，交易级的证据看 mip_gateway_log。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_recon_batch  对账批次
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_batch (
    id           BIGINT        NOT NULL COMMENT '主键ID',
    bill_date    DATE          NOT NULL COMMENT '业务日期（对账日）',
    source       VARCHAR(16)   NOT NULL DEFAULT 'MEDI' COMMENT 'MEDI-局端对账文件 OURS-我方汇总',
    file_name    VARCHAR(255)  NULL COMMENT '局端对账文件名（源为 OURS 时为空）',
    file_md5     VARCHAR(64)   NULL COMMENT '文件 MD5，防同一份文件重复导入',
    medi_count   INT           NOT NULL DEFAULT 0 COMMENT '局端笔数',
    medi_amount  DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '局端金额合计',
    our_count    INT           NOT NULL DEFAULT 0 COMMENT '我方笔数',
    our_amount   DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '我方金额合计',
    diff_count   INT           NOT NULL DEFAULT 0 COMMENT '差异笔数',
    status       TINYINT       NOT NULL DEFAULT 0 COMMENT '0-待对账 1-已对平 2-有差异 3-已确认',
    fetched_at   DATETIME      NULL COMMENT '文件获取时间',
    finished_at  DATETIME      NULL COMMENT '对账完成时间',
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_date_source (bill_date, source),
    KEY idx_status_date (status, bill_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账批次';

-- ---------------------------------------------------------------------
-- mip_recon_detail  局端对账明细
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_detail (
    id          BIGINT        NOT NULL COMMENT '主键ID',
    batch_id    BIGINT        NOT NULL COMMENT '所属对账批次ID（mip_recon_batch.id）',
    bill_date   DATE          NOT NULL COMMENT '业务日期（冗余，便于直接按日查）',
    row_no      INT           NOT NULL DEFAULT 0 COMMENT '文件行号（对不上时可回原文定位）',
    settle_no   VARCHAR(64)   NOT NULL COMMENT '医保结算单号',
    trade_no    VARCHAR(64)   NULL COMMENT '交易号（局端文件给到时有值）',
    total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '医疗总费用',
    fund_pay    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '统筹基金支付',
    acct_pay    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人账户支付',
    cash_pay    DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人现金支付',
    settle_time DATETIME      NULL COMMENT '局端结算时间',
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_batch (batch_id),
    KEY idx_settle (settle_no),
    KEY idx_date (bill_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='局端对账明细';

-- ---------------------------------------------------------------------
-- mip_recon_diff  对账差异
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_diff (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    batch_id      BIGINT        NOT NULL COMMENT '所属对账批次ID（mip_recon_batch.id）',
    bill_date     DATE          NOT NULL COMMENT '业务日期',
    settle_no     VARCHAR(64)   NULL COMMENT '结算单号（无法定位单号时为空，按批汇总看）',
    diff_type     VARCHAR(32)   NOT NULL COMMENT 'OUR_ONLY-我方有局端无 THEIR_ONLY-局端有我方无 AMOUNT-金额不符 STATUS-状态不符',
    our_amount    DECIMAL(12,2) NULL COMMENT '我方金额',
    their_amount  DECIMAL(12,2) NULL COMMENT '局端金额',
    diff_amount   DECIMAL(12,2) NULL COMMENT '差额（我方-局端）',
    our_log_id    BIGINT        NULL COMMENT '我方结算交易流水ID（mip_gateway_log.id）',
    handle_status TINYINT       NOT NULL DEFAULT 0 COMMENT '0-待处理 1-处理中 2-已处理 3-挂账',
    handle_type   VARCHAR(32)   NULL COMMENT 'OUR_FIX-我方补记 THEIR_FIX-局端补记 RESEND-重发 REVERSAL-冲正 IGNORE-无需处理',
    handler       VARCHAR(64)   NULL COMMENT '处理人账号',
    handle_time   DATETIME      NULL COMMENT '处理时间',
    conclusion    VARCHAR(500)  NULL COMMENT '处理结论',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_batch (batch_id),
    KEY idx_status_time (handle_status, bill_date),
    KEY idx_settle (settle_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账差异';

-- ---------------------------------------------------------------------
-- mip_recon_confirm  对账确认
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_recon_confirm (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    bill_date     DATE          NOT NULL COMMENT '业务日期',
    batch_id      BIGINT        NULL COMMENT '对账批次ID（mip_recon_batch.id）',
    confirm_result TINYINT      NOT NULL DEFAULT 1 COMMENT '1-对平 2-有差异已说明',
    diff_count    INT           NOT NULL DEFAULT 0 COMMENT '确认时差异笔数',
    diff_amount   DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '确认时差异金额合计',
    confirmer     VARCHAR(64)   NOT NULL COMMENT '确认人账号',
    confirm_time  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '确认时间',
    remark        VARCHAR(500)  NULL COMMENT '确认说明（差异原因归因）',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_date (bill_date),
    KEY idx_confirmer_time (confirmer, confirm_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='对账确认';