// 医保报文类型说明字典（对齐国家医保定点医药机构接口规范）
export const MSG_TYPES = {
  '2201': '门诊挂号',
  '2202': '门诊挂号撤销',
  '2203': '门诊就诊信息上传',
  '2204': '门诊处方上传',
  '2205': '门诊费用明细撤销',
  '2206': '门诊预结算',
  '2207': '门诊结算',
  '2208': '门诊结算撤销',
  '2101': '药店购药',
  '2103': '药店结算撤销',
  '2301': '门诊费用明细信息',
  '2304': '门诊退费',
  'dayBill': '日对账',
  'personQuery': '参保人查询',
  'insurePersonQuery': '参保人核验',
  '1301': '药品目录下载',
  '1302': '诊疗项目目录下载',
  '1303': '医用耗材目录下载'
}

export function msgTypeName(t) {
  if (!t) return ''
  const name = MSG_TYPES[t]
  return name ? t + ' ' + name : t
}

// 资金类交易：正式结算 / 退费 / 撤销 / 冲正。结果未知时不能在前置机直接重发原报文，
// 须回 HIS 结算台账查原单状态，已入账先走冲正/撤销，确认未入账才可重新结算。
export const SENSITIVE_RESEND_TYPES = ['2301', '2207', '2102', '2304', '2208', '2103', '2305']

export function isSensitiveResend(t) {
  return SENSITIVE_RESEND_TYPES.includes(t)
}
