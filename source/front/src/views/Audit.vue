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
          <el-table-column label="操作类型" min-width="120">
            <template #default="{ row }">
              <el-tag :type="actionType(row.action)" size="small">{{ actionName(row.action) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作人" min-width="130" prop="username"/>
          <el-table-column label="操作对象" min-width="160" prop="target" show-overflow-tooltip/>
          <el-table-column label="操作详情" min-width="240" prop="detail" show-overflow-tooltip/>
          <el-table-column label="IP" min-width="140" prop="ip"/>
          <el-table-column label="时间" min-width="160" prop="createdAt"/>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button :icon="View" link type="primary" size="small" @click="openDetail(row)">详情</el-button>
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

    <el-dialog v-model="detailVisible" title="操作日志详情" width="640px" append-to-body>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="日志ID">{{ detailRow.id }}</el-descriptions-item>
        <el-descriptions-item label="操作时间">{{ detailRow.createdAt }}</el-descriptions-item>
        <el-descriptions-item label="操作人">{{ detailRow.username || '-' }}</el-descriptions-item>
        <el-descriptions-item label="来源 IP">{{ detailRow.ip || '-' }}</el-descriptions-item>
        <el-descriptions-item label="操作类型">
          <el-tag :type="actionType(detailRow.action)" size="small">{{ actionName(detailRow.action) }}</el-tag>
          <span class="action-code">{{ detailRow.action }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="操作对象">{{ detailRow.target || '-' }}</el-descriptions-item>
      </el-descriptions>

      <div class="detail-block">
        <div class="detail-block-title">操作详情</div>
        <div class="detail-text">{{ detailRow.detail || '-' }}</div>
      </div>

      <div class="detail-block">
        <div class="detail-block-title">审计释义</div>
        <div class="detail-text">{{ actionExplain(detailRow.action) }}</div>
      </div>

      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { Refresh, Search, View } from '@element-plus/icons-vue'
import request from '@/api/request'
import { useTableMaxHeight } from '@/lib/useTableMaxHeight'

const ACTION_NAMES = {
  LOGIN: '登录', LOGOUT: '退出', RESEND: '重发',
  RESEND_BLOCKED: '重发拦截',
  DICT_CREATE: '目录新增', DICT_UPDATE: '目录修改', DICT_DELETE: '目录删除',
  DICT_DOWNLOAD: '目录下载',
  RECON_EXPORT: '对账导出', ALERT_RULE: '告警规则'
}

const ACTION_EXPLAINS = {
  LOGIN: '账号登录管理后台，记录登录账号与来源 IP。',
  LOGOUT: '账号退出登录，会话结束。',
  RESEND: '历史记录：早期版本的手工重发（已下线，重试改由前置机通道内自动执行）。',
  RESEND_BLOCKED: '历史记录：早期版本拦截的资金类重发（手工重发已下线）。',
  DICT_CREATE: '新增医保目录缓存记录（HIS 编码与医保编码对照）。',
  DICT_UPDATE: '修改医保目录缓存记录的名称或对照关系。',
  DICT_DELETE: '删除医保目录缓存记录。',
  DICT_DOWNLOAD: '从医保局下载目录，按医保编码与本地缓存增量同步。',
  RECON_EXPORT: '按日期导出对账 CSV，可限定报文类型与仅失败交易。',
  ALERT_RULE: '新增、修改、删除或启停异常告警规则。'
}

const actionName = a => ACTION_NAMES[a] || a || '-'
const actionExplain = a => ACTION_EXPLAINS[a] || '无补充说明'

function actionType(a) {
  if (a === 'RESEND_BLOCKED' || a === 'RESEND') return 'warning'
  if (a === 'DICT_DELETE') return 'danger'
  if (a === 'LOGIN' || a === 'LOGOUT') return 'info'
  return 'primary'
}

const loading = ref(false)
const list = ref([])
const pagination = reactive({ pageNum: 1, pageSize: 10, total: 0 })
const query = reactive({ action: '', username: '', date: '' })
const { tableHoldRef, footerRef, tableMaxHeight } = useTableMaxHeight()

const detailVisible = ref(false)
const detailRow = ref({})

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

function openDetail(row) {
  detailRow.value = row
  detailVisible.value = true
}

onMounted(() => load(1))
</script>

<style scoped>
.action-code {
  margin-left: 8px;
  font-family: Consolas, monospace;
  font-size: 12px;
  color: #8598AA;
}

.detail-block {
  margin-top: 14px;
}

.detail-block-title {
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #33546E;
}

.detail-text {
  padding: 10px 14px;
  font-size: 13px;
  line-height: 1.8;
  color: #33546E;
  background: #FAFCFE;
  border: 1px solid #E3ECF5;
  border-radius: 4px;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
