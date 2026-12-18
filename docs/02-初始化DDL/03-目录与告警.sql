-- =====================================================================
-- csmig 初始化 DDL · 目录与告警
-- 范围：医保目录与院内对照、告警规则
-- 库：mip_gateway    表数：2
--
-- mip_dict_cache 两个用途，靠 his_code 是否为空区分：
--   ① his_code IS NULL  ：只有医保侧（目录下载 1301/1302/1303 落进来的行），是"医保有什么"
--   ② his_code IS NOT NULL：院内码 ↔ 医保码的对照关系，是"我们报了算成什么"
--   一条对照要能回答四件事，所以带上 pay_class/self_ratio/limit_price 和生效时间段：
--     - 这个院内码，局端认不认（match_status）
--     - 报上去算甲类还是乙类、先自付多少（pay_class/self_ratio）
--     - 有没有限价（limit_price）
--     - 什么时候改过（eff_date/exp_date/cur_flag，换码不覆盖历史）
--   source 标明这条是人工填的、3301 上传的、1316 同步的，还是结算时"见过但没对上"的。
--   最后一种（source=4, match_status=0）就是待对照清单，seen_cnt 是被结算撞见的次数，
--   按它排序就是运维该先补哪一条。
--
-- mip_alert_rule 存失败率/失败笔数/平均耗时阈值（只落库，扫描推送为生产期 TODO）。
--
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- 存量库：本文件末尾有补列/改索引的 ALTER 块，按旧版建过表的执行一次。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_dict_cache  医保目录 + 院内对照（一表两用，见头部说明）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dict_cache (
    id           BIGINT        NOT NULL COMMENT '主键ID',
    dict_type    VARCHAR(16)   NOT NULL COMMENT '目录类型：DRUG-药品 DIAG-诊疗项目 MAT-医用耗材 IVD-体外诊断试剂 OTHER-待归类',
    his_code     VARCHAR(64)   NULL COMMENT '院内编码（NULL=仅医保侧目录行；对照行必填）',
    his_name     VARCHAR(200)  NULL COMMENT '院内名称（对照时留快照，院内改名后仍可回溯）',
    medi_code    VARCHAR(64)   NULL COMMENT '医保编码',
    medi_name    VARCHAR(200)  NULL COMMENT '医保名称',
    match_status TINYINT       NOT NULL DEFAULT 0 COMMENT '0-未对照 1-已对照',
    pay_class    VARCHAR(8)    NULL COMMENT '医保类别：甲/乙/丙',
    self_ratio   DECIMAL(6,4)  NULL COMMENT '先自付比例（0.1000 表示 10%）',
    limit_price  DECIMAL(12,4) NULL COMMENT '医保限价，空为不限价',
    spec         VARCHAR(128)  NULL COMMENT '规格快照（7片/盒 与 28片/盒 必须能区分）',
    unit         VARCHAR(32)   NULL COMMENT '计价单位',
    eff_date     DATE          NULL COMMENT '本条对照生效日（换码时新起一行，不覆盖旧行）',
    exp_date     DATE          NULL COMMENT '失效日，空为至今有效',
    cur_flag     TINYINT       NOT NULL DEFAULT 1 COMMENT '1-当前版本 0-历史版本',
    source       TINYINT       NOT NULL DEFAULT 1 COMMENT '1-人工 2-3301上传 3-1316同步 4-结算时撞见（待对照）',
    sync_ver     VARCHAR(32)   NULL COMMENT '目录版本号（增量同步水位）',
    seen_cnt     INT           NOT NULL DEFAULT 0 COMMENT '被结算撞见次数（仅 source=4 有意义，用于排优先级）',
    last_seen_at DATETIME      NULL COMMENT '最近一次被结算撞见时间',
    remark       VARCHAR(500)  NULL COMMENT '备注/未对照原因',
    updated_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_code_eff (dict_type, his_code, eff_date),
    KEY idx_medi (medi_code),
    KEY idx_cur (cur_flag, match_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医保目录与院内对照';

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

-- =====================================================================
-- 存量库补列（按旧版 03 建过 mip_dict_cache 的，执行一次；新库跳过）
-- 变更点：his_code/his_name 放开为可空（目录下载只写医保侧，原 NOT NULL 会插入失败）；
--         补对照所需的分类/比例/限价/规格/生效期/来源/撞见计数；
--         唯一键由 (type,his_code) 改为 (type,his_code,eff_date)，允许同码留历史版本。
-- =====================================================================
ALTER TABLE mip_dict_cache
    MODIFY COLUMN his_code VARCHAR(64)  NULL COMMENT '院内编码（NULL=仅医保侧目录行；对照行必填）',
    MODIFY COLUMN his_name VARCHAR(200) NULL COMMENT '院内名称（对照时留快照，院内改名后仍可回溯）',
    MODIFY COLUMN match_status TINYINT NOT NULL DEFAULT 0 COMMENT '0-未对照 1-已对照',
    ADD COLUMN pay_class    VARCHAR(8)    NULL COMMENT '医保类别：甲/乙/丙' AFTER match_status,
    ADD COLUMN self_ratio   DECIMAL(6,4)  NULL COMMENT '先自付比例（0.1000 表示 10%）' AFTER pay_class,
    ADD COLUMN limit_price  DECIMAL(12,4) NULL COMMENT '医保限价，空为不限价' AFTER self_ratio,
    ADD COLUMN spec         VARCHAR(128)  NULL COMMENT '规格快照（7片/盒 与 28片/盒 必须能区分）' AFTER limit_price,
    ADD COLUMN unit         VARCHAR(32)   NULL COMMENT '计价单位' AFTER spec,
    ADD COLUMN eff_date     DATE          NULL COMMENT '本条对照生效日（换码时新起一行，不覆盖旧行）' AFTER unit,
    ADD COLUMN exp_date     DATE          NULL COMMENT '失效日，空为至今有效' AFTER eff_date,
    ADD COLUMN cur_flag     TINYINT       NOT NULL DEFAULT 1 COMMENT '1-当前版本 0-历史版本' AFTER exp_date,
    ADD COLUMN source       TINYINT       NOT NULL DEFAULT 1 COMMENT '1-人工 2-3301上传 3-1316同步 4-结算时撞见（待对照）' AFTER cur_flag,
    ADD COLUMN sync_ver     VARCHAR(32)   NULL COMMENT '目录版本号（增量同步水位）' AFTER source,
    ADD COLUMN seen_cnt     INT           NOT NULL DEFAULT 0 COMMENT '被结算撞见次数（仅 source=4 有意义，用于排优先级）' AFTER sync_ver,
    ADD COLUMN last_seen_at DATETIME      NULL COMMENT '最近一次被结算撞见时间' AFTER seen_cnt,
    ADD COLUMN remark       VARCHAR(500)  NULL COMMENT '备注/未对照原因' AFTER last_seen_at,
    DROP INDEX uk_type_code,
    DROP INDEX idx_type_status,
    ADD UNIQUE KEY uk_type_code_eff (dict_type, his_code, eff_date),
    ADD KEY idx_medi (medi_code),
    ADD KEY idx_cur (cur_flag, match_status);
