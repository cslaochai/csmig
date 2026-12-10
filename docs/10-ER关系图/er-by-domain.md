# csmig 全库 E-R 关系（按域）

库：`mip_gateway`  ·  25 张表  ·  8 个域  ·  17 条推断关系（其中 1 条有数据验证）。

> 库里没有外键、没有触发器，所有连线都是静态推断，不是数据库约束。多态列（`audit.target`）不画线，见文末。
> 新增的 20 张表对应「闭环缺的那几条链路」：单据、对账、补偿、目录版本、告警事件、证书与主数据。表建了不等于闭环成立——状态流转要写进代码才算。
> **每张表为什么存在、回答什么问题、不建会怎样，见 `01-项目文档/02-设计文档/03-表说明.md`；本文件只讲库内连线，不讲业务意义。**

## 分域索引

| 域 | 表 | 本域关系 | 上游参照表 |
| --- | --- | ---: | ---: |
| 01 交易网关 | `mip_gateway_log` | 0 | 0 |
| 02 管理后台与审计 | `mip_sys_user`、`mip_audit_log` | 1 | 0 |
| 03 基础配置 | `mip_dict_cache`、`mip_alert_rule` | 0 | 0 |
| 04 交易与单据 | `mip_idempotent`、`mip_settle_order`、`mip_settle_detail` | 1 | 1 |
| 05 对账 | `mip_recon_batch`、`mip_recon_detail`、`mip_recon_diff`、`mip_recon_confirm` | 3 | 1 |
| 06 补偿 | `mip_resend_task`、`mip_reversal` | 0 | 2 |
| 07 目录版本与告警事件 | `mip_dict_version`、`mip_dict_change`、`mip_dict_sync_task`、`mip_alert_event`、`mip_alert_notify` | 3 | 2 |
| 08 证书与主数据 | `mip_cert`、`mip_key_rotate_log`、`mip_org`、`mip_dept`、`mip_doctor`、`mip_msg_template` | 2 | 0 |

## 01 交易网关

事实中心。每笔 HIS→局端调用落一行，失败也落。本域 1 表，0 条库内关系。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_gateway_log` | 前置机网关日志 | 事实中心，一请求一行；trade_no 不唯一，重发/撤销会产生同号多行 |

```mermaid
erDiagram
  mip_gateway_log["前置机网关日志 · mip_gateway_log"] {
    BIGINT id "主键ID（雪花）"
    VARCHAR msg_type "报文类型/交易编号"
    VARCHAR trade_no "业务幂等号，取不到记 -"
    TINYINT success "0-失败 1-成功"
    INT cost_ms "上游耗时ms"
    MEDIUMTEXT request_body "请求业务明文"
    MEDIUMTEXT request_raw "请求密文信封"
    MEDIUMTEXT response_body "回执业务明文"
    MEDIUMTEXT response_raw "回执密文信封"
    VARCHAR err_msg "失败原因"
    DATETIME created_at "落库时间"
  }
```

风险：容量与查询是唯一隐患：一请求一行还带明密文双份，缺分区与归档。

## 02 管理后台与审计

登录账号与操作留痕，单角色。本域 2 表，1 条库内关系。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_sys_user` | 前置机管理用户 | 单角色；不建角色表是刻意简化，见需求 NR-04 |
| `mip_audit_log` | 操作审计日志 | 只增不改；target 是四类对象的公共列 |

```mermaid
erDiagram
  mip_sys_user["前置机管理用户 · mip_sys_user"] {
    BIGINT id "主键ID"
    VARCHAR username "登录账号（唯一）"
    VARCHAR password "BCrypt哈希"
    VARCHAR real_name "姓名"
    VARCHAR role_code "角色编码，当前只有ADMIN"
    TINYINT status "1-启用 0-禁用"
    DATETIME last_login_time "最近登录时间"
    VARCHAR last_login_ip "最近登录IP"
    DATETIME created_at "创建时间"
  }
  mip_audit_log["操作审计日志 · mip_audit_log"] {
    BIGINT id "主键ID"
    VARCHAR username "操作人账号"
    VARCHAR action "LOGIN/RESEND/DICT_* 等"
    VARCHAR target "多态操作对象"
    VARCHAR detail "操作详情"
    VARCHAR ip "来源IP"
    DATETIME created_at "操作时间"
  }
  mip_sys_user ||--o{ mip_audit_log : "username → username · 同名字段关联，库中无外键；取不到登录态时记 anonymous"
```

