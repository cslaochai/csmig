-- ============================================================
-- 11 事前事中审核（3101 / 3102 / 3103）
-- ------------------------------------------------------------
-- 为什么要有这张表：
--   3101（收费前）、3102（结算前）局端会返回「这次有没有触规则、触了哪几条、
--   涉及多少钱」。这个结论今天只存在于 mip_gateway_log 的响应原文里，
--   医保办想回答「上个月哪条规则触发最多、哪个科室超限价最频繁」时，
--   只能把 JSON 原文拉出来人肉数。审核结论必须能被按规则聚合。
--
-- 它和相邻表的关系：
--   mip_gateway_log —— 记「行」，一次调用一行，报文原文；
--   mip_precheck    —— 记「次」，一次审核一条结论，规则可展开；
--   mip_settle_order—— 记「单」，一次结算一张单；
--   三者是「行 → 审 → 单」的递进，互不替代。
--
-- 口径：
--   1) 只落局端给了明确审核结论的（响应里有 result 字段）；
--      通道异常、签名失败这类没有结论的，只留 mip_gateway_log。
--   2) volainfo 原样存 JSON，规则明细不做拆表——规则条数不固定，
--      拆成子表会让一张审核单变成 N 行，聚合反而更麻烦。
--   3) 3103 医生反馈按 biz_no 回写 handle_status，形成「审出来 → 有没有处置」的闭环。
-- ============================================================

CREATE TABLE IF NOT EXISTS `mip_precheck`
(
    `id`             BIGINT       NOT NULL COMMENT '主键',
    `biz_no`         VARCHAR(64)           DEFAULT NULL COMMENT '就诊/业务号（mdtrt_id），3103 反馈按它回写',
    `msg_type`       VARCHAR(8)   NOT NULL COMMENT '3101-事前 3102-事中',
    `stage`          VARCHAR(8)   NOT NULL DEFAULT '事前' COMMENT '事前/事中',
    `patient_id`     VARCHAR(64)           DEFAULT NULL COMMENT '患者ID',
    `patient_name`   VARCHAR(64)           DEFAULT NULL COMMENT '患者姓名',
    `id_card_mask`   VARCHAR(32)           DEFAULT NULL COMMENT '证件号脱敏（前6后4）',
    `dept_code`      VARCHAR(64)           DEFAULT NULL COMMENT '开单科室编码',
    `dept_name`      VARCHAR(64)           DEFAULT NULL COMMENT '开单科室名称',
    `trade_no`       VARCHAR(64)           DEFAULT NULL COMMENT 'HIS 交易流水号',
    `item_cnt`       INT          NOT NULL DEFAULT 0 COMMENT '本次送审明细条数',
    `fee_total`      DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '送审金额合计',
    `vola_cnt`       INT          NOT NULL DEFAULT 0 COMMENT '违规条数',
    `vola_amt`       DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '违规涉及金额',
    `result`         TINYINT      NOT NULL DEFAULT 0 COMMENT '0-通过 1-存在违规',
    `rule_codes`     VARCHAR(255)          DEFAULT NULL COMMENT '命中规则编码，逗号分隔，用于按规则筛单',
    `volainfo`       JSON                  DEFAULT NULL COMMENT '违规明细原样（rule_code/rule_name/med_list_codg/vola_amt/prompt_text）',
    `handle_status`  TINYINT      NOT NULL DEFAULT 0 COMMENT '0-未处置 1-医生已处置（3103 回写）',
    `handle_opinion` VARCHAR(500)          DEFAULT NULL COMMENT '处置意见（3103 回写）',
    `req_log_id`     BIGINT                DEFAULT NULL COMMENT '对应 mip_gateway_log 流水ID',
    `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '审核时间',
    PRIMARY KEY (`id`),
    KEY `idx_biz` (`biz_no`),
    KEY `idx_created` (`created_at`),
    KEY `idx_result` (`result`, `stage`, `created_at`),
    KEY `idx_trade` (`trade_no`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='事前事中审核台账（3101/3102 一次审核一条）';
