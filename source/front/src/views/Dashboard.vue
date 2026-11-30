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

    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">今日按报文类型分布</span>
        <span class="card-note" style="padding: 0">2201 挂号 / 2301 门诊结算 / 2304 退费 / dayBill 日对账</span>
      </div>
      <div ref="chartRef" style="height: 320px"></div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">最新失败交易</span>
        <el-button link type="primary" size="small" @click="$router.push('/compensation')">去失败核查</el-button>
      </div>
      <el-table :data="stats.recent" stripe empty-text="今日暂无失败交易">
        <el-table-column label="类型" width="190">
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
        <el-table-column label="失败原因" min-width="220" prop="errMsg" show-overflow-tooltip/>
        <el-table-column label="时间" width="160" prop="createdAt"/>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted, onBeforeUnmount } from 'vue'
import request from '@/api/request'
import * as echarts from 'echarts'
import { msgTypeName } from '@/lib/msgTypes'

const stats = reactive({ total: 0, success: 0, fail: 0, successRate: 100, avgCostMs: 0, byType: [], recent: [] })
const chartRef = ref(null)
let chart = null

function renderChart(byType) {
  if (!chartRef.value) return
  if (!chart) chart = echarts.init(chartRef.value)
  const rows = [...byType].sort((a, b) => String(a.msgType).localeCompare(String(b.msgType)))
  chart.setOption({
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (ps) => {
        const r = rows[ps[0].dataIndex]
        return `${msgTypeName(r.msgType)}<br/>${ps.map(p => `${p.marker}${p.seriesName}：${p.value}`).join('<br/>')}`
      }
    },
    legend: { top: 0, itemWidth: 12, itemHeight: 8 },
    grid: { left: 44, right: 20, top: 36, bottom: 52 },
    xAxis: {
      type: 'category',
      data: rows.map(r => r.msgType),
      axisLabel: { rotate: 24, interval: 0, color: '#6E8CA6' },
      axisLine: { lineStyle: { color: '#E4EEF7' } }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: '#6E8CA6' },
      splitLine: { lineStyle: { color: '#EDF3FA' } }
    },
    series: [
      { name: '总调用', type: 'bar', barMaxWidth: 26, data: rows.map(r => r.total), itemStyle: { color: '#1269B5' } },
      { name: '成功', type: 'bar', barMaxWidth: 26, data: rows.map(r => r.success), itemStyle: { color: '#0E9488' } },
      { name: '失败', type: 'bar', barMaxWidth: 26, data: rows.map(r => r.fail), itemStyle: { color: '#C0392B' } }
    ]
  })
}

function onResize() {
  if (chart) chart.resize()
}

onMounted(async () => {
  window.addEventListener('resize', onResize)
  try {
    const res = await request.get('/admin/stats/today')
    Object.assign(stats, res.data)
    renderChart(res.data.byType || [])
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  if (chart) {
    chart.dispose()
    chart = null
  }
})
</script>
