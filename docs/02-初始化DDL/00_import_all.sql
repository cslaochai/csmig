-- =====================================================================
-- csmig 初始化 DDL · 全量导入
-- 用法：cd 到 docs/02-初始化DDL 后执行
--   mysql --default-character-set=utf8mb4 -u<user> -p -h<host> < 00_import_all.sql
-- 说明：本文件建库并依次 SOURCE 七个分域文件；也可在客户端里从 01 到 11 逐个执行。
-- 口径：可重复执行（IF NOT EXISTS），不 DROP、不写数据、不加外键。
-- 前置：MySQL 8.0，账号具备 CREATE DATABASE 权限。
-- =====================================================================
SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS mip_gateway
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_0900_ai_ci;
USE mip_gateway;

SOURCE ./01-网关与日志.sql;
SOURCE ./02-系统与鉴权.sql;
SOURCE ./03-目录与告警.sql;
SOURCE ./04-交易与单据.sql;
SOURCE ./09-签到会话.sql;
SOURCE ./10-对账.sql;
SOURCE ./11-事前审核.sql;

-- 校验：应有 12 行（01 一表、02 两表、03 两表、04 三表、09 一表、10 两表、11 一表）
SHOW TABLES;
