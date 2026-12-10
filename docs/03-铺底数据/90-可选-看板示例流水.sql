-- =====================================================================
-- 铺底数据 · 可选 · 看板示例流水
-- 表：mip_gateway_log
-- 语句：INSERT 1 / UPDATE 0 / DELETE 0；插入 6 行
-- 用途：全新环境里接口监控、实时看板、对账、告警四个页面没数据可看，本文件给 6 条示例流水。
--
-- 【不要在生产或已有真实流水的库上执行】：
--   这些行会被算进当日统计、对账 CSV 和告警失败率，造成账面与实际不符。
--   仅用于演示环境；撤销用文件末尾的 DELETE（按 id 段精确删除，不碰真实流水）。
-- 口径：id 取 9000001~9000006，与雪花主键不会撞；报文为业务明文，与线上落库格式一致。
-- =====================================================================
SET NAMES utf8mb4;
START TRANSACTION;

INSERT IGNORE INTO mip_gateway_log
(id, msg_type, trade_no, success, cost_ms, request_body, request_raw, response_body, response_raw, err_msg, created_at) VALUES
(9000001, '2207', 'SB2026121000147-2207', 1, 73,
 '{"tradeNo":"SB2026121000147-2207","billNo":"SB2026121000147","encounterType":"1","idCard":"340122196201033001","insuranceNo":"340122196201033001","patientName":"田银荷","items":[{"ybCode":"ZCF","name":"门诊诊查费(普通门诊)","payClass":"丙","selfRatio":null,"price":9.0000,"qty":1}]}',
 NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":0,"tradeNo":"SB2026121000147-2207","receiptNo":"YBZ202612102130857037444194305","settlementNo":"SB2026121000147-2207","insuranceType":"2","name":"田银荷","total":9.00,"insurancePay":0.00,"personalAccount":3.60,"cashPay":5.40,"selfPay":9.00,"deductible":300,"accountBalanceAfter":5670.40,"warnMsg":null,"errMsg":null}}',
 NULL, NULL, '2026-12-10 09:41:12'),

(9000002, '1101', '-', 1, 61,
 '{"certno":"340122196201033001"}', NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":0,"errMsg":null,"psn_no":"340122196201033001","psn_name":"田银荷","psn_cert_type":"01","certno":"340122196201033001","gend":"2","brdy":"1962-01-03","insutype":"2","insutype_name":"城镇职工医保","insuplc_admdvs":"430100","insuplc_name":"长沙市","out_area_flag":0,"psn_status":1,"psn_status_name":"正常参保"}}',
 NULL, NULL, '2026-12-10 09:41:10'),

(9000003, '2001', '-', 1, 50,
 '{"certno":"340122196201033001","med_type":"11"}', NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":0,"errMsg":null,"psn_no":"340122196201033001","psn_name":"田银荷","insutype":"2","insuplc_admdvs":"430100","out_area_flag":0,"trtinfo":[{"psn_no":"340122196201033001","trt_chk_type":"11","med_type_name":"普通门诊","fund_pay_type":"310","trt_enjymnt_flag":"1","begndate":"2026-01-01","enddate":"2026-12-31","trt_chk_rslt":null}]}}',
 NULL, NULL, '2026-12-10 09:41:11'),

(9000004, '2301', 'ZY2026121000021-2301', 1, 48,
 '{"tradeNo":"ZY2026121000021-2301","billNo":"ZY2026121000021","encounterType":"2","idCard":"430102198705124512","insuranceNo":"430102198705124512","patientName":"周立群","items":[{"ybCode":"X000000003","name":"氯化钠注射液","payClass":"甲","price":3.2000,"qty":2},{"ybCode":"X000000001","name":"阿莫西林胶囊","payClass":"甲","price":12.5000,"qty":1}]}',
 NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":0,"tradeNo":"ZY2026121000021-2301","totalAmount":19.90,"errMsg":null}}',
 NULL, NULL, '2026-12-10 09:52:33'),

(9000005, '2304', 'ZY2026121000021-2304', 0, 21,
 '{"tradeNo":"ZY2026121000021-2304","billNo":"ZY2026121000021","encounterType":"2","idCard":"430102198705124512","settlementNo":null}',
 NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":1,"tradeNo":"ZY2026121000021-2304","errMsg":"2304 报文缺少结算清单号 settlementNo"}}',
 NULL, '2304 报文缺少结算清单号 settlementNo', '2026-12-10 09:53:02'),

(9000006, '2201', 'MZ2026121000088-2201', 0, 180,
 '{"tradeNo":"MZ2026121000088-2201","encounterType":"1","idCard":"430104199003071236","insuranceNo":"430104199003071236","patientName":"彭思远","deptCode":"0301","doctorCode":"D0231"}',
 NULL,
 '{"code":200,"message":"操作成功","data":{"infcode":1,"errMsg":"医保局返回：个账余额不足"}}',
 NULL, '医保局返回：个账余额不足', '2026-12-10 10:02:47');

COMMIT;

-- 撤销示例流水（只删本文件的 id 段）：
-- DELETE FROM mip_gateway_log WHERE id BETWEEN 9000001 AND 9000006;
