<template>
  <div class="page">
    <el-card shadow="never">
      <div class="card-head">
        <span class="card-head-title">近 {{ days }} 日交易趋势（按报文类型）</span>
        <el-radio-group v-model="days" size="small" @change="load">
          <el-radio-button :value="7">7 日</el-radio-button>
          <el-radio-button :value="14">14 日</el-radio-button>
          <el-radio-button :value="30">30 日</el-radio-button>
        </el-radio-group>
      </div>
      <div ref="chartRef" style="height: 280px"></div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="card-head" style="padding: 14px 16px 0">
        <span class="card-head-title">今日按报文类型汇总</span>
        <el-button link type="primary" size="small" @click="$router.push('/recon')">去对账报表</el-button>
      </div>
      <div ref="tableHoldRef" class="table-hold">
        <el-table :data="todayRows" :max-height="tableMaxHeight" stripe empty-text="今日暂无交易">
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
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import request from '@/api/request'
import * as echarts from 'echarts'
import { msgTypeName } from '@/lib/msgTypes'
import { useTableMaxHeight } from '@/lib/useTableMaxHeight'

const days = ref(7)
const rows = ref([])
const { tableHoldRef, tableMaxHeight } = useTableMaxHeight()
const chartRef = ref(null)
let chart = null

const today = new Date().toISOString().slice(0, 10)
const todayRows = computed(() => {
  const map = new Map()
  rows.value.filter(r => r.day === today).forEach(r => {
    const g = map.get(r.msgType) || { msgType: r.msgType, total: 0, success: 0, fail: 0 }
    g.total += Number(r.total)
    g.success += Number(r.success)
    g.fail += Number(r.fail)
    map.set(r.msgType, g)
  })
  return [...map.values()].map(g => ({
    ...g, rate: g.total === 0 ? 100 : Math.round(g.success * 1000.0 / g.total) / 10
  }))
})

function renderChart() {
  if (!chartRef.value) return
  if (!chart) chart = echarts.init(chartRef.value)
  const dates = [...new Set(rows.value.map(r => r.day))].sort()
  const types = [...new Set(dates.flatMap(d => rows.value.filter(r => r.day === d).map(r => r.msgType)))]
  const totalMap = new Map(rows.value.map(r => [r.day + '|' + r.msgType, Number(r.total)]))
  chart.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { top: 0, type: 'scroll', itemWidth: 12, itemHeight: 8, data: types.map(msgTypeName) },
    grid: { left: 48, right: 20, top: 40, bottom: 28 },
    xAxis: {
      type: 'category', data: dates,
      axisLabel: { color: '#6E8CA6' },
      axisLine: { lineStyle: { color: '#E4EEF7' } }
    },
    yAxis: {
      type: 'value', minInterval: 1,
      axisLabel: { color: '#6E8CA6' },
      splitLine: { lineStyle: { color: '#EDF3FA' } }
    },
    series: types.map(t => ({
      name: msgTypeName(t), type: 'bar', stack: 'total', barMaxWidth: 30,
      data: dates.map(d => totalMap.get(d + '|' + t) || 0)
    }))
  })
}

function onResize() {
  if (chart) chart.resize()
}

async function load() {
  try {
    const res = await request.get('/admin/summary/daily', { params: { days: days.value } })
    rows.value = res.data.rows || []
    renderChart()
  } catch (e) {
    /* 错误已由拦截器统一提示 */
  }
}

onMounted(() => {
  window.addEventListener('resize', onResize)
  load()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
  if (chart) {
    chart.dispose()
    chart = null
  }
})
</script>
