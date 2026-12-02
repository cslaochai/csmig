<template>
  <el-dialog
    v-model="visible"
    title="报文详情"
    width="880px"
    top="6vh"
    append-to-body
    destroy-on-close
    class="body-dialog"
  >
    <el-descriptions :column="2" border size="small" class="body-meta">
      <el-descriptions-item label="报文类型">{{ msgTypeName(row.msgType) }}</el-descriptions-item>
      <el-descriptions-item label="交易号">{{ row.tradeNo || '-' }}</el-descriptions-item>
      <el-descriptions-item label="处理结果">
        <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">
          {{ row.success === 1 ? '成功' : '失败' }}
        </el-tag>
      </el-descriptions-item>
      <el-descriptions-item label="耗时">{{ row.costMs }} ms</el-descriptions-item>
      <el-descriptions-item label="时间">{{ row.createdAt }}</el-descriptions-item>
      <el-descriptions-item label="失败原因">{{ row.errMsg || '-' }}</el-descriptions-item>
    </el-descriptions>

    <el-tabs v-model="tab" class="body-tabs">
      <el-tab-pane label="请求（业务明文）" name="request">
        <div class="body-flag" v-if="cipher(row.requestBody)">该条为密文信封（旧版本落库，未解封）</div>
        <pre class="body-pre">{{ row.requestBody || '（空）' }}</pre>
      </el-tab-pane>
      <el-tab-pane label="响应（业务明文）" name="response">
        <div class="body-flag" v-if="cipher(row.responseBody)">该条为密文信封（旧版本落库，未解封）</div>
        <pre class="body-pre">{{ row.responseBody || '（空）' }}</pre>
      </el-tab-pane>
      <el-tab-pane v-if="row.requestRaw" label="原始请求（信封）" name="requestRaw">
        <pre class="body-pre">{{ row.requestRaw }}</pre>
      </el-tab-pane>
      <el-tab-pane v-if="row.responseRaw" label="原始回执（信封）" name="responseRaw">
        <pre class="body-pre">{{ row.responseRaw }}</pre>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, watch } from 'vue'
import { msgTypeName } from '@/lib/msgTypes'

const visible = defineModel({ type: Boolean, default: false })
defineProps({
  row: { type: Object, default: () => ({}) }
})

const tab = ref('request')
watch(visible, (v) => {
  if (v) tab.value = 'request'
})

/** 密文信封：旧版本直接落库的 CSSSL 信封，不是业务明文 */
function cipher(body) {
  return !!body && body.includes('CSSSL-SEC-V1') && body.includes('encData')
}
</script>

<style scoped>
.body-meta {
  margin-bottom: 14px;
}

.body-tabs :deep(.el-tabs__header) {
  margin-bottom: 10px;
}

.body-flag {
  margin-bottom: 8px;
  padding: 6px 10px;
  font-size: 12px;
  color: #A16A00;
  background: #FDF6EC;
  border: 1px solid #FAE2BE;
  border-radius: 4px;
}

.body-pre {
  margin: 0;
  padding: 12px 14px;
  max-height: 46vh;
  overflow: auto;
  font-family: Consolas, 'Courier New', monospace;
  font-size: 12px;
  line-height: 1.6;
  color: #33546E;
  background: #FAFCFE;
  border: 1px solid #E3ECF5;
  border-radius: 4px;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
