-- =====================================================================
-- csmig 初始化 DDL · 交易与单据
-- 范围：幂等键、结算单头、结算费用明细
-- 库：mip_gateway    表数：3
-- 说明：mip_gateway_log 记的是「行」（一次调用一行），本域补的是「单」（一次结算一张单）。
--       有单才查得了整笔结算，才谈得上重复扣费核查与退费追溯。
--       幂等键把 (msg_type, trade_no) 收成唯一，HIS 侧重发不会再穿到局端。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
--       主键由 MyBatis-Plus 雪花生成，不带 AUTO_INCREMENT；金额 DECIMAL(12,2)，单价 DECIMAL(12,4)。
-- 注意：结算单与明细是「前置机观测到的结果」，不是账务主账；主账仍在 HIS 收费域。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_idempotent  交易幂等键
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_idempotent (
    id         BIGINT      NOT NULL COMMENT '主键ID',
    msg_type   VARCHAR(64) NOT NULL COMMENT '报文类型（交易编号）',
    trade_no   VARCHAR(64) NOT NULL COMMENT '业务幂等号（HIS 传入）',
    state      TINYINT     NOT NULL DEFAULT 0 COMMENT '0-处理中 1-成功 2-失败 3-已撤销',
    log_id     BIGINT      NULL COMMENT '首笔落库的流水ID（mip_gateway_log.id）',
    first_seen DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次受理时间',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_trade (msg_type, trade_no),
    KEY idx_state_time (state, first_seen)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='交易幂等键';

-- ---------------------------------------------------------------------
-- mip_settle_order  结算单（单头）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_settle_order (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    settle_no     VARCHAR(64)   NOT NULL COMMENT '医保结算单号（局端回执 receiptNo，对账与申诉的唯一凭证）',
    settlement_no VARCHAR(64)   NULL COMMENT '医保结算清单号（4101 口径，未上传清单时为空）',
    trade_no      VARCHAR(64)   NULL COMMENT 'HIS 交易流水号（2207/2304 上送值，2208/2305 按它找原单）',
    his_settle_no VARCHAR(64)   NULL COMMENT 'HIS 结算流水号（院内侧，用于回挂 HIS 账）',
    org_code      VARCHAR(64)   NULL COMMENT '定点机构/院区编码（mig.head.medins-code）',
    visit_no      VARCHAR(64)   NULL COMMENT '就诊号（门诊挂号号/住院登记号）',
    patient_id    VARCHAR(64)   NULL COMMENT '患者主索引（HIS 患者ID）',
    patient_name  VARCHAR(64)   NULL COMMENT '患者姓名',
    id_card_mask  VARCHAR(32)   NULL COMMENT '身份证号掩码（仅留前6后4，不存明文）',
    settle_type   VARCHAR(16)   NOT NULL DEFAULT 'OUTP' COMMENT 'OUTP-门诊 INP-住院',
    med_type      VARCHAR(16)   NULL COMMENT '医疗类别码，原样存局端码值',
    total_amount  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '医疗总费用',
    fund_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '统筹基金支付',
    acct_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人账户支付',
    cash_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人现金支付',
    self_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '自费+自付合计',
    status        TINYINT       NOT NULL DEFAULT 0 COMMENT '0-已受理 1-结算成功 2-已撤销 3-已退费',
    req_log_id    BIGINT        NULL COMMENT '发起结算的交易流水ID（mip_gateway_log.id）',
    settle_time   DATETIME      NULL COMMENT '结算完成时间（取局端回执）',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_settle_no (settle_no),
    KEY idx_trade (trade_no),
    KEY idx_visit (visit_no),
    KEY idx_status_time (status, settle_time),
    KEY idx_req_log (req_log_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医保结算单';

-- ---------------------------------------------------------------------
-- mip_settle_detail  结算费用明细
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_settle_detail (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    order_id      BIGINT        NOT NULL COMMENT '所属结算单ID（mip_settle_order.id）',
    settle_no     VARCHAR(64)   NOT NULL COMMENT '结算单号（冗余，便于按单直查，免回表）',
    item_seq      INT           NOT NULL DEFAULT 0 COMMENT '明细序号（局端回执顺序）',
    item_type     VARCHAR(16)   NOT NULL COMMENT 'DRUG-药品 DIAG-诊疗 MAT-耗材 IVD-试剂 OTHER-其他',
    his_code      VARCHAR(64)   NULL COMMENT '院内项目编码',
    his_name      VARCHAR(200)  NULL COMMENT '院内项目名称',
    medi_code     VARCHAR(64)   NULL COMMENT '医保项目编码',
    medi_name     VARCHAR(200)  NULL COMMENT '医保项目名称',
    spec          VARCHAR(128)  NULL COMMENT '规格',
    unit          VARCHAR(32)   NULL COMMENT '单位',
    qty           DECIMAL(12,3) NOT NULL DEFAULT 0.000 COMMENT '数量',
    price         DECIMAL(12,4) NOT NULL DEFAULT 0.0000 COMMENT '单价',
    amount        DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '金额（数量×单价）',
    self_pay_ratio DECIMAL(6,4) NULL COMMENT '自付比例（0.1000 表示 10%）',
    fund_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本明细基金支付',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_order (order_id),
    KEY idx_settle (settle_no),
    KEY idx_item (item_type, medi_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算费用明细';

-- ---------------------------------------------------------------------
-- 存量库补列（仅当按旧版脚本建过 mip_settle_order 时执行一次）
-- 现网该表 0 行，也可直接 DROP TABLE mip_settle_order 后重跑本脚本。
-- ---------------------------------------------------------------------
-- ALTER TABLE mip_settle_order
--     ADD COLUMN settlement_no VARCHAR(64) NULL COMMENT '医保结算清单号' AFTER settle_no,
--     ADD COLUMN trade_no      VARCHAR(64) NULL COMMENT 'HIS 交易流水号' AFTER settlement_no,
--     ADD KEY idx_trade (trade_no);