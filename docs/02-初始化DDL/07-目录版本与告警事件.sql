-- =====================================================================
-- csmig 初始化 DDL · 目录版本与告警事件
-- 范围：目录版本、目录变更流水、目录同步任务、告警事件、告警通知
-- 库：mip_gateway    表数：5
-- 说明：mip_dict_cache 只是「今天长什么样」的快照，答不了「3 月 5 日这个编码在不在目录」。
--       本域补版本（v）+ 变更流水（delta），任意日期可回放。
--       告警同理：mip_alert_rule 只是规则，命中后的「谁看了、谁关了」在 mip_alert_event。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
--       before_json/after_json 用 JSON 类型存变更前后快照，便于稽核按字段比对。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_dict_version  目录版本
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dict_version (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    dict_type      VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    version_no     VARCHAR(32)  NOT NULL COMMENT '版本号或下载批次号（局端给什么存什么）',
    source_code    VARCHAR(16)  NULL COMMENT '下载交易码：1301药品 1302中药饮片 1305诊疗 1306耗材',
    effective_date DATE         NULL COMMENT '生效日期（用于按日回放）',
    total_count    INT          NOT NULL DEFAULT 0 COMMENT '本版条目数',
    add_count      INT          NOT NULL DEFAULT 0 COMMENT '新增条数',
    change_count   INT          NOT NULL DEFAULT 0 COMMENT '变更条数',
    stop_count     INT          NOT NULL DEFAULT 0 COMMENT '停用条数',
    status         TINYINT      NOT NULL DEFAULT 0 COMMENT '0-下载中 1-已生效（当前版本）2-已作废',
    applied_at     DATETIME     NULL COMMENT '生效时间',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_version (dict_type, version_no),
    KEY idx_type_eff (dict_type, effective_date),
    KEY idx_type_status (dict_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医保目录版本';

-- ---------------------------------------------------------------------
-- mip_dict_change  目录变更流水
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dict_change (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    version_id     BIGINT       NULL COMMENT '所属版本ID（mip_dict_version.id）',
    dict_type      VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    medi_code      VARCHAR(64)  NOT NULL COMMENT '医保编码',
    medi_name      VARCHAR(200) NULL COMMENT '医保名称（变更后名称）',
    change_type    VARCHAR(16)  NOT NULL COMMENT 'ADD-新增 UPDATE-变更 STOP-停用 RESTORE-恢复',
    before_json    JSON         NULL COMMENT '变更前快照',
    after_json     JSON         NULL COMMENT '变更后快照',
    effective_date DATE         NULL COMMENT '生效日期',
    changed_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '变更落地时间',
    PRIMARY KEY (id),
    KEY idx_type_code (dict_type, medi_code),
    KEY idx_version (version_id),
    KEY idx_time (changed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医保目录变更流水';

-- ---------------------------------------------------------------------
-- mip_dict_sync_task  目录同步任务
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dict_sync_task (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    dict_type    VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    source_code  VARCHAR(16)  NULL COMMENT '下载交易码',
    trigger_type VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL-手工 SCHEDULE-定时 RETRY-重试',
    success      TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    row_count    INT          NOT NULL DEFAULT 0 COMMENT '写入/更新条数',
    cost_ms      INT          NULL COMMENT '耗时毫秒',
    log_id       BIGINT       NULL COMMENT '对应网关流水ID（mip_gateway_log.id）',
    version_id   BIGINT       NULL COMMENT '生成的目录版本ID（mip_dict_version.id）',
    err_msg      VARCHAR(500) NULL COMMENT '失败原因',
    started_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    finished_at  DATETIME     NULL COMMENT '结束时间',
    PRIMARY KEY (id),
    KEY idx_type_time (dict_type, started_at),
    KEY idx_success_time (success, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='目录同步任务';

-- ---------------------------------------------------------------------
-- mip_alert_event  告警事件
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_alert_event (
    id           BIGINT        NOT NULL COMMENT '主键ID',
    rule_id      BIGINT        NOT NULL COMMENT '命中规则ID（mip_alert_rule.id）',
    rule_type    VARCHAR(32)   NOT NULL COMMENT 'FAIL_RATE/FAIL_COUNT/AVG_COST（冗余）',
    metric_value DECIMAL(12,2) NOT NULL COMMENT '命中时指标值（失败率% / 笔数 / 毫秒）',
    threshold    DECIMAL(12,2) NOT NULL COMMENT '命中时阈值（留快照，规则改了也能复盘）',
    level        TINYINT       NOT NULL DEFAULT 2 COMMENT '1-提示 2-警告 3-严重',
    window_start DATETIME      NULL COMMENT '统计窗口开始',
    window_end   DATETIME      NULL COMMENT '统计窗口结束',
    status       TINYINT       NOT NULL DEFAULT 0 COMMENT '0-未确认 1-已确认 2-已关闭',
    handler      VARCHAR(64)   NULL COMMENT '处理人账号',
    handle_time  DATETIME      NULL COMMENT '处理时间',
    remark       VARCHAR(500)  NULL COMMENT '处理说明',
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '触发时间',
    PRIMARY KEY (id),
    KEY idx_rule (rule_id),
    KEY idx_status_time (status, created_at),
    KEY idx_level_time (level, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='告警事件';

-- ---------------------------------------------------------------------
-- mip_alert_notify  告警通知记录
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_alert_notify (
    id         BIGINT       NOT NULL COMMENT '主键ID',
    event_id   BIGINT       NOT NULL COMMENT '告警事件ID（mip_alert_event.id）',
    channel    VARCHAR(16)  NOT NULL COMMENT 'SMS-短信 WECOM-企业微信 MAIL-邮件',
    target     VARCHAR(128) NULL COMMENT '接收人/群/邮箱',
    success    TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    err_msg    VARCHAR(300) NULL COMMENT '失败原因',
    sent_at    DATETIME     NULL COMMENT '发送时间',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_event (event_id),
    KEY idx_time (sent_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='告警通知记录';