风险：审计用账号名回挂，改名后历史行成孤儿；要强约束得加 user_id 并保留快照。

## 03 基础配置

目录当前快照与告警阈值。本域 2 表，0 条库内关系。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_dict_cache` | 医保目录缓存 | 只是当天快照，历史版本在 mip_dict_version/mip_dict_change |
| `mip_alert_rule` | 告警规则 | 只有规则；命中后的处理在 mip_alert_event |

```mermaid
erDiagram
  mip_dict_cache["医保目录缓存 · mip_dict_cache"] {
    BIGINT id "主键ID"
    VARCHAR dict_type "DRUG/DIAG/MAT/IVD"
    VARCHAR his_code "院内编码"
    VARCHAR his_name "院内名称"
    VARCHAR medi_code "医保编码"
    VARCHAR medi_name "医保名称"
    TINYINT match_status "0-未匹配 1-已匹配"
    DATETIME updated_at "更新时间"
  }
  mip_alert_rule["告警规则 · mip_alert_rule"] {
    BIGINT id "主键ID"
    VARCHAR rule_type "FAIL_RATE/FAIL_COUNT/AVG_COST"
    DECIMAL threshold "阈值"
    TINYINT enabled "1-启用 0-停用"
    VARCHAR remark "规则说明"
    DATETIME created_at "创建时间"
  }
```

风险：两张都只是「现在」，历史分别在 07 域的版本/变更/事件表里。

## 04 交易与单据

把流水归并成「单」，并给每笔交易上幂等锁。本域 3 表，1 条库内关系，2 条指向上游。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_idempotent` | 交易幂等键 | 唯一键是 (msg_type, trade_no)，重发复用原键，不新占一行 |
| `mip_settle_order` | 医保结算单 | 从流水里归并出来的单；账务主账仍在 HIS，这里只是观测副本 |
| `mip_settle_detail` | 结算费用明细 | 项目级构成；退费与稽核按此核对，不按单头估 |

```mermaid
erDiagram
  mip_idempotent["交易幂等键 · mip_idempotent"] {
    BIGINT id "主键ID"
    VARCHAR msg_type "报文类型（交易编号）"
    VARCHAR trade_no "业务幂等号（HIS 传入）"
    TINYINT state "0-处理中 1-成功 2-失败 3-已撤销"
    BIGINT log_id "首笔落库的流水ID"
    DATETIME first_seen "首次受理时间"
    DATETIME updated_at "更新时间"
  }
  mip_settle_order["医保结算单 · mip_settle_order"] {
    BIGINT id "主键ID"
    VARCHAR settle_no "医保结算单号（唯一）"
    VARCHAR his_settle_no "HIS 结算流水号"
    VARCHAR org_code "机构/院区编码"
    VARCHAR visit_no "就诊号"
    VARCHAR patient_id "患者主索引"
    VARCHAR patient_name "患者姓名"
    VARCHAR id_card_mask "身份证掩码"
    VARCHAR settle_type "OUTP-门诊 INP-住院"
    VARCHAR med_type "医疗类别码"
    DECIMAL total_amount "医疗总费用"
    DECIMAL fund_pay "统筹基金支付"
    DECIMAL acct_pay "个人账户支付"
    DECIMAL cash_pay "个人现金支付"
    DECIMAL self_pay "自费+自付合计"
    TINYINT status "0-已受理 1-成功 2-已撤销 3-已退费"
    BIGINT req_log_id "发起结算的流水ID"
    DATETIME settle_time "结算完成时间"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_settle_detail["结算费用明细 · mip_settle_detail"] {
    BIGINT id "主键ID"
    BIGINT order_id "所属结算单ID"
    VARCHAR settle_no "结算单号（冗余）"
    INT item_seq "明细序号"
    VARCHAR item_type "DRUG/DIAG/MAT/IVD/OTHER"
    VARCHAR his_code "院内项目编码"
    VARCHAR his_name "院内项目名称"
    VARCHAR medi_code "医保项目编码"
    VARCHAR medi_name "医保项目名称"
    VARCHAR spec "规格"
    VARCHAR unit "单位"
    DECIMAL qty "数量"
    DECIMAL price "单价"
    DECIMAL amount "金额"
    DECIMAL self_pay_ratio "自付比例"
    DECIMAL fund_pay "本明细基金支付"
    DATETIME created_at "创建时间"
  }
  mip_gateway_log["前置机网关日志 · mip_gateway_log"] {
    BIGINT id "主键ID（雪花）"
  }
  mip_settle_order }o--|| mip_settle_detail : "order_id → id · 明细按结算单聚合；settle_no 另做冗余直查"
  mip_gateway_log }o--|| mip_settle_order : "req_log_id → id · 结算单回挂发起它的那笔交易流水"
  mip_gateway_log }o--|| mip_idempotent : "log_id → id · 幂等键指向首笔落库流水"
```

