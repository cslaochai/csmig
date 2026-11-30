<template>
  <div class="page">
    <div class="stat-strip">
      <div class="stat-cell">
        <div class="stat-label">局端段国密</div>
        <div class="stat-value">
          <el-tag :type="status.enabled ? 'success' : 'info'" size="small">
            {{ status.enabled ? '已启用' : '未启用' }}
          </el-tag>
        </div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">运行模式</div>
        <div class="stat-value" style="font-size: 15px">{{ status.mode || '-' }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">证书</div>
        <div class="stat-value" style="font-size: 15px">
          {{ certs.length }} 张
          <small v-if="expiringCount">其中 {{ expiringCount }} 张需关注</small>
        </div>
      </div>
    </div>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">证书与密钥台账</span>
        <el-button link type="primary" size="small" @click="load">刷新</el-button>
      </div>
      <el-table v-loading="loading" :data="certs" stripe>
        <el-table-column label="名称" width="190" prop="name" show-overflow-tooltip/>
        <el-table-column label="用途" min-width="230" prop="purpose" show-overflow-tooltip/>
        <el-table-column label="状态" width="160">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ row.statusText }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="主体" min-width="220" prop="subject" show-overflow-tooltip/>
        <el-table-column label="序列号" width="150" prop="serial" show-overflow-tooltip/>
        <el-table-column label="算法" width="130" prop="algorithm"/>
        <el-table-column label="到期时间" width="150" prop="validTo"/>
        <el-table-column label="来源" min-width="200" prop="source" show-overflow-tooltip/>
      </el-table>
    </el-card>

    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">这套证书是干什么的</span>
      </div>
      <ul class="cert-explain">
        <li><b>院方签名证书（csmig）</b>：证明报文确实是本院发的，局端验签用；私钥只在服务端文件里，不进页面。</li>
        <li><b>医保局公钥（csmis）</b>：每次转发随机生成一把 SM4 会话密钥，用这把公钥加密后放进信封（keyEnc），局端用自己的私钥解。</li>
        <li><b>CSSSL 子 CA / 根 CA</b>：验证对端证书是不是真的（证书链逐级校验到根），防止有人伪造医院或局端身份。</li>
        <li><b>SM4 会话密钥</b>：加密报文正文，一次一密，不落库、不下发页面。</li>
      </ul>
      <div class="card-note" style="padding-left: 0">
        国密开关与私钥路径在配置文件（<code>mig.crypto</code>）。证书到期前 30 天会在这里标黄；过期后局端会拒收，
        需要换发证书后重启前置机。
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import request from '@/api/request'

const loading = ref(false)
const status = ref({ enabled: false, algo: '', mode: '', note: '' })
const certs = ref([])

const expiringCount = computed(() =>
    certs.value.filter(c => c.status === 'EXPIRING' || c.status === 'EXPIRED' || c.status === 'ERROR').length)

function statusType(s) {
  if (s === 'VALID') return 'success'
  if (s === 'EXPIRING') return 'warning'
  if (s === 'EXPIRED' || s === 'ERROR') return 'danger'
  return 'info'
}

async function load() {
  loading.value = true
  try {
    const [s, c] = await Promise.all([
      request.get('/admin/crypto/status'),
      request.get('/admin/crypto/certs')
    ])
    Object.assign(status.value, s.data)
    certs.value = c.data || []
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.cert-explain {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.9;
  color: #33546E;
}

.cert-explain li {
  margin-bottom: 4px;
}

.cert-explain b {
  color: #134B77;
}

code {
  padding: 1px 4px;
  font-family: Consolas, monospace;
  color: #134B77;
  background: #F2F7FB;
  border: 1px solid #E3ECF5;
  border-radius: 3px;
}
</style>
