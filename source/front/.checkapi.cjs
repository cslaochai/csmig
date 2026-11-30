const { sm2 } = require('sm-crypto')

const BASE = 'http://localhost:8091/mig'

async function json(url, opts) {
  const r = await fetch(url, opts)
  const t = await r.text()
  try { return JSON.parse(t) } catch (e) { return t }
}

async function main() {
  const pk = await json(BASE + '/auth/publicKey')
  if (!pk.data || !pk.data.publicKey) {
    console.log('publicKey failed', JSON.stringify(pk))
    return
  }
  const enc = sm2.doEncrypt('123456', pk.data.publicKey, 1)
  const login = await json(BASE + '/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: enc })
  })
  console.log('login:', login.code, login.message || '')
  if (login.code !== 200) return
  const h = { Authorization: 'Bearer ' + login.data.token }

  const cfg = await json(BASE + '/admin/config', { headers: h })
  console.log('config:', JSON.stringify(cfg.data))

  const certs = await json(BASE + '/admin/crypto/certs', { headers: h })
  console.log('certs:', JSON.stringify(certs.data, null, 1))

  // 明文 2201 走一遍，验证局端段数字信封（公钥解析）是否已通
  const test = await json(BASE + '/gateway/2201', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ tradeNo: 'CHK' + Date.now(), patientName: '张三' })
  })
  console.log('forward2201:', JSON.stringify(test).slice(0, 400))

  const logs = await json(BASE + '/admin/logs/page?pageNum=1&pageSize=3', { headers: h })
  for (const row of (logs.data.records || [])) {
    console.log('----', row.msgType, row.success, (row.requestBody || '').slice(0, 120))
  }
}

main().catch(e => console.error(e))
