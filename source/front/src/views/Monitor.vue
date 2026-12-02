<template>
  <div class="page">
    <div class="stat-strip">
      <div class="stat-cell">
        <div class="stat-label">今日总调用</div>
        <div class="stat-value">{{ stats.total }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">成功率</div>
        <div class="stat-value">{{ stats.successRate }}<small>%</small></div>
      </div>
      <div class="stat-cell" :class="{ 'is-danger': stats.fail > 0 }">
        <div class="stat-label">失败</div>
        <div class="stat-value">{{ stats.fail }}</div>
      </div>
      <div class="stat-cell">
        <div class="stat-label">平均耗时</div>
        <div class="stat-value">{{ stats.avgCostMs }}<small>ms</small></div>
      </div>
    </div>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">最近调用</span>
        <el-button link type="primary" size="small" @click="goLogs">查看全部流水</el-button>
      </div>
      <div ref="tableHoldRef" class="table-hold">
        <el-table :data="stats.recent" :max-height="tableMaxHeight" stripe>
          <el-table-column label="类型" min-width="190">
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
          <el-table-column label="失败原因" min-width="220" prop="errMsg" show-overflow-tooltip/>
          <el-table-column label="时间" min-width="160" prop="createdAt"/>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button :icon="View" link type="primary" size="small" @click="openBody(row)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </el-card>

    <BodyDialog v-model="bodyVisible" :row="currentRow"/>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { View } from '@element-plus/icons-vue'
import request from '@/api/request'
import { msgTypeName } from '@/lib/msgTypes'
import { useTableMaxHeight } from '@/lib/useTableMaxHeight'
import BodyDialog from '@/components/BodyDialog.vue'

const router = useRouter()
const stats = reactive({ total: 0, success: 0, fail: 0, successRate: 100, avgCostMs: 0, recent: [] })
const { tableHoldRef, tableMaxHeight } = useTableMaxHeight()
const bodyVisible = ref(false)
const currentRow = ref({})

function openBody(row) {
  currentRow.value = row
  bodyVisible.value = true
}

function goLogs() {
  router.push('/logs')
}

onMounted(async () => {
  try {
    const res = await request.get('/admin/stats/today')
    Object.assign(stats, res.data)
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  }
})
</script>
