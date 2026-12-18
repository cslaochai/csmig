# 表清单（按域）· 12 张

> 现行口径：`mip_gateway` 共 **12 张表 / 7 域 / 11 条关系**。
> 字段一律看 `docs/02-初始化DDL` 对应脚本，本文件只回答「这张表为什么存在、不建会怎样」。
> 交互版：`index.html`（点表看说明）。

## 一句话总览

前置机只做五件事：**把报文送出去（通道）、把结果记下来（单据）、把今天能不能交易说清楚（会话）、把两边的账对上（对账）、把局端的审核结论留住（审核）**。12 张表就是这五件事的落点，没有一张是为了"看起来完整"。

## 1. 网关通道（1 张）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_gateway_log` | 这笔交易发了什么、局端回了什么、多久、成没成 | 出事只能翻应用日志；对账没有原始依据 |

被 4 张表引用（`idempotent.log_id`、`settle_order.req_log_id`、`sign_log.log_id`、`precheck.req_log_id`），是整条链路的锚点。

## 2. 系统与鉴权（2 张）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_sys_user` | 谁能登录管理端、什么角色 | 后台裸奔 |
| `mip_audit_log` | 这次改配置/导对账/手动签到是谁做的 | 出问题只能猜，等保不过 |

## 3. 目录与告警（2 张）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_dict_cache` | 这个院内项目对的是哪个医保码、甲还是乙、先自付多少、什么时候换的码 | 结算只能盲报：码错照样扣款，明细分类全是 OTHER，差异定位不到项目 |
| `mip_alert_rule` | 什么情况算异常、阈值多少 | 阈值写死在代码里，换医院就要改代码 |

`mip_dict_cache` 一表两用，靠 `his_code` 是否为空区分：

- **无院内码**：目录下载（1301/1302/1303）落进来的医保侧行，回答"医保有什么"；
- **有院内码**：院内码 ↔ 医保码的对照，回答"我们报的这个码局端算成什么"。

一条对照带四样东西：匹配状态、甲乙类与自付比例、限价、生效时间段。换码不覆盖——老行 `cur_flag=0` + 失效日封存，新行另起 `eff_date`，历史结算单永远回得到当时的口径。

结算时按 `his_code` 查一次对照：对上了就把 `item_type`、`self_pay_ratio` 补进明细；没对上就落一条 `source=4` 的待对照行，`seen_cnt` 记被撞见的次数，**只观察不拒单**。1316 每日 02:10 从局端拉对照，3301 可把本地对照推回去。

## 4. 交易与单据（3 张，本轮补的第 6 域）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_idempotent` | 这笔业务是不是发过了 | 重发就重复扣个账 |
| `mip_settle_order` | 这笔结算成没成、付了多少、撤没撤 | 退费找不到原单，对账没有我方数，申诉无凭证 |
| `mip_settle_detail` | 这张单每项报了多少 | 差异定位不到项目，只能整单重报 |

落单时机：`2207`/`2304` 回执 `infcode=0` 后由 `SettleRecordService` 写单；`2208`/`2305` 把原单改成 `status=2`。只落成功，失败没有单据可谈。

## 5. 签到会话（1 张，本轮补的第 1 域）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_sign_log` | 今天签上没有、几点签的、没签上为什么 | 当天能不能交易没人知道，等第一笔业务被退回才发现 |

签到由网关自己完成（启动签 / 06:30 定时 / 营业时段每 5 分钟巡检），没有人工按钮。会话在内存，历史在本表。

## 6. 对账（2 张）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_recon_month` | 某账期我方与局端笔数、金额对不对得上 | 只能人拿两张表肉眼比，差异说不清算谁的 |
| `mip_recon_diff` | 不平的是哪几张单、差多少、处理没有 | 只知道"不平"，工单发不下去 |

跑法：每日 01:30 对前一日调 `3201`；不平再调 `3202` 拉明细，逐张比对后写成差异工单，四种类型——局端有我方无、我方有局端无、金额不符、状态不符。同一天重复跑幂等。

## 7. 事前审核（1 张，本轮补的第 7 域）

| 表 | 它回答什么 | 不建会怎样 |
|---|---|---|
| `mip_precheck` | 这笔在收费前/结算前被局端审出了什么、触发哪条规则、涉及多少钱、医生处置没有 | 审核结论只在 `gateway_log` 的响应原文里，医保办统计"哪条规则老触发"只能人肉数 JSON |

`3101`（收费前）、`3102`（结算前）回执里的 `result / vola_cnt / volainfo` 由 `PrecheckService` 解析后落一行；`3103` 医生的处置意见按 `biz_no` 回写 `handle_status / handle_opinion`，形成"审出来 → 有没有处置"的闭环。

三个口径决定：

- **只落有结论的**：响应里有 `result` 才落；通道异常、签到未过没有审核结论，留流水就够。
- **规则不拆表**：`volainfo` 原样存 JSON，用 `JSON_TABLE` 聚合。规则条数不固定，拆成子表会让一次审核变成 N 行，反而更难统计。
- **与结算单无关**：审出来的单可能最后没人来结算，本表不依赖 `mip_settle_order`，两边不是一一对应。

## 关系（11 条）

