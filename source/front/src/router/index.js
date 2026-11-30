import { createRouter, createWebHistory } from 'vue-router'

const routes = [
    {
        path: '/login',
        name: 'Login',
        component: () => import('@/views/login/LoginView.vue'),
        meta: { public: true }
    },
    {
        path: '/',
        component: () => import('@/views/Layout.vue'),
        children: [
            { path: '', redirect: '/monitor' },
            // ---- 运行监控 ----
            { path: 'monitor', name: 'Monitor', component: () => import('@/views/Monitor.vue'), meta: { title: '接口监控', icon: 'Odometer' } },
            { path: 'dashboard', name: 'Dashboard', component: () => import('@/views/Dashboard.vue'), meta: { title: '实时交易看板', icon: 'TrendCharts' } },
            { path: 'alerts', name: 'Alerts', component: () => import('@/views/Alerts.vue'), meta: { title: '异常告警', icon: 'Bell' } },
            // ---- 交易管理 ----
            { path: 'logs', name: 'Logs', component: () => import('@/views/Logs.vue'), meta: { title: '交易流水', icon: 'List' } },
            { path: 'compensation', name: 'Compensation', component: () => import('@/views/Compensation.vue'), meta: { title: '失败核查', icon: 'WarningFilled' } },
            // ---- 对账结算 ----
            { path: 'recon', name: 'Recon', component: () => import('@/views/Recon.vue'), meta: { title: '对账报表', icon: 'Tickets' } },
            { path: 'summary', name: 'Summary', component: () => import('@/views/Summary.vue'), meta: { title: '结算汇总', icon: 'DataLine' } },
            // ---- 系统管理 ----
            { path: 'config', name: 'Config', component: () => import('@/views/Config.vue'), meta: { title: '运行参数', icon: 'Setting' } },
            { path: 'cert', name: 'Cert', component: () => import('@/views/Cert.vue'), meta: { title: '密钥与证书', icon: 'Key' } },
            { path: 'audit', name: 'Audit', component: () => import('@/views/Audit.vue'), meta: { title: '操作日志', icon: 'Memo' } }
        ]
    }
]

const router = createRouter({
    history: createWebHistory(import.meta.env.BASE_URL),
    routes
})

export default router
