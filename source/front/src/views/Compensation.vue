<template>
  <div class="page">
    <el-card class="query-card" shadow="never">
      <div class="filter-toolbar">
        <el-form :model="query" inline>
          <el-form-item label="报文类型">
            <el-select v-model="query.msgType" clearable filterable placeholder="全部" style="width: 180px">
              <el-option v-for="(name, code) in MSG_TYPES" :key="code" :label="code + ' ' + name" :value="code"/>
            </el-select>
          </el-form-item>
          <el-form-item label="交易号">
            <el-input v-model="query.tradeNo" clearable placeholder="HIS 单号 / 流水号" style="width: 200px"
                      @keyup.enter="search"/>
          </el-form-item>
          <el-form-item label="日期">
            <el-date-picker v-model="query.date" type="date" value-format="YYYY-MM-DD" style="width: 150px"/>
          </el-form-item>
          <el-form-item>
            <el-button :icon="Search" type="primary" @click="search">查询</el-button>
            <el-button :icon="Refresh" @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="toolbar-actions">
          <el-button :loading="batchLoading" :disabled="!selected.length" type="primary" @click="batchResend">
            批量重发{{ selected.length ? `（${selected.length}）` : '' }}
          </el-button>
          <el-button :loading="exporting" @click="exportFailList">导出失败清单</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div ref="tableHoldRef" class="table-hold">
        <el-table ref="tableRef" v-loading="loading" :data="list" :max-height="tableMaxHeight" stripe @selection-change="onSelectionChange">
          <el-table-column type="selection" width="44" :selectable="row => !isSensitiveResend(row.msgType)"/>
          <el-table-column label="类型" min-width="170">
            <template #default="{ row }">{{ msgTypeName(row.msgType) }}</template>
          </el-table-column>
          <el-table-column label="交易号" min-width="180" prop="tradeNo" show-overflow-tooltip/>
          <el-table-column label="结果" width="80">
            <template #default="{ row }">
              <el-tag type="danger" size="small">失败</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="90" align="right">
            <template #default="{ row }">{{ row.costMs }} ms</template>
          </el-table-column>
          <el-table-column label="失败原因" min-width="240" prop="errMsg" show-overflow-tooltip/>
          <el-table-column label="时间" min-width="160" prop="createdAt"/>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button :icon="View" link type="primary" size="small" @click="openBody(row)">详情</el-button>
              <el-tooltip v-if="isSensitiveResend(row.msgType)" content="资金类交易需回 HIS 结算台账核查，禁止前置机直接重发" placement="top">
                <span><el-button :icon="RefreshRight" link type="info" size="small" disabled>重发</el-button></span>
              </el-tooltip>
              <el-button v-else :icon="RefreshRight" link type="primary" size="small"
                         :loading="resendingId === row.id" @click="resend(row)">重发</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div ref="footerRef" class="list-footer">
        <el-pagination
            v-model:current-page="pagination.pageNum"
            v-model:page-size="pagination.pageSize"
            :page-sizes="[10, 20, 50, 100]"
            :total="pagination.total"
            layout="total, sizes, prev, pager, next, jumper"
            @size-change="load(1)"
            @current-change="load"
        />
      </div>
    </el-card>

    <BodyDialog v-model="bodyVisible" :row="currentRow"/>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { Refresh, RefreshRight, Search, View } from '@element-plus/icons-vue'
import request from '@/api/request'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MSG_TYPES, msgTypeName, isSensitiveResend } from '@/lib/msgTypes'
import { useTableMaxHeight } from '@/lib/useTableMaxHeight'
import BodyDialog from '@/components/BodyDialog.vue'

const loading = ref(false)
const exporting = ref(false)
const batchLoading = ref(false)
const resendingId = ref(null)
const selected = ref([])
const tableRef = ref(null)
const list = ref([])
const pagination = reactive({ pageNum: 1, pageSize: 10, total: 0 })
const query = reactive({ msgType: '', tradeNo: '', date: '' })
const { tableHoldRef, footerRef, tableMaxHeight } = useTableMaxHeight()
const bodyVisible = ref(false)
const currentRow = ref({})

async function load(pageNum = 1) {
  loading.value = true
  pagination.pageNum = pageNum
  try {
    const params = { pageNum, pageSize: pagination.pageSize, success: 0 }
    if (query.msgType) params.msgType = query.msgType
    if (query.tradeNo) params.tradeNo = query.tradeNo
    if (query.date) params.date = query.date
    const res = await request.get('/admin/logs/page', { params })
    list.value = res.data.records || []
    pagination.total = res.data.total || 0
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  } finally {
    loading.value = false
  }
}

function search() {
  load(1)
}

function reset() {
  query.msgType = ''
  query.tradeNo = ''
  query.date = ''
  load(1)
}

function openBody(row) {
  currentRow.value = row
  bodyVisible.value = true
}

function onSelectionChange(rows) {
  selected.value = rows
}

async function resend(row) {
  try {
    await ElMessageBox.confirm(`确认重发这笔失败交易（${row.tradeNo || '-'}）？`, '重发确认', { type: 'warning' })
  } catch {
    return
  }
  resendingId.value = row.id
  try {
    const res = await request.post(`/admin/logs/${row.id}/resend`)
    const text = res.message || '重发成功'
    ElMessage({ type: text.startsWith('重发失败') ? 'error' : 'success', message: text })
    load(pagination.pageNum)
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  } finally {
    resendingId.value = null
  }
}

async function batchResend() {
  const ids = selected.value.map(r => r.id)
  if (!ids.length) return
  try {
    await ElMessageBox.confirm(`确认批量重发选中的 ${ids.length} 笔失败交易？`, '批量重发', { type: 'warning' })
  } catch {
    return
  }
  batchLoading.value = true
  try {
    const res = await request.post('/admin/logs/batch-resend', { ids })
    const d = res.data || {}
    if (d.fail > 0) {
      const detail = (d.results || []).filter(i => !i.ok)
        .map(i => `${i.tradeNo || i.msgType || i.id} ${i.msg || '失败'}`).join('；')
      ElMessage.error(`成功 ${d.ok} 笔，失败 ${d.fail} 笔：${detail}`)
    } else {
      ElMessage.success(`批量重发完成：成功 ${d.ok} 笔`)
    }
    load(pagination.pageNum)
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  } finally {
    batchLoading.value = false
  }
}

async function exportFailList() {
  exporting.value = true
  try {
    const date = query.date || new Date().toISOString().slice(0, 10)
    const params = { date, failOnly: true }
    if (query.msgType) params.msgType = query.msgType
    const blob = await request.get('/admin/recon/export', { params, responseType: 'blob' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `fail-${date}${query.msgType ? '-' + query.msgType : ''}.csv`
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

onMounted(() => load(1))
</script>
