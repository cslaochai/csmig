<template>
  <div class="page page-fill">
    <div class="stat-strip">
      <div class="stat-cell">
        <div class="stat-label">今日总调用</div>
        <div class="stat-value">{{ stats.todayTotal }}</div>
      </div>
      <div class="stat-cell" :class="{ 'is-danger': stats.todayFail > 0 }">
        <div class="stat-label">今日失败</div>
        <div class="stat-value">{{ stats.todayFail }}</div>
      </div>
      <div class="stat-cell" :class="{ 'is-danger': stats.failRate > 0 }">
        <div class="stat-label">失败率</div>
        <div class="stat-value">{{ stats.failRate }}<small>%</small></div>
      </div>
    </div>

    <el-alert v-if="stats.certAlerts && stats.certAlerts.length" type="warning" show-icon :closable="false"
              :title="certAlertText()" style="margin-bottom: 12px" />

    <div class="chart-grid">
      <el-card shadow="never">
        <div class="card-head"><span class="card-head-title">今日失败按报文类型分布</span></div>
        <div ref="byTypeRef" style="height: 200px"></div>
      </el-card>
      <el-card shadow="never">
        <div class="card-head"><span class="card-head-title">最近 24 小时失败趋势</span></div>
        <div ref="hourlyRef" style="height: 200px"></div>
      </el-card>
    </div>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">最近失败交易</span>
        <el-button link type="primary" size="small" @click="$router.push('/compensation')">去失败核查</el-button>
      </div>
      <div class="table-flex">
        <el-table :data="stats.recent" stripe height="100%">
          <el-table-column label="类型" width="190">
            <template #default="{ row }">{{ msgTypeName(row.msgType) }}</template>
          </el-table-column>
          <el-table-column label="交易号" min-width="180" prop="tradeNo" show-overflow-tooltip/>
          <el-table-column label="耗时" width="90" align="right">
            <template #default="{ row }">{{ row.costMs }} ms</template>
          </el-table-column>
          <el-table-column label="失败原因" min-width="240" prop="errMsg" show-overflow-tooltip/>
          <el-table-column label="时间" width="160" prop="createdAt"/>
        </el-table>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">告警规则</span>
        <el-button type="primary" size="small" @click="openCreate">新增规则</el-button>
      </div>
      <div class="table-flex">
        <el-table :data="rules" stripe height="100%" empty-text="暂无规则">
          <el-table-column label="规则类型" width="140">
            <template #default="{ row }">{{ ruleTypeName(row.ruleType) }}</template>
          </el-table-column>
          <el-table-column label="阈值" width="160">
            <template #default="{ row }">{{ ruleTypeUnit(row.ruleType) }} {{ row.threshold }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-switch :model-value="row.enabled === 1" size="small" @change="v => toggle(row, v)"/>
            </template>
          </el-table-column>
          <el-table-column label="说明" min-width="220" prop="remark" show-overflow-tooltip/>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="removeRule(row)">删除</el-button>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="160" prop="createdAt"/>
        </el-table>
      </div>
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.id ? '编辑告警规则' : '新增告警规则'" width="480px">
      <el-form :model="dialog.form" label-width="90px">
        <el-form-item label="规则类型" required>
          <el-select v-model="dialog.form.ruleType" style="width: 100%">
            <el-option v-for="(n, t) in RULE_TYPES" :key="t" :label="n" :value="t"/>
          </el-select>
        </el-form-item>
        <el-form-item :label="RULE_UNITS[dialog.form.ruleType] || '阈值'" required>
          <el-input-number v-model="dialog.form.threshold" :min="0" :precision="2" :step="1" style="width: 160px"/>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="dialog.form.remark" maxlength="200" placeholder="可选"/>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="dialog.form.enabled" :active-value="1" :inactive-value="0"/>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.loading" @click="saveRule">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount } from 'vue'
import request from '@/api/request'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as echarts from 'echarts'
import { msgTypeName } from '@/lib/msgTypes'

const RULE_TYPES = { FAIL_RATE: '失败率', FAIL_COUNT: '失败笔数', AVG_COST: '平均耗时' }
const RULE_UNITS = { FAIL_RATE: '阈值（%）', FAIL_COUNT: '阈值（笔）', AVG_COST: '阈值（ms）' }
const ruleTypeName = t => RULE_TYPES[t] || t
const ruleTypeUnit = t => RULE_UNITS[t] || '阈值'

const stats = reactive({ todayTotal: 0, todayFail: 0, failRate: 0, byType: [], hourly: [], recent: [], certAlerts: [] })
const certAlertText = () => '证书到期提醒：' + stats.certAlerts
  .map(c => `${c.name} ${c.statusText}（到期 ${c.validTo}）`).join('；')
const rules = ref([])
const byTypeRef = ref(null)
const hourlyRef = ref(null)
let byTypeChart = null
let hourlyChart = null

