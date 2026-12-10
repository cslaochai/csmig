-- 前置机请求/响应日志：每笔HIS→医保局调用落一条，对账/排查重复扣费/审计用
CREATE TABLE IF NOT EXISTS mip_gateway_log (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    msg_type     VARCHAR(64)  NULL COMMENT '报文类型（1101/2001/2201/2206/2304/2401/4101/4102/dayBill等）',
    trade_no     VARCHAR(64)  NOT NULL COMMENT '业务幂等号（HIS传的）',
    success      TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    cost_ms      INT          NULL COMMENT '上游耗时毫秒',
    request_body  MEDIUMTEXT   NULL COMMENT 'HIS请求业务明文（密文信封已解封）',
    request_raw   MEDIUMTEXT   NULL COMMENT 'HIS原始请求（仅密文信封留档）',
    response_body MEDIUMTEXT   NULL COMMENT '医保局响应业务明文（密文信封已解封）',
    response_raw  MEDIUMTEXT   NULL COMMENT '医保局原始回执（仅密文信封留档）',
    err_msg      VARCHAR(500) NULL COMMENT '失败原因',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_trade_no (trade_no),
    KEY idx_msg_type_time (msg_type, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='前置机网关日志';

-- 前置机管理用户：登录鉴权（对齐 cslk sys_user 核心字段；初始 admin 账号由 DataInitializer 创建）
CREATE TABLE IF NOT EXISTS mip_sys_user (
    id               BIGINT       NOT NULL COMMENT '主键ID',
    username         VARCHAR(64)  NOT NULL COMMENT '登录账号',
    password         VARCHAR(128) NOT NULL COMMENT 'BCrypt密码哈希',
    real_name        VARCHAR(64)  NOT NULL COMMENT '姓名',
    role_code        VARCHAR(32)  NOT NULL DEFAULT 'ADMIN' COMMENT '角色编码',
    status           TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-禁用',
    last_login_time  DATETIME     NULL COMMENT '最近登录时间',
    last_login_ip    VARCHAR(64)  NULL COMMENT '最近登录IP',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='前置机管理用户';

-- 医保目录缓存：院内目录 ↔ 医保目录匹配关系（药品/诊疗/耗材/体外诊断试剂），开发期本地维护，生产期对接医保局目录下载接口
CREATE TABLE IF NOT EXISTS mip_dict_cache (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    dict_type    VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG-药品 DIAG-诊疗项目 MAT-医用耗材 IVD-体外诊断试剂',
    his_code     VARCHAR(64)  NOT NULL COMMENT '院内编码',
    his_name     VARCHAR(200) NOT NULL COMMENT '院内名称',
    medi_code    VARCHAR(64)  NULL COMMENT '医保编码',
    medi_name    VARCHAR(200) NULL COMMENT '医保名称',
    match_status TINYINT      NOT NULL DEFAULT 0 COMMENT '匹配状态：0-未匹配 1-已匹配',
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_code (dict_type, his_code),
    KEY idx_type_status (dict_type, match_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医保目录缓存';

-- 操作审计日志：登录/重发/目录变更/对账导出等管理操作留痕，等保审计用
CREATE TABLE IF NOT EXISTS mip_audit_log (
    id         BIGINT       NOT NULL COMMENT '主键ID',
    username   VARCHAR(64)  NOT NULL COMMENT '操作人',
    action     VARCHAR(32)  NOT NULL COMMENT '操作：LOGIN/LOGOUT/RESEND/DICT_CREATE/DICT_DELETE/RECON_EXPORT',
    target     VARCHAR(64)  NULL COMMENT '操作对象（日志ID/目录ID等）',
    detail     VARCHAR(500) NULL COMMENT '操作详情',
    ip         VARCHAR(64)  NULL COMMENT '操作来源IP',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_action_time (action, created_at),
    KEY idx_username_time (username, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作审计日志';

-- 告警规则：失败率/超时阈值配置，生产期由定时任务按规则扫描并推送
CREATE TABLE IF NOT EXISTS mip_alert_rule (
    id          BIGINT       NOT NULL COMMENT '主键ID',
    rule_type   VARCHAR(32)  NOT NULL COMMENT '规则类型：FAIL_RATE-失败率 FAIL_COUNT-失败笔数 AVG_COST-平均耗时',
    threshold   DECIMAL(10,2) NOT NULL COMMENT '阈值（失败率为百分数，如10.00表示10%）',
    enabled     TINYINT      NOT NULL DEFAULT 1 COMMENT '1-启用 0-停用',
    remark      VARCHAR(200) NULL COMMENT '规则说明',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='告警规则';

-- ===================== 04 交易与单据 =====================

-- 交易幂等键：(msg_type, trade_no) 唯一，HIS 侧重发不会再穿到局端
CREATE TABLE IF NOT EXISTS mip_idempotent (
    id         BIGINT      NOT NULL COMMENT '主键ID',
    msg_type   VARCHAR(64) NOT NULL COMMENT '报文类型（交易编号）',
    trade_no   VARCHAR(64) NOT NULL COMMENT '业务幂等号（HIS 传入）',
    state      TINYINT     NOT NULL DEFAULT 0 COMMENT '0-处理中 1-成功 2-失败 3-已撤销',
    log_id     BIGINT      NULL COMMENT '首笔落库的流水ID（mip_gateway_log.id）',
    first_seen DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次受理时间',
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_trade (msg_type, trade_no),
    KEY idx_state_time (state, first_seen)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='交易幂等键';

-- 医保结算单（单头）：一次结算一张单，挂多条交易行
CREATE TABLE IF NOT EXISTS mip_settle_order (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    settle_no     VARCHAR(64)   NOT NULL COMMENT '医保结算单号（局端返回的结算流水号）',
    his_settle_no VARCHAR(64)   NULL COMMENT 'HIS 结算流水号（院内侧，用于回挂 HIS 账）',
    org_code      VARCHAR(64)   NULL COMMENT '定点机构/院区编码（mip_org.org_code）',
    visit_no      VARCHAR(64)   NULL COMMENT '就诊号（门诊挂号号/住院登记号）',
    patient_id    VARCHAR(64)   NULL COMMENT '患者主索引（HIS 患者ID）',
    patient_name  VARCHAR(64)   NULL COMMENT '患者姓名',
    id_card_mask  VARCHAR(32)   NULL COMMENT '身份证号掩码（仅留前6后4，不存明文）',
    settle_type   VARCHAR(16)   NOT NULL DEFAULT 'OUTP' COMMENT 'OUTP-门诊 INP-住院',
    med_type      VARCHAR(16)   NULL COMMENT '医疗类别码，原样存局端码值',
    total_amount  DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '医疗总费用',
    fund_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '统筹基金支付',
    acct_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人账户支付',
    cash_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人现金支付',
    self_pay      DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '自费+自付合计',
    status        TINYINT       NOT NULL DEFAULT 0 COMMENT '0-已受理 1-结算成功 2-已撤销 3-已退费',
    req_log_id    BIGINT        NULL COMMENT '发起结算的交易流水ID（mip_gateway_log.id）',
    settle_time   DATETIME      NULL COMMENT '结算完成时间（取局端回执）',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_settle_no (settle_no),
    KEY idx_visit (visit_no),
    KEY idx_status_time (status, settle_time),
    KEY idx_req_log (req_log_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医保结算单';

-- 结算费用明细：项目级构成，退费与稽核按此核对
CREATE TABLE IF NOT EXISTS mip_settle_detail (
    id             BIGINT        NOT NULL COMMENT '主键ID',
    order_id       BIGINT        NOT NULL COMMENT '所属结算单ID（mip_settle_order.id）',
    settle_no      VARCHAR(64)   NOT NULL COMMENT '结算单号（冗余，便于按单直查，免回表）',
    item_seq       INT           NOT NULL DEFAULT 0 COMMENT '明细序号（局端回执顺序）',
    item_type      VARCHAR(16)   NOT NULL COMMENT 'DRUG-药品 DIAG-诊疗 MAT-耗材 IVD-试剂 OTHER-其他',
    his_code       VARCHAR(64)   NULL COMMENT '院内项目编码',
    his_name       VARCHAR(200)  NULL COMMENT '院内项目名称',
    medi_code      VARCHAR(64)   NULL COMMENT '医保项目编码',
    medi_name      VARCHAR(200)  NULL COMMENT '医保项目名称',
    spec           VARCHAR(128)  NULL COMMENT '规格',
    unit           VARCHAR(32)   NULL COMMENT '单位',
    qty            DECIMAL(12,3) NOT NULL DEFAULT 0.000 COMMENT '数量',
    price          DECIMAL(12,4) NOT NULL DEFAULT 0.0000 COMMENT '单价',
    amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '金额（数量×单价）',
    self_pay_ratio DECIMAL(6,4)  NULL COMMENT '自付比例（0.1000 表示 10%）',
    fund_pay       DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本明细基金支付',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_order (order_id),
    KEY idx_settle (settle_no),
    KEY idx_item (item_type, medi_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='结算费用明细';

-- ===================== 05 对账 =====================

-- 对账批次：按「日 × 数据来源」唯一，支持重跑
CREATE TABLE IF NOT EXISTS mip_recon_batch (
    id          BIGINT        NOT NULL COMMENT '主键ID',
    bill_date   DATE          NOT NULL COMMENT '业务日期（对账日）',
    source      VARCHAR(16)   NOT NULL DEFAULT 'MEDI' COMMENT 'MEDI-局端对账文件 OURS-我方汇总',
    file_name   VARCHAR(255)  NULL COMMENT '局端对账文件名（源为 OURS 时为空）',
    file_md5    VARCHAR(64)   NULL COMMENT '文件 MD5，防同一份文件重复导入',
    medi_count  INT           NOT NULL DEFAULT 0 COMMENT '局端笔数',
    medi_amount DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '局端金额合计',
    our_count   INT           NOT NULL DEFAULT 0 COMMENT '我方笔数',
    our_amount  DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '我方金额合计',
    diff_count  INT           NOT NULL DEFAULT 0 COMMENT '差异笔数',
    status      TINYINT       NOT NULL DEFAULT 0 COMMENT '0-待对账 1-已对平 2-有差异 3-已确认',
    fetched_at  DATETIME      NULL COMMENT '文件获取时间',
    finished_at DATETIME      NULL COMMENT '对账完成时间',
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_date_source (bill_date, source),
    KEY idx_status_date (status, bill_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对账批次';

-- 局端对账明细：对账基准，逐单落行
CREATE TABLE IF NOT EXISTS mip_recon_detail (
    id           BIGINT        NOT NULL COMMENT '主键ID',
    batch_id     BIGINT        NOT NULL COMMENT '所属对账批次ID（mip_recon_batch.id）',
    bill_date    DATE          NOT NULL COMMENT '业务日期（冗余，便于直接按日查）',
    row_no       INT           NOT NULL DEFAULT 0 COMMENT '文件行号（对不上时可回原文定位）',
    settle_no    VARCHAR(64)   NOT NULL COMMENT '医保结算单号',
    trade_no     VARCHAR(64)   NULL COMMENT '交易号（局端文件给到时有值）',
    total_amount DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '医疗总费用',
    fund_pay     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '统筹基金支付',
    acct_pay     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人账户支付',
    cash_pay     DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '个人现金支付',
    settle_time  DATETIME      NULL COMMENT '局端结算时间',
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_batch (batch_id),
    KEY idx_settle (settle_no),
    KEY idx_date (bill_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='局端对账明细';

-- 对账差异：唯一需要人处理的表，状态机+处理人+结论
CREATE TABLE IF NOT EXISTS mip_recon_diff (
    id            BIGINT        NOT NULL COMMENT '主键ID',
    batch_id      BIGINT        NOT NULL COMMENT '所属对账批次ID（mip_recon_batch.id）',
    bill_date     DATE          NOT NULL COMMENT '业务日期',
    settle_no     VARCHAR(64)   NULL COMMENT '结算单号（无法定位单号时为空，按批汇总看）',
    diff_type     VARCHAR(32)   NOT NULL COMMENT 'OUR_ONLY-我方有局端无 THEIR_ONLY-局端有我方无 AMOUNT-金额不符 STATUS-状态不符',
    our_amount    DECIMAL(12,2) NULL COMMENT '我方金额',
    their_amount  DECIMAL(12,2) NULL COMMENT '局端金额',
    diff_amount   DECIMAL(12,2) NULL COMMENT '差额（我方-局端）',
    our_log_id    BIGINT        NULL COMMENT '我方结算交易流水ID（mip_gateway_log.id）',
    handle_status TINYINT       NOT NULL DEFAULT 0 COMMENT '0-待处理 1-处理中 2-已处理 3-挂账',
    handle_type   VARCHAR(32)   NULL COMMENT 'OUR_FIX-我方补记 THEIR_FIX-局端补记 RESEND-重发 REVERSAL-冲正 IGNORE-无需处理',
    handler       VARCHAR(64)   NULL COMMENT '处理人账号',
    handle_time   DATETIME      NULL COMMENT '处理时间',
    conclusion    VARCHAR(500)  NULL COMMENT '处理结论',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_batch (batch_id),
    KEY idx_status_time (handle_status, bill_date),
    KEY idx_settle (settle_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对账差异';

-- 对账确认：一天一条，财务签字留痕
CREATE TABLE IF NOT EXISTS mip_recon_confirm (
    id             BIGINT        NOT NULL COMMENT '主键ID',
    bill_date      DATE          NOT NULL COMMENT '业务日期',
    batch_id       BIGINT        NULL COMMENT '对账批次ID（mip_recon_batch.id）',
    confirm_result TINYINT       NOT NULL DEFAULT 1 COMMENT '1-对平 2-有差异已说明',
    diff_count     INT           NOT NULL DEFAULT 0 COMMENT '确认时差异笔数',
    diff_amount    DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '确认时差异金额合计',
    confirmer      VARCHAR(64)   NOT NULL COMMENT '确认人账号',
    confirm_time   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '确认时间',
    remark         VARCHAR(500)  NULL COMMENT '确认说明（差异原因归因）',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_date (bill_date),
    KEY idx_confirmer_time (confirmer, confirm_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对账确认';

-- ===================== 06 补偿 =====================

-- 重发补偿任务：显式队列，答得上「还有多少笔挂着」
CREATE TABLE IF NOT EXISTS mip_resend_task (
    id            BIGINT       NOT NULL COMMENT '主键ID',
    src_log_id    BIGINT       NOT NULL COMMENT '原失败流水ID（mip_gateway_log.id）',
    msg_type      VARCHAR(64)  NOT NULL COMMENT '报文类型（冗余，列表不必回表）',
    trade_no      VARCHAR(64)  NOT NULL COMMENT '业务幂等号（冗余）',
    reason        VARCHAR(200) NULL COMMENT '失败原因快照（建任务时从原流水抄一份）',
    status        TINYINT      NOT NULL DEFAULT 0 COMMENT '0-待核查 1-已核查待重发 2-已重发 3-已放弃',
    blocked       TINYINT      NOT NULL DEFAULT 0 COMMENT '1-资金类交易被拦截，不允许在前置机重发',
    attempt_count INT          NOT NULL DEFAULT 0 COMMENT '已重发次数',
    last_log_id   BIGINT       NULL COMMENT '最近一次重发产生的流水ID（mip_gateway_log.id）',
    operator      VARCHAR(64)  NULL COMMENT '发起人账号',
    checker       VARCHAR(64)  NULL COMMENT '核查人账号（资金类必须人工核查后放行）',
    remark        VARCHAR(500) NULL COMMENT '处理说明',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    checked_at    DATETIME     NULL COMMENT '核查时间',
    finished_at   DATETIME     NULL COMMENT '结束时间（已重发/已放弃）',
    PRIMARY KEY (id),
    KEY idx_status_time (status, created_at),
    KEY idx_src_log (src_log_id),
    KEY idx_trade (trade_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='重发补偿任务';

-- 冲正/撤销：退费链路的落点，回挂原结算单
CREATE TABLE IF NOT EXISTS mip_reversal (
    id             BIGINT        NOT NULL COMMENT '主键ID',
    reversal_no    VARCHAR(64)   NOT NULL COMMENT '撤销/冲正流水号（局端回执）',
    orig_settle_no VARCHAR(64)   NOT NULL COMMENT '原结算单号（mip_settle_order.settle_no）',
    orig_trade_no  VARCHAR(64)   NULL COMMENT '原结算交易号',
    org_code       VARCHAR(64)   NULL COMMENT '定点机构/院区编码',
    settle_type    VARCHAR(16)   NULL COMMENT 'OUTP-门诊 INP-住院',
    amount         DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '冲正金额（应等于原结算基金支付+账户支付）',
    reason         VARCHAR(200)  NULL COMMENT '撤单原因：患者退费/结算错误/重复结算/其他',
    status         TINYINT       NOT NULL DEFAULT 0 COMMENT '0-已受理 1-成功 2-失败',
    req_log_id     BIGINT        NULL COMMENT '撤销交易流水ID（mip_gateway_log.id）',
    reversal_time  DATETIME      NULL COMMENT '撤销完成时间',
    err_msg        VARCHAR(500)  NULL COMMENT '失败原因',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_reversal_no (reversal_no),
    KEY idx_orig_settle (orig_settle_no),
    KEY idx_status_time (status, reversal_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='冲正撤销记录';

-- ===================== 07 目录版本与告警事件 =====================

-- 目录版本：任意日期可回放当时的目录
CREATE TABLE IF NOT EXISTS mip_dict_version (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    dict_type      VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    version_no     VARCHAR(32)  NOT NULL COMMENT '版本号或下载批次号（局端给什么存什么）',
    source_code    VARCHAR(16)  NULL COMMENT '下载交易码：1301药品 1302中药饮片 1305诊疗 1306耗材',
    effective_date DATE         NULL COMMENT '生效日期（用于按日回放）',
    total_count    INT          NOT NULL DEFAULT 0 COMMENT '本版条目数',
    add_count      INT          NOT NULL DEFAULT 0 COMMENT '新增条数',
    change_count   INT          NOT NULL DEFAULT 0 COMMENT '变更条数',
    stop_count     INT          NOT NULL DEFAULT 0 COMMENT '停用条数',
    status         TINYINT      NOT NULL DEFAULT 0 COMMENT '0-下载中 1-已生效（当前版本）2-已作废',
    applied_at     DATETIME     NULL COMMENT '生效时间',
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_version (dict_type, version_no),
    KEY idx_type_eff (dict_type, effective_date),
    KEY idx_type_status (dict_type, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医保目录版本';

-- 目录变更流水：新增/变更/停用/恢复，存前后快照
CREATE TABLE IF NOT EXISTS mip_dict_change (
    id             BIGINT       NOT NULL COMMENT '主键ID',
    version_id     BIGINT       NULL COMMENT '所属版本ID（mip_dict_version.id）',
    dict_type      VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    medi_code      VARCHAR(64)  NOT NULL COMMENT '医保编码',
    medi_name      VARCHAR(200) NULL COMMENT '医保名称（变更后名称）',
    change_type    VARCHAR(16)  NOT NULL COMMENT 'ADD-新增 UPDATE-变更 STOP-停用 RESTORE-恢复',
    before_json    JSON         NULL COMMENT '变更前快照',
    after_json     JSON         NULL COMMENT '变更后快照',
    effective_date DATE         NULL COMMENT '生效日期',
    changed_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '变更落地时间',
    PRIMARY KEY (id),
    KEY idx_type_code (dict_type, medi_code),
    KEY idx_version (version_id),
    KEY idx_time (changed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医保目录变更流水';

-- 目录同步任务：每次下载一批，成功失败都留
CREATE TABLE IF NOT EXISTS mip_dict_sync_task (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    dict_type    VARCHAR(16)  NOT NULL COMMENT '目录类型：DRUG/DIAG/MAT/IVD',
    source_code  VARCHAR(16)  NULL COMMENT '下载交易码',
    trigger_type VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL-手工 SCHEDULE-定时 RETRY-重试',
    success      TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    row_count    INT          NOT NULL DEFAULT 0 COMMENT '写入/更新条数',
    cost_ms      INT          NULL COMMENT '耗时毫秒',
    log_id       BIGINT       NULL COMMENT '对应网关流水ID（mip_gateway_log.id）',
    version_id   BIGINT       NULL COMMENT '生成的目录版本ID（mip_dict_version.id）',
    err_msg      VARCHAR(500) NULL COMMENT '失败原因',
    started_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    finished_at  DATETIME     NULL COMMENT '结束时间',
    PRIMARY KEY (id),
    KEY idx_type_time (dict_type, started_at),
    KEY idx_success_time (success, started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='目录同步任务';

-- 告警事件：命中后的对象，带确认/关闭状态
CREATE TABLE IF NOT EXISTS mip_alert_event (
    id           BIGINT        NOT NULL COMMENT '主键ID',
    rule_id      BIGINT        NOT NULL COMMENT '命中规则ID（mip_alert_rule.id）',
    rule_type    VARCHAR(32)   NOT NULL COMMENT 'FAIL_RATE/FAIL_COUNT/AVG_COST（冗余）',
    metric_value DECIMAL(12,2) NOT NULL COMMENT '命中时指标值（失败率% / 笔数 / 毫秒）',
    threshold    DECIMAL(12,2) NOT NULL COMMENT '命中时阈值（留快照，规则改了也能复盘）',
    level        TINYINT       NOT NULL DEFAULT 2 COMMENT '1-提示 2-警告 3-严重',
    window_start DATETIME      NULL COMMENT '统计窗口开始',
    window_end   DATETIME      NULL COMMENT '统计窗口结束',
    status       TINYINT       NOT NULL DEFAULT 0 COMMENT '0-未确认 1-已确认 2-已关闭',
    handler      VARCHAR(64)   NULL COMMENT '处理人账号',
    handle_time  DATETIME      NULL COMMENT '处理时间',
    remark       VARCHAR(500)  NULL COMMENT '处理说明',
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '触发时间',
    PRIMARY KEY (id),
    KEY idx_rule (rule_id),
    KEY idx_status_time (status, created_at),
    KEY idx_level_time (level, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='告警事件';

-- 告警通知：发了什么、发没发出去
CREATE TABLE IF NOT EXISTS mip_alert_notify (
    id         BIGINT       NOT NULL COMMENT '主键ID',
    event_id   BIGINT       NOT NULL COMMENT '告警事件ID（mip_alert_event.id）',
    channel    VARCHAR(16)  NOT NULL COMMENT 'SMS-短信 WECOM-企业微信 MAIL-邮件',
    target     VARCHAR(128) NULL COMMENT '接收人/群/邮箱',
    success    TINYINT      NOT NULL DEFAULT 0 COMMENT '0-失败 1-成功',
    err_msg    VARCHAR(300) NULL COMMENT '失败原因',
    sent_at    DATETIME     NULL COMMENT '发送时间',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_event (event_id),
    KEY idx_time (sent_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='告警通知记录';

-- ===================== 08 证书与主数据 =====================

-- 证书台账：只存证书，不存私钥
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='证书台账';

-- 密钥轮换记录：换过几次证、谁换的
CREATE TABLE IF NOT EXISTS mip_key_rotate_log (
    id           BIGINT       NOT NULL COMMENT '主键ID',
    cert_id      BIGINT       NULL COMMENT '新证书ID（mip_cert.id；导入公钥时可能为空）',
    cert_type    VARCHAR(24)  NOT NULL COMMENT '证书用途，同 mip_cert.cert_type',
    action       VARCHAR(16)  NOT NULL COMMENT 'ROTATE-换证 RENEW-续期 REVOKE-吊销 IMPORT-导入',
    old_serial   VARCHAR(64)  NULL COMMENT '旧证书序列号',
    new_serial   VARCHAR(64)  NULL COMMENT '新证书序列号',
    operator     VARCHAR(64)  NULL COMMENT '操作人账号',
    operate_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    reason       VARCHAR(200) NULL COMMENT '轮换原因（到期/泄露/局端换发）',
    audit_log_id BIGINT       NULL COMMENT '对应审计记录ID（mip_audit_log.id）',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_type_time (cert_type, operate_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='密钥轮换记录';

-- 定点机构/院区：一院多区时区分是谁的账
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定点机构';

-- 科室备案：院内科室码 ↔ 医保科室码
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='科室备案';

-- 医师护士备案：不存身份证明文，只存 SM3 摘要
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医师护士备案';

-- 报文模板版本：国标升级时新旧报文并存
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='报文模板版本';