风险：结算单与明细是观测副本，不是账务主账；金额口径与 HIS 不一致时以 HIS 为准。

## 05 对账

批次 → 局端明细 → 差异 → 确认，四步闭环。本域 4 表，3 条库内关系，1 条指向上游。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_recon_batch` | 对账批次 | 按「日 × 来源」唯一，同一份文件重导不会重复 |
| `mip_recon_detail` | 局端对账明细 | 对账基准；row_no 留原文行号，对不上时能回文件定位 |
| `mip_recon_diff` | 对账差异 | 全套里唯一需要人处理的表：状态机 + 处理人 + 结论 |
| `mip_recon_confirm` | 对账确认 | 一天一条，财务签字留痕；飞检要的就是这张 |

```mermaid
erDiagram
  mip_recon_batch["对账批次 · mip_recon_batch"] {
    BIGINT id "主键ID"
    DATE bill_date "业务日期"
    VARCHAR source "MEDI-局端文件 OURS-我方汇总"
    VARCHAR file_name "局端对账文件名"
    VARCHAR file_md5 "文件MD5，防重复导入"
    INT medi_count "局端笔数"
    DECIMAL medi_amount "局端金额合计"
    INT our_count "我方笔数"
    DECIMAL our_amount "我方金额合计"
    INT diff_count "差异笔数"
    TINYINT status "0-待对账 1-对平 2-有差异 3-已确认"
    DATETIME fetched_at "文件获取时间"
    DATETIME finished_at "对账完成时间"
    DATETIME created_at "创建时间"
  }
  mip_recon_detail["局端对账明细 · mip_recon_detail"] {
    BIGINT id "主键ID"
    BIGINT batch_id "所属批次ID"
    DATE bill_date "业务日期"
    INT row_no "文件行号"
    VARCHAR settle_no "医保结算单号"
    VARCHAR trade_no "交易号"
    DECIMAL total_amount "医疗总费用"
    DECIMAL fund_pay "统筹基金支付"
    DECIMAL acct_pay "个人账户支付"
    DECIMAL cash_pay "个人现金支付"
    DATETIME settle_time "局端结算时间"
    DATETIME created_at "创建时间"
  }
  mip_recon_diff["对账差异 · mip_recon_diff"] {
    BIGINT id "主键ID"
    BIGINT batch_id "所属批次ID"
    DATE bill_date "业务日期"
    VARCHAR settle_no "结算单号"
    VARCHAR diff_type "OUR_ONLY/THEIR_ONLY/AMOUNT/STATUS"
    DECIMAL our_amount "我方金额"
    DECIMAL their_amount "局端金额"
    DECIMAL diff_amount "差额（我方-局端）"
    BIGINT our_log_id "我方结算流水ID"
    TINYINT handle_status "0-待处理 1-处理中 2-已处理 3-挂账"
    VARCHAR handle_type "OUR_FIX/THEIR_FIX/RESEND/REVERSAL/IGNORE"
    VARCHAR handler "处理人账号"
    DATETIME handle_time "处理时间"
    VARCHAR conclusion "处理结论"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_recon_confirm["对账确认 · mip_recon_confirm"] {
    BIGINT id "主键ID"
    DATE bill_date "业务日期（唯一）"
    BIGINT batch_id "对账批次ID"
    TINYINT confirm_result "1-对平 2-有差异已说明"
    INT diff_count "确认时差异笔数"
    DECIMAL diff_amount "确认时差异金额"
    VARCHAR confirmer "确认人账号"
    DATETIME confirm_time "确认时间"
    VARCHAR remark "确认说明"
    DATETIME created_at "创建时间"
  }
  mip_settle_order["医保结算单 · mip_settle_order"] {
    BIGINT id "主键ID"
    VARCHAR settle_no "医保结算单号（唯一）"
  }
  mip_recon_batch }o--|| mip_recon_detail : "batch_id → id · 局端明细按批次导入"
  mip_recon_batch }o--|| mip_recon_diff : "batch_id → id · 差异由批次比对产生"
  mip_recon_batch }o--|| mip_recon_confirm : "batch_id → id · 一天一次确认，挂当日批次"
  mip_settle_order }o--|| mip_recon_diff : "settle_no → settle_no · 差异回挂我方结算单；局端独有时为空"
