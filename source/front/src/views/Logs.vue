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
          <el-form-item label="结果">
            <el-select v-model="query.success" clearable placeholder="全部" style="width: 110px">
              <el-option label="成功" :value="1"/>
              <el-option label="失败" :value="0"/>
            </el-select>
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
          <el-button :icon="Refresh" @click="load(pagination.pageNum)">刷新</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div ref="tableHoldRef" class="table-hold">
        <el-table v-loading="loading" :data="list" :max-height="tableMaxHeight" stripe>
          <el-table-column label="类型" min-width="170">
            <template #default="{ row }">{{ msgTypeName(row.msgType) }}</template>
          </el-table-column>
          <el-table-column label="交易号" min-width="180" prop="tradeNo" show-overflow-tooltip/>
          <el-table-column label="结果" width="80">
            <template #default="{ row }">
              <el-tag :type="row.success === 1 ? 'success' : 'danger'" size="small">
                {{ row.success === 1 ? '成功' : '失败' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="90" align="right">
            <template #default="{ row }">{{ row.costMs }} ms</template>
          </el-table-column>
          <el-table-column label="失败原因" min-width="240" prop="errMsg" show-overflow-tooltip/>
          <el-table-column label="时间" min-width="160" prop="createdAt"/>
          <el-table-column label="操作" width="140" fixed="right">
            <template #default="{ row }">
              <el-button :icon="View" link type="primary" size="small" @click="openBody(row)">详情</el-button>
              <template v-if="row.success === 0">
                <el-tooltip v-if="isSensitiveResend(row.msgType)" content="资金类交易需回 HIS 结算台账核查，禁止前置机直接重发" placement="top">
                  <span><el-button :icon="RefreshRight" link type="info" size="small" disabled>重发</el-button></span>
                </el-tooltip>
                <el-button v-else :icon="RefreshRight" link type="primary" size="small"
                           :loading="resendingId === row.id" @click="resend(row)">重发</el-button>
              </template>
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
const list = ref([])
const pagination = reactive({ pageNum: 1, pageSize: 10, total: 0 })
const query = reactive({ msgType: '', tradeNo: '', success: '', date: '' })
const { tableHoldRef, footerRef, tableMaxHeight } = useTableMaxHeight()

const bodyVisible = ref(false)
const currentRow = ref({})
const resendingId = ref(null)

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

async function load(pageNum = 1) {
  loading.value = true
  pagination.pageNum = pageNum
  try {
    const params = { pageNum, pageSize: pagination.pageSize }
    if (query.msgType) params.msgType = query.msgType
    if (query.tradeNo) params.tradeNo = query.tradeNo
    if (query.success !== '') params.success = query.success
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
  query.success = ''
  query.date = ''
  load(1)
}

function openBody(row) {
  currentRow.value = row
  bodyVisible.value = true
}

onMounted(() => load(1))
</script>
