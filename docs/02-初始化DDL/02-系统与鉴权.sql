-- =====================================================================
-- csmig 初始化 DDL · 系统与鉴权
-- 范围：管理用户、操作审计
-- 库：mip_gateway    表数：2
-- 说明：mip_sys_user 对齐 cslk sys_user 核心字段（单角色、无岗位）；
--       mip_audit_log 记录登录/重发/目录变更/对账导出等管理操作，满足等保留痕。
-- 口径：MySQL 8.0 / InnoDB / utf8mb4；CREATE TABLE IF NOT EXISTS，无 DROP、无数据、无外键。
-- 来源：source/mig_backend/src/main/resources/db/schema.sql
-- =====================================================================
SET NAMES utf8mb4;
USE mip_gateway;

-- ---------------------------------------------------------------------
-- mip_sys_user  前置机管理用户
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_sys_user (
    id              BIGINT       NOT NULL COMMENT '主键ID',
    username        VARCHAR(64)  NOT NULL COMMENT '登录账号',
    password        VARCHAR(128) NOT NULL COMMENT 'BCrypt密码哈希',
    real_name       VARCHAR(64)  NOT NULL COMMENT '姓名',
    role_code       VARCHAR(32)  NOT NULL DEFAULT 'ADMIN' COMMENT '角色编码（当前只有 ADMIN）',
    status          TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-禁用',
    last_login_time DATETIME     NULL COMMENT '最近登录时间',
    last_login_ip   VARCHAR(64)  NULL COMMENT '最近登录IP',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='前置机管理用户';

-- ---------------------------------------------------------------------
-- mip_audit_log  操作审计日志
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS mip_audit_log (
    id         BIGINT       NOT NULL COMMENT '主键ID',
    username   VARCHAR(64)  NOT NULL COMMENT '操作人（取不到登录态记 anonymous）',
    action     VARCHAR(32)  NOT NULL COMMENT '操作：LOGIN/LOGOUT/RESEND/RESEND_BLOCKED/DICT_CREATE/DICT_UPDATE/DICT_DELETE/DICT_DOWNLOAD/ALERT_RULE/RECON_EXPORT',
    target     VARCHAR(64)  NULL COMMENT '操作对象（多态：交易号/dictType+hisCode/规则类型/对账日期）',
    detail     VARCHAR(500) NULL COMMENT '操作详情',
    ip         VARCHAR(64)  NULL COMMENT '操作来源IP',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (id),
    KEY idx_action_time (action, created_at),
    KEY idx_username_time (username, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='操作审计日志';
