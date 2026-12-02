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

    <div class="body-toolbar">
      <span class="body-kind">{{ bodyKind(activeBody) }}</span>
      <div class="body-tools">
        <el-radio-group v-model="mode" size="small">
          <el-radio-button value="pretty">格式化</el-radio-button>
          <el-radio-button value="raw">原文</el-radio-button>
        </el-radio-group>
        <el-button link type="primary" size="small" :icon="DocumentCopy" @click="copyBody">复制</el-button>
      </div>
    </div>

    <el-tabs v-model="tab" class="body-tabs">
      <el-tab-pane label="请求（业务明文）" name="request">
        <div class="body-flag" v-if="cipher(row.requestBody)">该条为密文信封（旧版本落库，未解封）</div>
        <pre class="body-pre" v-html="render(row.requestBody)"></pre>
      </el-tab-pane>
      <el-tab-pane label="响应（业务明文）" name="response">
        <div class="body-flag" v-if="cipher(row.responseBody)">该条为密文信封（旧版本落库，未解封）</div>
        <pre class="body-pre" v-html="render(row.responseBody)"></pre>
      </el-tab-pane>
      <el-tab-pane v-if="row.requestRaw" label="原始请求（信封）" name="requestRaw">
        <pre class="body-pre" v-html="render(row.requestRaw)"></pre>
      </el-tab-pane>
      <el-tab-pane v-if="row.responseRaw" label="原始回执（信封）" name="responseRaw">
        <pre class="body-pre" v-html="render(row.responseRaw)"></pre>
      </el-tab-pane>
    </el-tabs>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { DocumentCopy } from '@element-plus/icons-vue'
import { msgTypeName } from '@/lib/msgTypes'

const visible = defineModel({ type: Boolean, default: false })
const props = defineProps({
  row: { type: Object, default: () => ({}) }
})

const tab = ref('request')
const mode = ref('pretty')

const FIELDS = {
  request: 'requestBody',
  response: 'responseBody',
  requestRaw: 'requestRaw',
  responseRaw: 'responseRaw'
}

const activeBody = computed(() => props.row[FIELDS[tab.value]] || '')

watch(visible, (v) => {
  if (v) {
    tab.value = 'request'
    mode.value = 'pretty'
  }
})

/** 密文信封：旧版本直接落库的 CSSSL 信封，不是业务明文 */
function cipher(body) {
  return !!body && body.includes('CSSSL-SEC-V1') && body.includes('encData')
}

function parseJson(text) {
  if (!text) return null
  const t = String(text).trim()
  if (!t || (t[0] !== '{' && t[0] !== '[')) return null
  try {
    return JSON.parse(t)
  } catch (e) {
    return null
  }
}

function bodyKind(text) {
  if (!text) return '空'
  return parseJson(text) ? 'JSON' : '文本'
}

function pretty(text) {
  const obj = parseJson(text)
  return obj ? JSON.stringify(obj, null, 2) : (text || '（空）')
}

function escapeHtml(text) {
  return String(text)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

/** 简易 JSON 着色：先转义再套色，避免报文内容被当成 HTML 执行 */
function highlight(text) {
  const esc = escapeHtml(text)
  return esc.replace(
    /("(?:\\u[a-zA-Z0-9]{4}|\\[^u]|[^\\"])*"(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d*)?(?:[eE][+-]?\d+)?)/g,
    (m) => {
      let cls = 'j-num'
      if (m.startsWith('"')) cls = m.endsWith(':') ? 'j-key' : 'j-str'
      else if (m === 'true' || m === 'false') cls = 'j-bool'
      else if (m === 'null') cls = 'j-null'
      return `<span class="${cls}">${m}</span>`
    }
  )
}

function render(text) {
  if (!text) return '（空）'
  return mode.value === 'pretty' ? highlight(pretty(text)) : escapeHtml(text)
}

async function copyBody() {
  const text = activeBody.value
  if (!text) return
  const value = mode.value === 'pretty' ? pretty(text) : text
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制')
  } catch (e) {
    const ta = document.createElement('textarea')
    ta.value = value
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
    ElMessage.success('已复制')
  }
}
</script>

<style scoped>
.body-meta {
  margin-bottom: 14px;
}

.body-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.body-kind {
  padding: 1px 8px;
  font-size: 12px;
  color: #10517F;
  background: #EAF3FB;
  border-radius: 4px;
}

.body-tools {
  display: flex;
  align-items: center;
  gap: 12px;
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

.body-pre :deep(.j-key) {
  color: #10517F;
  font-weight: 600;
}

.body-pre :deep(.j-str) {
  color: #2E7D32;
}

.body-pre :deep(.j-num) {
  color: #B26A00;
}

.body-pre :deep(.j-bool) {
  color: #7B1FA2;
}

.body-pre :deep(.j-null) {
  color: #8A94A6;
}
</style>
