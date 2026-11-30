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
            <el-button type="primary" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="toolbar-actions">
          <el-button @click="load(pagination.pageNum)">刷新</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <el-table v-loading="loading" :data="list" stripe>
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
        <el-table-column label="耗时" width="90" align="right">
          <template #default="{ row }">{{ row.costMs }} ms</template>
        </el-table-column>
        <el-table-column label="报文" width="150">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openBody(row)">查看报文</el-button>
            <el-tag v-if="row.responseRaw" size="small" type="info" class="cipher-tag">信封</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="失败原因" min-width="220" prop="errMsg" show-overflow-tooltip/>
        <el-table-column label="时间" width="160" prop="createdAt"/>
      </el-table>
      <div class="list-footer">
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

    <BodyDrawer v-model="bodyVisible" :row="currentRow"/>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import request from '@/api/request'
import { MSG_TYPES, msgTypeName } from '@/lib/msgTypes'
import BodyDrawer from '@/components/BodyDrawer.vue'

const loading = ref(false)
const list = ref([])
const pagination = reactive({ pageNum: 1, pageSize: 20, total: 0 })
const query = reactive({ msgType: '', tradeNo: '', success: '', date: '' })

const bodyVisible = ref(false)
const currentRow = ref({})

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

<style scoped>
.cipher-tag {
  margin-left: 4px;
}
</style>