```

风险：差异表是唯一需要人处理的表；只建表不做状态流转，等于没闭环。

## 06 补偿

失败单的处理队列 + 成功单的冲正落点。本域 2 表，0 条库内关系，2 条指向上游。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_resend_task` | 重发补偿任务 | 显式队列，才答得上「还有多少笔挂着」 |
| `mip_reversal` | 冲正撤销记录 | 退费链路的落点；没有它，退费只能靠流水反查 |

```mermaid
erDiagram
  mip_resend_task["重发补偿任务 · mip_resend_task"] {
    BIGINT id "主键ID"
    BIGINT src_log_id "原失败流水ID"
    VARCHAR msg_type "报文类型（冗余）"
    VARCHAR trade_no "业务幂等号（冗余）"
    VARCHAR reason "失败原因快照"
    TINYINT status "0-待核查 1-已核查 2-已重发 3-已放弃"
    TINYINT blocked "1-资金类被拦截"
    INT attempt_count "已重发次数"
    BIGINT last_log_id "最近一次重发流水ID"
    VARCHAR operator "发起人"
    VARCHAR checker "核查人"
    VARCHAR remark "处理说明"
    DATETIME created_at "创建时间"
    DATETIME checked_at "核查时间"
    DATETIME finished_at "结束时间"
  }
  mip_reversal["冲正撤销记录 · mip_reversal"] {
    BIGINT id "主键ID"
    VARCHAR reversal_no "撤销/冲正流水号（唯一）"
    VARCHAR orig_settle_no "原结算单号"
    VARCHAR orig_trade_no "原结算交易号"
    VARCHAR org_code "机构/院区编码"
    VARCHAR settle_type "OUTP-门诊 INP-住院"
    DECIMAL amount "冲正金额"
    VARCHAR reason "撤单原因"
    TINYINT status "0-已受理 1-成功 2-失败"
    BIGINT req_log_id "撤销交易流水ID"
    DATETIME reversal_time "撤销完成时间"
    VARCHAR err_msg "失败原因"
    DATETIME created_at "创建时间"
  }
  mip_gateway_log["前置机网关日志 · mip_gateway_log"] {
    BIGINT id "主键ID（雪花）"
  }
  mip_settle_order["医保结算单 · mip_settle_order"] {
    BIGINT id "主键ID"
    VARCHAR settle_no "医保结算单号（唯一）"
  }
  mip_gateway_log }o--|| mip_resend_task : "src_log_id → id · 补偿任务由失败流水派生"
  mip_settle_order }o--|| mip_reversal : "orig_settle_no → settle_no · 冲正必须指向原结算单"
```

