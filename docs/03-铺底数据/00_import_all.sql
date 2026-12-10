-- =====================================================================
-- csmig 铺底数据全量导入（按顺序执行）
-- 用法：cd 到 docs/03-铺底数据 后执行
--   mysql --default-character-set=utf8mb4 -u<user> -p -h<host> mip_gateway < 00_import_all.sql
-- 前置：已执行 ../02-初始化DDL/00_import_all.sql
-- 说明：全部 INSERT IGNORE，可重复执行；已存在的行不会覆盖。
--       90-可选-看板示例流水.sql 故意不在本清单内（会污染对账），需要时单独执行。
-- =====================================================================
SET NAMES utf8mb4;

SOURCE ./01-管理账号.sql;
SOURCE ./02-医保目录缓存.sql;
SOURCE ./03-告警规则.sql;

SELECT 'mip_sys_user' AS t, COUNT(*) AS rows_cnt FROM mip_sys_user
UNION ALL SELECT 'mip_dict_cache', COUNT(*) FROM mip_dict_cache
UNION ALL SELECT 'mip_alert_rule', COUNT(*) FROM mip_alert_rule;
