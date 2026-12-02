<template>
  <div class="page">
    <div class="stat-strip">
      <div class="stat-cell">
        <div class="stat-label">总笔数</div>
        <div class="stat-value">{{ summary.total }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">成功</div>
        <div class="stat-value">{{ summary.success }}</div>
      </div>
      <div class="stat-cell" :class="{ 'is-danger': summary.fail > 0 }">
        <div class="stat-label">失败</div>
        <div class="stat-value">{{ summary.fail }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">成功率</div>
        <div class="stat-value">{{ summary.successRate }}<small>%</small></div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">平均耗时</div>
        <div class="stat-value">{{ summary.avgCostMs }}<small>ms</small></div>
      </div>
    </div>

    <el-card shadow="never">
      <div class="filter-toolbar" style="padding: 0">
        <el-form inline>
          <el-form-item label="对账日期">
            <el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" style="width: 150px"
                            @change="loadSummary"/>
          </el-form-item>
          <el-form-item label="报文类型">
            <el-select v-model="exportMsgType" clearable filterable placeholder="全部" style="width: 190px">
              <el-option v-for="(name, code) in MSG_TYPES" :key="code" :label="code + ' ' + name" :value="code"/>
            </el-select>
          </el-form-item>
          <el-form-item label="范围">
            <el-select v-model="failOnly" style="width: 130px">
              <el-option label="全部交易" :value="false"/>
              <el-option label="仅失败" :value="true"/>
            </el-select>
          </el-form-item>
        </el-form>
        <div class="toolbar-actions">
          <el-button type="primary" :loading="exporting" @click="exportCsv">导出 CSV</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">当日按报文类型分布</span>
      </div>
      <div ref="tableHoldRef" class="table-hold">
        <el-table :data="typeRows" :max-height="tableMaxHeight" stripe empty-text="当日暂无交易">
          <el-table-column label="报文类型" min-width="200">
            <template #default="{ row }">{{ msgTypeName(row.msgType) }}</template>
          </el-table-column>
          <el-table-column label="笔数" min-width="120" prop="total"/>
          <el-table-column label="成功" min-width="120" prop="success"/>
          <el-table-column label="失败" min-width="120" prop="fail"/>
          <el-table-column label="成功率" min-width="120">
            <template #default="{ row }">
              <el-tag :type="row.rate >= 99 ? 'success' : row.rate >= 95 ? 'warning' : 'danger'" size="small">
                {{ row.rate }}%
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import request from '@/api/request'
import { ElMessage } from 'element-plus'
import { msgTypeName, MSG_TYPES } from '@/lib/msgTypes'
import { useTableMaxHeight } from '@/lib/useTableMaxHeight'

const date = ref(new Date().toISOString().slice(0, 10))
const exportMsgType = ref('')
const failOnly = ref(false)
const exporting = ref(false)
const { tableHoldRef, tableMaxHeight } = useTableMaxHeight()
const summary = reactive({ total: 0, success: 0, fail: 0, successRate: 100, avgCostMs: 0, byType: [] })

const typeRows = computed(() => (summary.byType || []).map(item => ({
  msgType: item.msgType,
  total: item.total,
  success: item.success,
  fail: item.fail,
  rate: item.total === 0 ? 100 : Math.round(item.success * 1000.0 / item.total) / 10
})))

async function loadSummary() {
  try {
    const res = await request.get('/admin/recon/summary', { params: { date: date.value } })
    Object.assign(summary, res.data)
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  }
}

async function exportCsv() {
  if (!date.value) {
    ElMessage.warning('请选择对账日期')
    return
  }
  exporting.value = true
  try {
    const params = { date: date.value }
    if (exportMsgType.value) params.msgType = exportMsgType.value
    if (failOnly.value) params.failOnly = true
    const blob = await request.get('/admin/recon/export', { params, responseType: 'blob' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `recon-${date.value}${exportMsgType.value ? '-' + exportMsgType.value : ''}${failOnly.value ? '-fail' : ''}.csv`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error('导出失败：' + (e.message || '请稍后重试'))
  } finally {
    exporting.value = false
  }
}

onMounted(loadSummary)
</script>