风险：资金类仍禁止在前置机重发，blocked=1 只做留痕，放行必须走人工核查。

## 07 目录版本与告警事件

目录按版本回放，告警从规则延到事件与通知。本域 5 表，3 条库内关系，2 条指向上游。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_dict_version` | 医保目录版本 | 任意日期可回放；「某日该编码在不在目录」靠它答 |
| `mip_dict_change` | 目录变更流水 | 存前后快照，稽核时能按字段比对，不用猜 |
| `mip_dict_sync_task` | 目录同步任务 | 批量同步不进流水口径，单独留执行记录 |
| `mip_alert_event` | 告警事件 | 阈值留快照，规则改了也能复盘当时为什么告 |
| `mip_alert_notify` | 告警通知记录 | 发了没发出去要能查，否则「告警没收到」说不清 |

```mermaid
erDiagram
  mip_dict_version["医保目录版本 · mip_dict_version"] {
    BIGINT id "主键ID"
    VARCHAR dict_type "DRUG/DIAG/MAT/IVD"
    VARCHAR version_no "版本号或批次号"
    VARCHAR source_code "1301/1302/1305/1306"
    DATE effective_date "生效日期"
    INT total_count "本版条目数"
    INT add_count "新增条数"
    INT change_count "变更条数"
    INT stop_count "停用条数"
    TINYINT status "0-下载中 1-已生效 2-已作废"
    DATETIME applied_at "生效时间"
    DATETIME created_at "创建时间"
  }
  mip_dict_change["目录变更流水 · mip_dict_change"] {
    BIGINT id "主键ID"
    BIGINT version_id "所属版本ID"
    VARCHAR dict_type "DRUG/DIAG/MAT/IVD"
    VARCHAR medi_code "医保编码"
    VARCHAR medi_name "医保名称"
    VARCHAR change_type "ADD/UPDATE/STOP/RESTORE"
    JSON before_json "变更前快照"
    JSON after_json "变更后快照"
    DATE effective_date "生效日期"
    DATETIME changed_at "变更落地时间"
  }
  mip_dict_sync_task["目录同步任务 · mip_dict_sync_task"] {
    BIGINT id "主键ID"
    VARCHAR dict_type "DRUG/DIAG/MAT/IVD"
    VARCHAR source_code "下载交易码"
    VARCHAR trigger_type "MANUAL/SCHEDULE/RETRY"
    TINYINT success "0-失败 1-成功"
    INT row_count "写入/更新条数"
    INT cost_ms "耗时毫秒"
    BIGINT log_id "对应网关流水ID"
    BIGINT version_id "生成的版本ID"
    VARCHAR err_msg "失败原因"
    DATETIME started_at "开始时间"
    DATETIME finished_at "结束时间"
  }
  mip_alert_event["告警事件 · mip_alert_event"] {
    BIGINT id "主键ID"
    BIGINT rule_id "命中规则ID"
    VARCHAR rule_type "FAIL_RATE/FAIL_COUNT/AVG_COST"
    DECIMAL metric_value "命中时指标值"
    DECIMAL threshold "命中时阈值"
    TINYINT level "1-提示 2-警告 3-严重"
    DATETIME window_start "统计窗口开始"
    DATETIME window_end "统计窗口结束"
    TINYINT status "0-未确认 1-已确认 2-已关闭"
    VARCHAR handler "处理人账号"
    DATETIME handle_time "处理时间"
    VARCHAR remark "处理说明"
    DATETIME created_at "触发时间"
  }
  mip_alert_notify["告警通知记录 · mip_alert_notify"] {
    BIGINT id "主键ID"
    BIGINT event_id "告警事件ID"
    VARCHAR channel "SMS/WECOM/MAIL"
    VARCHAR target "接收人/群/邮箱"
    TINYINT success "0-失败 1-成功"
    VARCHAR err_msg "失败原因"
    DATETIME sent_at "发送时间"
    DATETIME created_at "创建时间"
  }
  mip_dict_cache["医保目录缓存 · mip_dict_cache"] {
    BIGINT id "主键ID"
    VARCHAR medi_code "医保编码"
  }
  mip_alert_rule["告警规则 · mip_alert_rule"] {
    BIGINT id "主键ID"
  }
  mip_dict_version }o--|| mip_dict_change : "version_id → id · 变更流水归属于某个版本"
  mip_dict_version }o--|| mip_dict_sync_task : "version_id → id · 一次同步生成一个版本"
  mip_alert_event }o--|| mip_alert_notify : "event_id → id · 一个事件可多渠道通知"
  mip_dict_cache }o--|| mip_dict_change : "medi_code → medi_code · 变更按医保编码对照当前快照；快照里可能还没有"
  mip_alert_rule }o--|| mip_alert_event : "rule_id → id · 事件由规则命中产生"
