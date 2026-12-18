# 医保结算前置系统
HIS（cslk）↔ 医保局平台（csmis模拟 / 生产期真实平台）之间的**转发层**。

## 架构

```
HIS（cslk, 端口8080）
  ↓ HTTP 明文JSON（内网）
csmig前置系统（本项目, 端口8091, context-path /mig）
  ↓ 信封 CSSSL-SEC-V1（SM2签名 + SM4加密 + 证书链）
csmis医保局端mock（端口8090, context-path /mss）  ← 开发期上游
```

## 职责

1. 接收HIS的医保请求（`/gateway/{交易编号}`，编号按《定点医药机构接口规范（基线版）V1.2.02》：1101 人员信息、2001 待遇检查、2201 挂号、2206/2207 门诊、2303/2304 住院、2401/2402 出入院、4101/4102 清单上传与撤回、3201 对总账等）
2. 落请求/响应日志（`mip_gateway_log` 表，对账、排查重复扣费、审计用）
3. 留业务底账（12 张表 / 7 域）：签到会话、结算单与明细、对账差异、目录对照、审核结论——每一类都是"通道上会变化、且事后要被追问"的状态
4. 开发期：明文透传给csmis
5. 生产期：在此层加国密SM2/SM4加签加密、CA证书管理、医保专网出口

## 技术栈

Spring Boot 3.2.5 / Java 21 / MyBatis-Plus / MySQL（库：mip_gateway）
前端：Vue 3 / Vite / Element Plus（管理后台，与 cslk HIS 同风格）

## 管理后台与登录鉴权

- 管理端（前端：`source/front`，开发代理 /mig → 8091；后端：`source/mig_backend`，context-path /mig）
- 登录鉴权与 cslk HIS 同方案：**SM2 国密口令加密传输 → BCrypt 存密 → JWT 会话**（24h）
  - `/mig/auth/publicKey` 取 SM2 公钥；`/mig/auth/login` 登录签发 JWT
  - 管理接口 `/mig/admin/**` 需 `Authorization: Bearer <token>`，未登录返回 401
  - HIS 网关转发 `/mig/gateway/**` 为机器对机器，**不鉴权**；前置机不提供语义化别名路由（原 `/mig/insure/person/query` 已下线，参保核验走 1101）
- 默认账号：`admin / 123456`（由 `docs/03-铺底数据/01-管理账号.sql` 落库，启动不做任何数据初始化；请登录后尽快改密）
- 密钥口径（与 cslk HIS 一致）：
  - SM2 登录密钥对：16 进制私钥直接写死在 `application-pro.yml`（dev 写 dev 文件，均不入库），重启不失效
  - `MIG_JWT_SECRET`（JWT 签名密钥，生产由 .env 注入；不填则 token 签发/校验不可用）
  - 其余 env 清单见 `docker/.env.example`（MIG_DB_* / MIG_UPSTREAM_URL / MIG_SM4_KEY_HIS / MIG_SM4_KEY_MSS / MIG_CRYPTO_ENABLED）

## 快速启动

```bash
# 后端
cd source/mig_backend
mvn spring-boot:run
# 启动后监听 http://localhost:8091/mig

# 前端（管理后台）
cd source/front
npm install
npm run dev          # http://localhost:5174 → 登录页
npm run build        # 构建产物 dist/（可部署到后端 static 或独立站点）
```

## HIS侧配置切换

cslk的 `application.yml` 里把医保上游地址从csmis指到csmig：

```yaml
his:
  insurance:
    channel:
      base-url: http://localhost:8091/mig   # 原来是 http://localhost:8090/mss
```

## 文档

开发文档在 `docs/00-开发文档`（与 cslk 同体例，全部为 Word 文档）：105 用户需求 → 101 需求规格 → 102 业务架构 → 104 概要设计 → 103 详细设计 → 106 使用说明。

## 幂等防重与证书有效期校验

- 幂等：`mip_idempotent` 已接线，按 `(msg_type, trade_no)` 唯一。成功过的交易重发时直接回放原回执、不再穿局端；处理中拒绝重复提交；失败允许重试（HIS 侧重发复用同一条键）。
- 上送重试：**管理端不提供手工重发**，重试在通道内自动执行（`mig.retry.*`，默认最多 3 次尝试、线性退避 300ms）。连接未建立时任何报文都重试；读超时/5xx 只重试查询类（`direction: query`，含目录下载与日对账）；资金类交易（`sensitive: true`）与写类不重放，结果未知交 HIS 结算台账核查后自行发起。
- 证书有效期：`buildEnvelope` 与验签均按证书 `notAfter` 用 `checkValidity()` 硬校验，过期直接拒绝（无开关）。到期前 90 天证书台账标 `EXPIRING`，启动日志打 WARN，告警摘要 `/admin/alerts/summary` 返回 `certAlerts`、告警页顶部提示信息科换证。
- 吊销名单：`mig.crypto.revoked-serials`（逗号分隔十六进制序列号，手动维护，替代 CRL）；本端证书命中拒绝上送，对端证书命中拒绝验签。

## TODO（生产期）

- [x] 幂等键接线（`mip_idempotent`），挡住 HIS 重发穿到局端
- [x] 结算单与明细接线（`mip_settle_order`/`mip_settle_detail`）：2207/2304 回执落单，2208/2305 回写撤销
- [x] 签到会话（`mip_sign_log`）：启动签 / 06:30 定时 / 营业时段巡检补签；未签到拒绝交易；`sign_no` 进报文头
- [x] 对账闭环（`mip_recon_month`/`mip_recon_diff`）：每日 01:30 跑 3201，不平自动拉 3202 定位到单，差异可处理/确认
- [x] 目录对照（`mip_dict_cache` 扩列，不新增表）：结算时按院内码补 `item_type`/自付比例；没对上记待对照（`source=4` + `seen_cnt`，只观察不拒单）；1316 每日 02:10 拉取、3301 上传、人工补录；换码留历史版本
- [x] 事前事中审核（`mip_precheck`）：3101/3102 结论落台账（`result`/`vola_cnt`/`volainfo`），3103 医生处置按 `biz_no` 回写；`/admin/precheck/stats` 用 `JSON_TABLE` 按规则聚合
- [ ] 上报任务（4101/4301/4401/4402）
- [x] 目录下载修复（`his_code`/`his_name` 改可空，目录下载不再插入失败）
- [ ] 告警扫描与通知
- [ ] 请求日志保留策略（按月分区/归档）
- [ ] 生产强制 HTTPS、登录失败锁定
