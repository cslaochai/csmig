<template>
  <div class="page">
    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">上游平台</span>
        <el-tag :type="config.cryptoEnabled ? 'success' : 'info'" size="small">
          {{ config.cryptoMode }}
        </el-tag>
      </div>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="医保局平台地址">{{ config.upstreamUrl || '-' }}</el-descriptions-item>
        <el-descriptions-item label="本机监听">8091 /mig</el-descriptions-item>
        <el-descriptions-item label="连接超时">{{ config.connectTimeoutMs }} ms</el-descriptions-item>
        <el-descriptions-item label="读取超时">{{ config.readTimeoutMs }} ms</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">报文安全</span>
      </div>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="局端段国密">
          <el-tag :type="config.cryptoEnabled ? 'success' : 'info'" size="small">
            {{ config.cryptoEnabled ? '已启用' : '未启用（明文透传）' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="算法">SM2 签名 + SM4 数字信封</el-descriptions-item>
        <el-descriptions-item label="报文时间窗">{{ config.clockSkewSeconds }} 秒（超窗按重放拒绝）</el-descriptions-item>
        <el-descriptions-item label="院内段">HIS ↔ 前置：内网明文，不做报文级国密</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">修改方式</span>
      </div>
      <div class="card-note" style="padding: 0">
        运行参数来自后端 <code>application-dev.yml / application-pro.yml</code> 的 <code>mig.*</code>，
        为只读展示。调整上游地址、超时、国密开关需改配置文件并重启前置机；
        证书与密钥的当前状态在「密钥与证书」页查看，不在页面里改。
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, onMounted } from 'vue'
import request from '@/api/request'

const config = reactive({
  upstreamUrl: '',
  connectTimeoutMs: 0,
  readTimeoutMs: 0,
  cryptoEnabled: false,
  cryptoMode: '',
  clockSkewSeconds: 0
})

onMounted(async () => {
  try {
    const res = await request.get('/admin/config')
    Object.assign(config, res.data)
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  }
})
</script>

<style scoped>
code {
  padding: 1px 4px;
  font-family: Consolas, monospace;
  color: #134B77;
  background: #F2F7FB;
  border: 1px solid #E3ECF5;
  border-radius: 3px;
}
</style>
