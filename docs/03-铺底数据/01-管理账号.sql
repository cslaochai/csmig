-- =====================================================================
-- 铺底数据 · 管理账号
-- 表：mip_sys_user
-- 语句：INSERT 1 / UPDATE 0 / DELETE 0；插入 1 行
-- 说明：默认管理员 admin / 123456，password 为 BCrypt($2a$10) 哈希，可登录。
--       项目没有 DataInitializer 之类的启动初始化，账号只能靠本文件落库。
--       首次登录后必须改密，当前无改密接口，由 DBA 更新 password 列。
-- 注意：本文件可重复执行但不会覆盖已有行——库中已存在 id=1 或 username=admin 时，
--       密码不会被重置；要重置见文件末尾的注释块。
-- =====================================================================
SET NAMES utf8mb4;
START TRANSACTION;

INSERT IGNORE INTO mip_sys_user (id, username, password, real_name, role_code, status, last_login_time, last_login_ip)
VALUES (1, 'admin', '$2a$10$crMYWjYeblZ2jh8HeM/TtONASmbTs75MRiDUPmwfnD8XPf7ol3QH.', '系统管理员', 'ADMIN', 1, NULL, NULL);

COMMIT;

-- ---------------------------------------------------------------------
-- 改密 / 重置（按需手工执行，先算好新哈希）
-- 生成 BCrypt 哈希（与登录校验同库，hutool BCrypt）：
--   java -cp hutool-all-5.8.x.jar 临时类  ->  BCrypt.hashpw("新口令", BCrypt.gensalt())
--   或 Spring：new BCryptPasswordEncoder().encode("新口令")
-- 结果形如 $2a$10$...（60 字符），直接替换：
--
-- UPDATE mip_sys_user SET password = '<新BCrypt哈希>', last_login_time = NULL WHERE username = 'admin';
-- ---------------------------------------------------------------------