const dialog = reactive({
  visible: false, loading: false, id: null,
  form: { ruleType: 'FAIL_RATE', threshold: 10, enabled: 1, remark: '' }
})

function renderCharts() {
  if (byTypeRef.value && !byTypeChart) byTypeChart = echarts.init(byTypeRef.value)
  if (hourlyRef.value && !hourlyChart) hourlyChart = echarts.init(hourlyRef.value)
  if (byTypeChart) {
    const rows = stats.byType
    byTypeChart.setOption({
      tooltip: {
        trigger: 'axis', axisPointer: { type: 'shadow' },
        formatter: (ps) => `${msgTypeName(rows[ps[0].dataIndex].msgType)}<br/>${ps[0].marker}失败：${ps[0].value}`
      },
      grid: { left: 40, right: 16, top: 16, bottom: 50 },
      xAxis: {
        type: 'category', data: rows.map(t => t.msgType),
        axisLabel: { rotate: 24, interval: 0, color: '#6E8CA6' },
        axisLine: { lineStyle: { color: '#E4EEF7' } }
      },
      yAxis: {
        type: 'value', minInterval: 1,
        axisLabel: { color: '#6E8CA6' },
        splitLine: { lineStyle: { color: '#EDF3FA' } }
      },
      series: [{ name: '失败', type: 'bar', barMaxWidth: 26, data: rows.map(t => t.cnt), itemStyle: { color: '#C0392B' } }]
    })
  }
  if (hourlyChart) {
    const hourMap = new Map(stats.hourly.map(h => [h.hour, h.cnt]))
    const hours = Array.from({ length: 24 }, (_, i) => String(i).padStart(2, '0'))
    hourlyChart.setOption({
      tooltip: { trigger: 'axis', formatter: (ps) => `${ps[0].axisValue}:00<br/>${ps[0].marker}失败：${ps[0].value}` },
      grid: { left: 40, right: 16, top: 16, bottom: 28 },
      xAxis: {
        type: 'category', data: hours, axisLabel: { interval: 2, color: '#6E8CA6' },
        axisLine: { lineStyle: { color: '#E4EEF7' } }
      },
      yAxis: {
        type: 'value', minInterval: 1,
        axisLabel: { color: '#6E8CA6' },
        splitLine: { lineStyle: { color: '#EDF3FA' } }
      },
      series: [{
        name: '失败', type: 'line', data: hours.map(h => hourMap.get(h) || 0),
        itemStyle: { color: '#C0392B' },
        lineStyle: { color: '#C0392B', width: 2 },
        areaStyle: { color: 'rgba(192,57,43,.10)' }
      }]
    })
  }
}

function onResize() {
  if (byTypeChart) byTypeChart.resize()
  if (hourlyChart) hourlyChart.resize()
}

async function loadStats() {
  const res = await request.get('/admin/alerts/summary')
  Object.assign(stats, res.data)
  renderCharts()
}

async function loadRules() {
  const res = await request.get('/admin/alerts/rules')
  rules.value = res.data || []
}

function openCreate() {
  dialog.id = null
  dialog.form = { ruleType: 'FAIL_RATE', threshold: 10, enabled: 1, remark: '' }
  dialog.visible = true
}

function openEdit(row) {
  dialog.id = row.id
  dialog.form = { ruleType: row.ruleType, threshold: Number(row.threshold), enabled: row.enabled, remark: row.remark }
  dialog.visible = true
}

async function saveRule() {
  dialog.loading = true
  try {
    if (dialog.id) {
      await request.put(`/admin/alerts/rules/${dialog.id}`, dialog.form)
    } else {
      await request.post('/admin/alerts/rules', dialog.form)
    }
    ElMessage.success('已保存')
    dialog.visible = false
    loadRules()
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    dialog.loading = false
  }
}

async function toggle(row, v) {
  await request.put(`/admin/alerts/rules/${row.id}`, {
    ruleType: row.ruleType, threshold: Number(row.threshold), enabled: v ? 1 : 0, remark: row.remark
  })
  row.enabled = v ? 1 : 0
  ElMessage.success(v ? '已启用' : '已停用')
}

async function removeRule(row) {
  await ElMessageBox.confirm(`确认删除规则「${ruleTypeName(row.ruleType)}」？`, '删除', { type: 'warning' })
  await request.delete(`/admin/alerts/rules/${row.id}`)
  ElMessage.success('已删除')
  loadRules()
}

onMounted(() => {
  window.addEventListener('resize', onResize)
  loadStats()
  loadRules()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  if (byTypeChart) {
    byTypeChart.dispose()
    byTypeChart = null
  }
  if (hourlyChart) {
    hourlyChart.dispose()
    hourlyChart = null
  }
})
</script>

<style scoped>
.chart-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  flex: 0 0 auto;
}

@media (max-width: 1100px) {
  .chart-grid {
    grid-template-columns: 1fr;
  }
}
</style>
