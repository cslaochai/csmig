-- =====================================================================
-- csmig 初始化 DDL · 证书与主数据
-- 范围：证书台账、密钥轮换、机构、科室、医师备案、报文模板
-- 库：mip_gateway    表数：6
-- 说明：证书现在只能读文件、读不到历史；换过几次证、谁换的、旧序列号是什么，答不出来。
--       mip_cert 存台账（不存私钥、不存私钥口令），mip_key_rotate_log 存每次轮换的痕迹。
--       主数据只存「医保侧需要的编码 + 院内侧编码的对应」，不接管 HIS 的科室/人员主数据。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- 注意：id_card_hash 存 SM3 摘要，不存身份证明文；执业证书只存编号，不存影印件。
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_cert  证书台账
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_cert (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    cert_type     VARCHAR(24)  NOT NULL COMMENT 'SIGN-院方签名 CERT-院方加密 MEDI_PUB-局端公钥 SUB_CA-子CA ROOT_CA-根CA',
    subject       VARCHAR(255) NULL COMMENT '证书主体 DN',
    issuer        VARCHAR(255) NULL COMMENT '签发者 DN',
    serial_no     VARCHAR(64)  NOT NULL COMMENT '证书序列号（唯一标识一张证）',
    key_alg       VARCHAR(16)  NULL COMMENT '密钥算法（SM2）',
    sign_alg      VARCHAR(16)  NULL COMMENT '签名算法（SM3withSM2）',
    fingerprint   VARCHAR(128) NULL COMMENT 'SM3 指纹',
    not_before    DATETIME     NULL COMMENT '生效时间',
    not_after     DATETIME     NULL COMMENT '失效时间',
    file_path     VARCHAR(255) NULL COMMENT '证书文件路径（仅公钥/证书，私钥不入库不出机）',
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0-有效 1-即将到期 2-已过期 3-已吊销',
    last_check_at DATETIME     NULL COMMENT '最近一次校验时间',
    remark        VARCHAR(200) NULL COMMENT '备注',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_serial (serial_no),
    KEY idx_type_status (cert_type, status),
    KEY idx_not_after (not_after)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='证书台账';

-- ---------------------------------------------------------------------
-- mip_key_rotate_log  密钥/证书轮换记录
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_key_rotate_log (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    cert_id       BIGINT       NULL COMMENT '新证书ID（mip_cert.id；导入公钥时可能为空）',
    cert_type     VARCHAR(24)  NOT NULL COMMENT '证书用途，同 mip_cert.cert_type',
    action        VARCHAR(16)  NOT NULL COMMENT 'ROTATE-换证 RENEW-续期 REVOKE-吊销 IMPORT-导入',
    old_serial    VARCHAR(64)  NULL COMMENT '旧证书序列号',
    new_serial    VARCHAR(64)  NULL COMMENT '新证书序列号',
    operator      VARCHAR(64)  NULL COMMENT '操作人账号',
    operate_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    reason        VARCHAR(200) NULL COMMENT '轮换原因（到期/泄露/局端换发）',
    audit_log_id  BIGINT       NULL COMMENT '对应审计记录ID（mip_audit_log.id）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_type_time (cert_type, operate_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='密钥轮换记录';

-- ---------------------------------------------------------------------
-- mip_org  定点机构/院区
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_org (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    org_code      VARCHAR(64)  NOT NULL COMMENT '院内机构/院区编码',
    org_name      VARCHAR(128) NOT NULL COMMENT '机构名称',
    medi_org_code VARCHAR(64)  NULL COMMENT '医保定点机构编码（局端备案号）',
    parent_code   VARCHAR(64)  NULL COMMENT '上级机构编码（多院区挂总院）',
    org_level     VARCHAR(16)  NULL COMMENT 'HQ-总院 BRANCH-分院 CLINIC-门诊部',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
    remark        VARCHAR(200) NULL COMMENT '备注',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_org_code (org_code),
    KEY idx_medi_code (medi_org_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定点机构';

-- ---------------------------------------------------------------------
-- mip_dept  科室备案
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_dept (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    org_code       VARCHAR(64)  NOT NULL COMMENT '所属机构/院区编码（mip_org.org_code）',
    dept_code      VARCHAR(64)  NOT NULL COMMENT '院内科室编码',
    dept_name      VARCHAR(128) NOT NULL COMMENT '科室名称',
    medi_dept_code VARCHAR(64)  NULL COMMENT '医保科室编码',
    dept_type      VARCHAR(16)  NULL COMMENT 'OUTP-门诊 INP-住院 OTHER-其他',
    status         TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_org_dept (org_code, dept_code),
    KEY idx_medi_code (medi_dept_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='科室备案';

-- ---------------------------------------------------------------------
-- mip_doctor  医师/护士备案
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_doctor (
    id               BIGINT       NOT NULL COMMENT '主键ID',
    doctor_code      VARCHAR(64)  NOT NULL COMMENT '院内人员编码',
    doctor_name      VARCHAR(64)  NOT NULL COMMENT '姓名',
    id_card_hash     VARCHAR(128) NULL COMMENT '身份证号 SM3 摘要（不存明文）',
    title_code       VARCHAR(16)  NULL COMMENT '职称码',
    practice_no      VARCHAR(64)  NULL COMMENT '执业证书编号',
    medi_doctor_code VARCHAR(64)  NULL COMMENT '医保医师/护士备案编码',
    dept_code        VARCHAR(64)  NULL COMMENT '所属科室编码（mip_dept.dept_code）',
    org_code         VARCHAR(64)  NULL COMMENT '所属机构编码（mip_org.org_code）',
    status           TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_doctor_code (doctor_code),
    KEY idx_medi_code (medi_doctor_code),
    KEY idx_org_dept (org_code, dept_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医师护士备案';

-- ---------------------------------------------------------------------
-- mip_msg_template  报文模板版本
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_msg_template (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    msg_type       VARCHAR(64)  NOT NULL COMMENT '报文类型（交易编号）',
    version        VARCHAR(32)  NOT NULL COMMENT '接口规范版本，如 V1.2.02',
    schema_json    JSON         NULL COMMENT '报文字段结构/必填约束快照',
    effective_date DATE         NULL COMMENT '生效日期',
    status         TINYINT      NOT NULL DEFAULT 0 COMMENT '0-草稿 1-生效 2-停用',
    remark         VARCHAR(200) NULL COMMENT '备注',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_version (msg_type, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='报文模板版本';