```

风险：版本与变更要靠下载任务真实写入；只建表不接 1301/1302/1305/1306，表会一直是空的。

## 08 证书与主数据

证书台账、轮换痕迹、机构/科室/医师备案、报文模板版本。本域 6 表，2 条库内关系。

| 表 | 注释 | 要点 |
| --- | --- | --- |
| `mip_cert` | 证书台账 | 只存证书与公钥，私钥不入库不出机 |
| `mip_key_rotate_log` | 密钥轮换记录 | 换过几次证、谁换的、旧序列号是什么，只能靠它 |
| `mip_org` | 定点机构 | 一院多区时靠它分账；分账口径仍以 HIS 为准 |
| `mip_dept` | 科室备案 | 唯一键是 (org_code, dept_code)，科室码在院内并不全局唯一 |
| `mip_doctor` | 医师护士备案 | 存哈希不存明文；备案是医保硬要求，不备案的费用上传会被退 |
| `mip_msg_template` | 报文模板版本 | 国标升版时新旧报文并存，靠版本号区分 |

```mermaid
erDiagram
  mip_cert["证书台账 · mip_cert"] {
    BIGINT id "主键ID"
    VARCHAR cert_type "SIGN/CERT/MEDI_PUB/SUB_CA/ROOT_CA"
    VARCHAR subject "证书主体 DN"
    VARCHAR issuer "签发者 DN"
    VARCHAR serial_no "证书序列号（唯一）"
    VARCHAR key_alg "密钥算法（SM2）"
    VARCHAR sign_alg "签名算法（SM3withSM2）"
    VARCHAR fingerprint "SM3 指纹"
    DATETIME not_before "生效时间"
    DATETIME not_after "失效时间"
    VARCHAR file_path "证书文件路径"
    TINYINT status "0-有效 1-即将到期 2-已过期 3-已吊销"
    DATETIME last_check_at "最近校验时间"
    VARCHAR remark "备注"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_key_rotate_log["密钥轮换记录 · mip_key_rotate_log"] {
    BIGINT id "主键ID"
    BIGINT cert_id "新证书ID"
    VARCHAR cert_type "证书用途"
    VARCHAR action "ROTATE/RENEW/REVOKE/IMPORT"
    VARCHAR old_serial "旧证书序列号"
    VARCHAR new_serial "新证书序列号"
    VARCHAR operator "操作人账号"
    DATETIME operate_time "操作时间"
    VARCHAR reason "轮换原因"
    BIGINT audit_log_id "对应审计记录ID"
    DATETIME created_at "创建时间"
  }
  mip_org["定点机构 · mip_org"] {
    BIGINT id "主键ID"
    VARCHAR org_code "院内机构/院区编码（唯一）"
    VARCHAR org_name "机构名称"
    VARCHAR medi_org_code "医保定点机构编码"
    VARCHAR parent_code "上级机构编码"
    VARCHAR org_level "HQ/BRANCH/CLINIC"
    TINYINT status "1-启用 0-停用"
    VARCHAR remark "备注"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_dept["科室备案 · mip_dept"] {
    BIGINT id "主键ID"
    VARCHAR org_code "所属机构编码"
    VARCHAR dept_code "院内科室编码"
    VARCHAR dept_name "科室名称"
    VARCHAR medi_dept_code "医保科室编码"
    VARCHAR dept_type "OUTP/INP/OTHER"
    TINYINT status "1-启用 0-停用"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_doctor["医师护士备案 · mip_doctor"] {
    BIGINT id "主键ID"
    VARCHAR doctor_code "院内人员编码（唯一）"
    VARCHAR doctor_name "姓名"
    VARCHAR id_card_hash "身份证号 SM3 摘要"
    VARCHAR title_code "职称码"
    VARCHAR practice_no "执业证书编号"
    VARCHAR medi_doctor_code "医保备案编码"
    VARCHAR dept_code "所属科室编码"
    VARCHAR org_code "所属机构编码"
    TINYINT status "1-启用 0-停用"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_msg_template["报文模板版本 · mip_msg_template"] {
    BIGINT id "主键ID"
    VARCHAR msg_type "报文类型（交易编号）"
    VARCHAR version "接口规范版本"
    JSON schema_json "字段结构与必填约束"
    DATE effective_date "生效日期"
    TINYINT status "0-草稿 1-生效 2-停用"
    VARCHAR remark "备注"
    DATETIME created_at "创建时间"
    DATETIME updated_at "更新时间"
  }
  mip_cert }o--|| mip_key_rotate_log : "cert_id → id · 轮换记录指向新证书"
  mip_org }o--|| mip_dept : "org_code → org_code · 科室挂在机构下"
```

风险：主数据是「映射」不是「主档」，不能反向覆盖 HIS；证书只存证书，私钥不进库。

## 多态列与外部断链

`mip_audit_log.target` 是多态列，一个字段指向四类对象，不能画成一条线：

| action | target 实际内容 | 指向 |
| --- | --- | --- |
| RESEND / RESEND_BLOCKED | 交易号，批量时为「批量重发 N 笔」 | `mip_gateway_log.trade_no`、`mip_resend_task.trade_no` |
| DICT_CREATE / DICT_UPDATE / DICT_DELETE | `dictType/hisCode` | `mip_dict_cache(dict_type, his_code)` |
| DICT_DOWNLOAD | `dict:<type>` | `mip_dict_sync_task` |
| ALERT_RULE | 规则类型 | `mip_alert_rule.rule_type` |
| RECON_EXPORT / RECON_CONFIRM | `recon:<日期>` | `mip_recon_confirm.bill_date` |
| CERT_ROTATE | 证书序列号 | `mip_cert.serial_no` |

指向库外的参照（不画线）：

- `mip_gateway_log.trade_no` → HIS 结算台账 / 局端结算单号，跨库、跨机构
- `mip_gateway_log.msg_type` → 交易码码表，不是表，字典在 `source/front/src/lib/msgTypes.js`
- `mip_settle_order.his_settle_no` / `visit_no` / `patient_id` → HIS 收费域主键，只存不改
- `mip_dict_cache.medi_code` → 医保局目录，生产期由 1301/1302/1305/1306 下载同步

## 如何复核

```sql
-- 表数应为 25
SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='mip_gateway';

-- 库内唯一一条有数据证据的关系，命中率
SELECT COUNT(*) AS 审计行数,
       SUM(username IN (SELECT username FROM mip_sys_user)) AS 命中,
       COUNT(DISTINCT username) AS 账号数
FROM mip_audit_log;

-- 对账闭环是否真的在转：有批次但无差异处理，说明只建表没跑流程
SELECT b.bill_date, b.diff_count,
       SUM(d.handle_status IN (0,1)) AS 未处理差异
FROM mip_recon_batch b LEFT JOIN mip_recon_diff d ON d.batch_id = b.id
GROUP BY b.bill_date ORDER BY b.bill_date DESC LIMIT 7;
```

改表后同步三处：`docs/10-ER关系图/relationships.csv`、本文件、以及页面 `index.html` 里的 `DATA`（分域图、`edges`、`keycols` 三块）。
