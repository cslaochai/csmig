-- =====================================================================
-- csmig 初始化 DDL · 目录与告警
-- 范围：医保目录缓存、告警规则
-- 库：mip_gateway    表数：2
-- 说明：mip_dict_cache 存院内目录 ↔ 医保目录匹配关系（开发期手工维护，生产期走目录下载增量同步）；
--       mip_alert_rule 存失败率/失败笔数/平均耗时阈值（只落库，扫描推送为生产期 TODO）。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- 来源：source/mig_backend/src/main/resources/db/schema.sql
-- 注意：his_code/his_name 现为 NOT NULL，与 /admin/dict/download 只写医保侧字段的实现冲突，
--       目录下载会插入失败。详见 01-开发文档/03-数据字典.md「已知问题」第 1 条，改表前先定方案。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_dict_cache  医保目录缓存
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dict_cache (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    dict_type    VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG-药品 DIAG-诊疗项目 MAT-医用耗材 IVD-体外诊断试剂',
    his_code     VARCHAR(64)  NOT NULL COMMENT '院内编码',
    his_name     VARCHAR(200) NOT NULL COMMENT '院内名称',
    medi_code    VARCHAR(64)  NULL COMMENT '医保编码（未匹配为空）',
    medi_name    VARCHAR(200) NULL COMMENT '医保名称（未匹配为空）',
    match_status TINYINT      NOT NULL DEFAULT 0 COMMENT '0-未匹配 1-已匹配',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_code (dict_type, his_code),
    KEY idx_type_status (dict_type, match_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医保目录缓存';

-- ---------------------------------------------------------------------
-- mip_alert_rule  告警规则
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_alert_rule (
    id         BIGINT        NOT NULL COMMENT '主键ID',
    rule_type  VARCHAR(32)   NOT NULL COMMENT '规则类型：FAIL_RATE-失败率 FAIL_COUNT-失败笔数 AVG_COST-平均耗时',
    threshold  DECIMAL(10,2) NOT NULL COMMENT '阈值（失败率为百分数，如10.00表示10%）',
    enabled    TINYINT       NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
    remark     VARCHAR(200)  NULL COMMENT '规则说明',
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='告警规则';