```mermaid
erDiagram
  mip_gateway_log ||--o{ mip_idempotent : "log_id"
  mip_gateway_log ||--o{ mip_settle_order : "req_log_id"
  mip_gateway_log ||--o{ mip_sign_log : "log_id"
  mip_gateway_log ||--o{ mip_precheck : "req_log_id"
  mip_sys_user ||--o{ mip_audit_log : "username"
  mip_settle_order ||--o{ mip_settle_detail : "order_id"
  mip_settle_order ||--|| mip_idempotent : "trade_no"
  mip_dict_cache ||--o{ mip_settle_detail : "his_code"
  mip_recon_month ||--o{ mip_recon_diff : "recon_id"
  mip_settle_order ||--o{ mip_recon_diff : "settle_no"
```

物理上无外键（与现网一致），以上为逻辑关系，见 `relationships.csv`。

## 为什么不是 5 张，也不是 25 张

- 5 张（原状）只有通道，没有单据和会话：业务闭环是断的。
- 25 张里有 17 张是"设计出来但没人写代码"的空表：证书轮换、主数据、目录版本、告警事件、补偿队列——它们的职责要么在 PEM/局端/HIS 里，要么与"通道内自动重试"的新方向冲突。已删除脚本，等对应功能真正开发时再建。
- 12 张是"每一张都有代码在读写"的集合：通道 1 + 鉴权 2 + 目录告警 2 + 交易单据 3 + 签到 1 + 对账 2 + 事前审核 1。

判断标准不是"业务覆盖全不全"，而是**通道上每一个会变化、且事后要回答的状态，有没有落点**。签到状态、结算单、对账差异、对照关系、审核结论，这五类状态一旦只留在内存或报文原文里，第二天就没人能复述。反过来，能由局端或 HIS 回答的问题（患者主数据、收费明细主账、排班），前置机不建表。

## 复核 SQL

```sql
-- 今日会话
SELECT sign_date, sign_type, success, sign_no, cost_ms, err_msg, created_at
FROM mip_sign_log WHERE sign_date = CURDATE() ORDER BY id DESC;

-- 今日结算（应逐笔可对上 2207/2304 的流水）
SELECT settle_no, trade_no, settle_type, total_amount, fund_pay, status, settle_time
FROM mip_settle_order WHERE DATE(settle_time) = CURDATE() ORDER BY id DESC;

-- 单与明细是否一致
SELECT o.settle_no, o.total_amount, SUM(d.amount) AS detail_sum
FROM mip_settle_order o LEFT JOIN mip_settle_detail d ON d.order_id = o.id
WHERE o.settle_no = ? GROUP BY o.id;

-- 最近一次对账：我方 vs 局端
SELECT begn_date, end_date, our_count, our_total, their_count, their_total, diff_count, status, err_msg
FROM mip_recon_month ORDER BY begn_date DESC LIMIT 7;

-- 未处理的差异
SELECT settle_no, diff_type, our_total, their_total, diff_amount, our_status, their_status
FROM mip_recon_diff WHERE handle_status = 0 ORDER BY created_at DESC;

-- 对照率（只看有院内码的当前版本行）
SELECT dict_type, COUNT(*) AS total, SUM(match_status = 1) AS matched,
       ROUND(SUM(match_status = 1) * 100 / COUNT(*), 2) AS rate
FROM mip_dict_cache WHERE his_code IS NOT NULL AND cur_flag = 1 GROUP BY dict_type;

-- 待对照清单：结算撞见最多、却一直没补的码，按 seen_cnt 降序先处理
SELECT his_code, his_name, medi_code, seen_cnt, last_seen_at, remark
FROM mip_dict_cache WHERE source = 4 AND cur_flag = 1 ORDER BY seen_cnt DESC LIMIT 20;

-- 某个院内码的对照历史（换码留痕）
SELECT medi_code, medi_name, pay_class, self_ratio, eff_date, exp_date, cur_flag, source
FROM mip_dict_cache WHERE his_code = ? ORDER BY id;

-- 今日审核概览：审了多少次、多少有问题、多少还没处置
SELECT COUNT(*) AS total, SUM(result = 1) AS vola,
       ROUND(SUM(vola_amt), 2) AS vola_amt,
       SUM(result = 1 AND handle_status = 0) AS pending
FROM mip_precheck WHERE DATE(created_at) = CURDATE();

-- 哪条规则最常触发（JSON_TABLE 展开 volainfo）
SELECT jt.rule_name, COUNT(*) AS hit_cnt, COUNT(DISTINCT p.biz_no) AS case_cnt,
       ROUND(SUM(IFNULL(jt.vola_amt, 0)), 2) AS vola_amt
FROM mip_precheck p
JOIN JSON_TABLE(p.volainfo, '$[*]' COLUMNS (
    rule_name VARCHAR(64) PATH '$.rule_name',
    vola_amt  DECIMAL(12,2) PATH '$.vola_amt'
)) jt
WHERE p.created_at >= ? AND p.result = 1
GROUP BY jt.rule_name ORDER BY hit_cnt DESC;

-- 某次就诊的审核轨迹：事前审了什么、结算前又审了什么、医生怎么处置的
SELECT msg_type, stage, item_cnt, fee_total, vola_cnt, rule_codes,
       handle_status, handle_opinion, created_at
FROM mip_precheck WHERE biz_no = ? ORDER BY created_at;
```

