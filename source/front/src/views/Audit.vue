<template>
  <div class="page">
    <el-card class="query-card" shadow="never">
      <div class="filter-toolbar">
        <el-form :model="query" inline>
          <el-form-item label="操作类型">
            <el-select v-model="query.action" clearable placeholder="全部" style="width: 160px">
              <el-option v-for="(n, a) in ACTION_NAMES" :key="a" :label="n" :value="a"/>
            </el-select>
          </el-form-item>
          <el-form-item label="操作人">
            <el-input v-model="query.username" clearable placeholder="登录账号" style="width: 160px"
                      @keyup.enter="search"/>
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
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-tag :type="actionType(row.action)" size="small">{{ actionName(row.action) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="130" prop="username"/>
        <el-table-column label="操作对象" min-width="180" prop="target" show-overflow-tooltip/>
        <el-table-column label="详情" min-width="280" prop="detail" show-overflow-tooltip/>
        <el-table-column label="IP" width="140" prop="ip"/>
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
      <div class="card-note">
        审计范围：登录 / 退出、报文查看与导出、告警规则变更、证书与运行参数查看。留存管理后台关键操作，满足等保审计要求。
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import request from '@/api/request'

const ACTION_NAMES = {
  LOGIN: '登录', LOGOUT: '退出', RESEND: '重发',
  RESEND_BLOCKED: '重发拦截',
  DICT_CREATE: '目录新增', DICT_UPDATE: '目录修改', DICT_DELETE: '目录删除',
  DICT_DOWNLOAD: '目录下载',
  RECON_EXPORT: '对账导出', ALERT_RULE: '告警规则'
}
const actionName = a => ACTION_NAMES[a] || a

function actionType(a) {
  if (a === 'RESEND_BLOCKED' || a === 'RESEND') return 'warning'
  if (a === 'DICT_DELETE') return 'danger'
  if (a === 'LOGIN' || a === 'LOGOUT') return 'info'
  return 'primary'
}

const loading = ref(false)
const list = ref([])
const pagination = reactive({ pageNum: 1, pageSize: 20, total: 0 })
const query = reactive({ action: '', username: '', date: '' })

async function load(pageNum = 1) {
  loading.value = true
  pagination.pageNum = pageNum
  try {
    const params = { pageNum, pageSize: pagination.pageSize }
    if (query.action) params.action = query.action
    if (query.username) params.username = query.username
    if (query.date) params.date = query.date
    const res = await request.get('/admin/audit/page', { params })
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
  query.action = ''
  query.username = ''
  query.date = ''
  load(1)
}

onMounted(() => load(1))
</script>
