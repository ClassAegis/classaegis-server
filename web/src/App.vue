<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Connection, DataBoard, Delete, Document, Edit, FolderOpened,
  Loading, Lock, Monitor, Plus, Refresh, Search, Tickets, User, Warning,
  Cloudy, Promotion, MoreFilled, SwitchButton, Expand, Bell, SetUp, FirstAidKit, Cellphone,
} from '@element-plus/icons-vue'
import OverviewSummary from './components/overview/OverviewSummary.vue'
import SidebarNav from './components/SidebarNav.vue'
import GlobalSearch from './components/smart/GlobalSearch.vue'
import { smartPages, createSmartWorkspace, releaseSmartWorkspace } from './utils/smart-workspace.js'
import DeviceUsagePanel from './components/overview/DeviceUsagePanel.vue'
import OperationsOverview from './components/overview/OperationsOverview.vue'
import SoftwareUsagePanel from './components/overview/SoftwareUsagePanel.vue'
import WebsiteUsagePanel from './components/overview/WebsiteUsagePanel.vue'
import DevicePatrol from './components/DevicePatrol.vue'
import PatrolSettingsPage from './components/patrol/PatrolSettingsPage.vue'
import TimetablePage from './components/patrol/TimetablePage.vue'
import NotificationsPage from './components/campus/NotificationsPage.vue'
import ConfigurationsPage from './components/campus/ConfigurationsPage.vue'
import DiagnosticsPage from './components/campus/DiagnosticsPage.vue'
import { formatRelativeTime, formatTimestamp } from './utils/datetime.js'
import { createPatrolSettings } from './utils/patrol-settings.js'
import { createPatrolSession } from './utils/patrol-session.js'
import { createTimetableState } from './utils/timetable.js'
import { demoRooms } from './utils/patrol.js'
import { createOperationsWorkspace, createOperationsDemoRequest } from './utils/operations-workspace.js'
import { createTeachingWorkspace, releaseTeachingMedia } from './utils/teaching-workspace.js'
import { createInformationWorkspace, releaseInformationMedia } from './utils/information-workspace.js'
import { createTerminalWorkspace, demoTerminalRooms } from './utils/terminal-workspace.js'
import { createFeatureDemo } from './utils/feature-demo.js'

const FeatureConsole = defineAsyncComponent(() => import('./components/extensions/FeatureConsole.vue'))
const featureDemoState = reactive(createFeatureDemo())
const featureSections = ['policies','analytics','software','risk','network','access','account']

const demoMode = new URLSearchParams(window.location.search).get('demo') === '1'
const SmartConsole = defineAsyncComponent(() => import('./components/smart/SmartConsole.vue'))
const smartWorkspace = reactive(createSmartWorkspace(demoMode))
const token = ref(localStorage.getItem('classaegis_admin_token') || '')
const activeView = ref('overview')
const featureSection = computed(() => activeView.value === 'extensions' ? 'policies' : activeView.value.startsWith('extension-') ? activeView.value.slice(10) : !demoMode ? ({usage:'analytics','teaching-access':'access','mobile-patrol':'account','ai-risk':'risk'}[activeView.value] || '') : '')
const featureShortcut = computed(() => ({software:'software',energy:'policies',programs:'policies',display:'policies','apps-policy':'policies',diagnostics:'network','patrol-settings':'policies'}[activeView.value] || ''))
const patrolSettings = reactive(createPatrolSettings(demoMode))
const patrolSession = reactive(createPatrolSession(demoMode))
const timetableState = reactive(createTimetableState(demoMode, demoRooms))
const operationsWorkspace = reactive(createOperationsWorkspace(demoMode))
const teachingWorkspace = reactive(createTeachingWorkspace(demoMode, demoRooms))
const informationWorkspace = reactive(createInformationWorkspace(demoMode, demoRooms))
const terminalWorkspace = reactive(createTerminalWorkspace(demoMode, demoRooms))
const terminalRooms = computed(() => demoMode ? demoTerminalRooms(demoRooms) : patrolDevices.value)
const terminalPolicyPage = defineAsyncComponent(() => import('./components/terminal/TerminalPoliciesPage.vue'))
const terminalViews = {
  'apps-policy': terminalPolicyPage, 'web-policy': terminalPolicyPage,
  cleanup: terminalPolicyPage, restore: terminalPolicyPage,
  'ai-risk': defineAsyncComponent(() => import('./components/terminal/RiskReviewPage.vue')),
  storage: defineAsyncComponent(() => import('./components/terminal/TerminalStoragePage.vue')),
}
const terminalComponent = computed(() => activeView.value === 'storage' && !demoMode ? null : terminalViews[activeView.value])
const informationViews = {
  programs: defineAsyncComponent(() => import('./components/information/ProgramsPage.vue')),
  display: defineAsyncComponent(() => import('./components/information/DisplayPoliciesPage.vue')),
  broadcast: defineAsyncComponent(() => import('./components/information/BroadcastPage.vue')),
  usage: defineAsyncComponent(() => import('./components/information/UsageAnalyticsPage.vue')),
  health: defineAsyncComponent(() => import('./components/information/InformationHealthPage.vue')),
  reports: defineAsyncComponent(() => import('./components/information/WeeklyReportsPage.vue')),
  traffic: defineAsyncComponent(() => import('./components/information/NetworkPage.vue')),
  bandwidth: defineAsyncComponent(() => import('./components/information/NetworkPage.vue')),
}
const informationComponent = computed(() => activeView.value === 'health' && !demoMode ? null : informationViews[activeView.value])
const teachingRooms = computed(() => demoMode ? demoRooms : patrolDevices.value)
const teachingViews = {
  'teaching-courses': defineAsyncComponent(() => import('./components/teaching/TeachingCoursesPage.vue')),
  'teaching-access': defineAsyncComponent(() => import('./components/teaching/TeachingAccessPage.vue')),
  'teaching-control': defineAsyncComponent(() => import('./components/teaching/TeachingControlPage.vue')),
  'teaching-media': defineAsyncComponent(() => import('./components/teaching/TeachingMediaPage.vue')),
  'teaching-plans': defineAsyncComponent(() => import('./components/teaching/TeachingPlansPage.vue')),
  'mobile-patrol': defineAsyncComponent(() => import('./components/teaching/TeachingMobilePage.vue')),
}
const operationsDemoRequest = createOperationsDemoRequest(operationsWorkspace)
const resourcePage = defineAsyncComponent(() => import('./components/operations/ResourceFlowPage.vue'))
const patrolInitialTab = ref('live')
const patrolRecordPlan = ref('')
function openLessonPatrol() { setView('lesson-patrol') }
function openPatrolRecords(planId = '') { patrolInitialTab.value = 'records'; patrolRecordPlan.value = planId; setView('patrol') }
const patrolSettingsSection = ref('watermark')
function openPatrolSettings(section = 'watermark') { patrolSettingsSection.value = section; setView(section === 'cameras' ? 'cameras' : 'patrol-settings') }
const campusPage = ref(null)
const campusViews = {
  notifications: NotificationsPage, configurations: ConfigurationsPage, diagnostics: DiagnosticsPage,
  assets: defineAsyncComponent(() => import('./components/operations/AssetsPage.vue')),
  schedules: defineAsyncComponent(() => import('./components/operations/SchedulesPage.vue')),
  files: resourcePage, software: resourcePage, upgrades: resourcePage,
  energy: defineAsyncComponent(() => import('./components/operations/EnergyPolicyPage.vue')),
  bells: defineAsyncComponent(() => import('./components/operations/BellsCountdownPage.vue')),
  timetables: defineAsyncComponent(() => import('./components/operations/TimetableConsolePage.vue')),
  health: defineAsyncComponent(() => import('./components/operations/HealthPage.vue')),
  storage: defineAsyncComponent(() => import('./components/operations/StoragePage.vue')),
}
const campusComponent = computed(() => featureSection.value || terminalComponent.value || informationComponent.value || (activeView.value === 'timetables' && demoMode) ? null : campusViews[activeView.value])
const loading = ref(false)
const loginLoading = ref(false)
const showMobileNav = ref(false)
const showCommandDialog = ref(false)
const showGroupDialog = ref(false)
const showUserDialog = ref(false)
const showDeviceDrawer = ref(false)
const showCommandDetail = ref(false)
const showInsightSettings = ref(false)
const insightSettingsType = ref('software')
const overviewTab = ref('analytics')
const selectedDevice = ref(null)
const selectedCommand = ref(null)
const editingGroup = ref(null)
const editingUser = ref(null)
const selectedDevices = ref([])
const errorText = ref('')
const wsState = ref('未连接')
let refreshTimer
const blockedDemoApps = ref(['希沃白板', '易课堂', '希沃品课'])
const blockedDemoSites = ref([])

const loginForm = reactive({ username: '', password: '' })
const commandForm = reactive({ type: 'DEVICE_INFO', payload: '{}', expiresMinutes: 30 })
const groupForm = reactive({ name: '', parentId: '', sort: 0 })
const userForm = reactive({ username: '', password: '', displayName: '', role: 'OPERATOR', enabled: true })
const filters = reactive({ q: '', online: '', groupId: '' })

const summary = reactive({
  generatedAt: Date.now(),
  devices: { total: 0, online: 0, offline: 0, stale: 0 },
  commands: { PENDING: 0, DELIVERED: 0, EXECUTING: 0, SUCCESS: 0, FAILED: 0, EXPIRED: 0 },
  queue: { undelivered: 0, cloudOutbox: 0, cloudIsolated: 0 },
})
const devices = ref([])
const patrolDevices = ref([])
const patrolLoading = ref(false)
const patrolUpdatedAt = ref(null)
const groups = ref([])
const users = ref([])
const commands = ref([])
const audits = ref([])
const cloud = reactive({ connectionState: 'UNKNOWN', lastSuccessAt: null, pendingOutbox: 0, oldestPendingAt: null, isolatedCount: 0, notifications: {} })
const isolated = reactive({ outbox: [], inbox: [] })

const navItems = [
  { id: 'overview', label: '运行概览', icon: DataBoard },
  { id: 'patrol', label: '设备巡视', icon: Monitor },
  { id: 'cameras', label: '摄像头接入', icon: Connection },
  { id: 'teaching-control', label: '远控与喊话', icon: Monitor },
  { id: 'teaching-media', label: '影像资料', icon: Document },
  { id: 'teaching-plans', label: '自动巡视', icon: Tickets },
  { id: 'lesson-patrol', label: '教学点播', icon: DataBoard },
  { id: 'timetables', label: '课表与多作息', icon: Tickets },
  { id: 'teaching-courses', label: '课程与走班', icon: FolderOpened },
  { id: 'teaching-access', label: '教师巡视权限', icon: User },
  { id: 'mobile-patrol', label: '移动巡视', icon: Cellphone },
  { id: 'patrol-settings', label: '巡视设置', icon: SetUp },
  { id: 'devices', label: '设备列表', icon: Monitor },
  { id: 'assets', label: '场地与设备资产', icon: FolderOpened },
  { id: 'schedules', label: '周期控制计划', icon: Tickets },
  { id: 'files', label: '文件分发', icon: Document },
  { id: 'software', label: '软件批量安装', icon: SetUp },
  { id: 'upgrades', label: '客户端升级', icon: Promotion },
  { id: 'energy', label: '锁屏与节能', icon: Lock },
  { id: 'bells', label: '打铃与倒计日', icon: Bell },
  { id: 'programs', label: '多媒体节目单', icon: Document },
  { id: 'display', label: '屏保与壁纸', icon: Monitor },
  { id: 'broadcast', label: '音视频与桌面直播', icon: Promotion },
  { id: 'notifications', label: '通知中心', icon: Bell },
  { id: 'usage', label: '设备使用统计', icon: DataBoard },
  { id: 'health', label: '健康与异常', icon: FirstAidKit },
  { id: 'reports', label: '自动管理周报', icon: Document },
  { id: 'traffic', label: '流量监测', icon: Connection },
  { id: 'bandwidth', label: '设备限速', icon: SetUp },
  { id: 'apps-policy', label: '软件与弹窗限制', icon: Lock },
  { id: 'web-policy', label: '网址过滤', icon: Connection },
  { id: 'cleanup', label: '安全清理与迁移', icon: Delete },
  { id: 'restore', label: '冻结与重启还原', icon: Refresh },
  { id: 'ai-risk', label: 'AI 画面风险提醒', icon: Warning },
  { id: 'storage', label: '存储与备份', icon: SetUp },
  { id: 'extensions', label: '能力与设置', icon: SetUp },
  { id: 'configurations', label: '设备配置', icon: SetUp },
  { id: 'diagnostics', label: '诊断中心', icon: FirstAidKit },
  { id: 'commands', label: '指令中心', icon: Tickets },
  { id: 'groups', label: '设备分组', icon: FolderOpened },
  { id: 'users', label: '用户与权限', icon: User },
  { id: 'cloud', label: '云端连接', icon: Cloudy },
  { id: 'audit', label: '审计记录', icon: Document },
  ...smartPages.map(item => ({ ...item, icon: SetUp })),
]

const viewTitle = computed(() => activeView.value.startsWith('extension-') ? '能力与设置' : navItems.find((item) => item.id === activeView.value)?.label || '运行概览')
const displayedDevices = computed(() => demoMode ? devices.value.filter(device =>
  (!filters.q.trim() || `${device.name} ${device.sn}`.toLowerCase().includes(filters.q.trim().toLowerCase()))
  && (filters.online === '' || device.online === (filters.online === 'true'))
  && (!filters.groupId || device.groupId === filters.groupId)) : devices.value)
const isLoggedIn = computed(() => Boolean(token.value) || demoMode)
const currentUser = computed(() => demoMode ? { username: 'demo-admin', role: 'ADMIN' } : { username: localStorage.getItem('classaegis_admin_name') || '管理员', role: token.value ? localStorage.getItem('classaegis_admin_role') || 'AUDITOR' : 'AUDITOR' })
const canWriteCampus = computed(() => ['ADMIN', 'OPERATOR'].includes(currentUser.value.role))
const visibleNavItems = computed(() => navItems.filter(item => !['users', 'cloud', 'storage', 'identity'].includes(item.id) || currentUser.value.role === 'ADMIN'))
const smartPage = computed(() => smartPages.some(page => page.id === activeView.value))
async function findConsoleRecords(query, signal) {
  let records, incomplete = false
  if (demoMode) {
    records = [operationsWorkspace.assets, operationsWorkspace.places, featureDemoState.teachers, commands.value, { items: smartWorkspace.tickets }]
  } else {
    const paths = [
      '/api/v1/devices?' + new URLSearchParams({ q: query, limit: 20 }),
      '/api/v1/ops/places',
      currentUser.value.role === 'ADMIN' ? '/api/v1/ops/extensions/teachers' : '',
      '/api/v1/commands?limit=100',
      '/api/v1/ops/work-orders?' + new URLSearchParams({ q: query, limit: 20 }),
    ]
    const results = await Promise.allSettled(paths.map(path => path ? api(path, { signal }) : []))
    incomplete = results.some(result => result.status === 'rejected')
    records = results.map(result => result.status === 'fulfilled' ? result.value : [])
  }
  const [machines, places, directory, tasks, workOrders] = records
  return { incomplete, rows: [
    ...(machines || []).map(row => ({ id: 'device:' + row.id, view: 'devices', category: '设备', title: row.name || row.sn, description: row.sn, deviceQuery: row.sn })),
    ...(places || []).filter(row => row.kind === 'ROOM').map(row => ({ id: 'room:' + row.id, view: 'assets', category: '教室', title: row.name, description: [field(row, 'gradeName'), field(row, 'className')].filter(Boolean).join(' · '), placeId: row.id })),
    ...(directory?.teachers || directory || []).map(row => ({ id: 'teacher:' + row.id, view: 'teaching-access', category: '教师', title: row.name, description: row.subject })),
    ...(tasks || []).map(row => ({ id: 'task:' + row.id, view: 'commands', category: '任务', title: row.type || row.id, description: row.id, keywords: row.status, task: row })),
    ...(workOrders?.items || []).map(row => ({ id: 'ticket:' + row.id, view: 'work-orders', category: '工单', title: row.title, description: row.id, keywords: [field(row, 'deviceName'), field(row, 'deviceSn')].filter(Boolean).join(' '), ticketId: row.id })),
  ] }
}
const searchedPlace = ref('')
function selectSearchResult(row) {
  if (row.deviceQuery) Object.assign(filters, { q: row.deviceQuery, online: '', groupId: '' })
  if (row.placeId) searchedPlace.value = row.placeId
  if (row.ticketId) smartWorkspace.focusTicket = row.ticketId
  setView(row.view)
  if (row.task && !demoMode) openCommandDetail(row.task)
}
const commandRows = computed(() => [
  ['PENDING', '待投递', 'warning'], ['DELIVERED', '已投递', 'info'], ['EXECUTING', '执行中', 'primary'],
  ['SUCCESS', '成功', 'success'], ['FAILED', '失败', 'danger'], ['EXPIRED', '过期', ''],
].map(([key, label, type]) => ({ key, label, type, count: summary.commands[key] || 0 })))
const overviewAlerts = computed(() => {
  const items = []
  if (cloud.isolatedCount > 0) items.push({ tone: 'danger', icon: Warning, title: `${cloud.isolatedCount} 条云端记录已隔离`, detail: '检查失败原因并决定是否重试', action: '查看隔离记录', view: 'cloud' })
  if (summary.devices.offline > 0) items.push({ tone: 'warning', icon: Monitor, title: `${summary.devices.offline} 台设备离线`, detail: summary.devices.stale ? `${summary.devices.stale} 台设备心跳超时` : '查看设备最近心跳和分组', action: '筛选离线设备', view: 'devices', filter: { online: 'false' } })
  const failedCommands = Number(summary.commands.FAILED || 0) + Number(summary.commands.EXPIRED || 0)
  if (failedCommands > 0) items.push({ tone: 'warning', icon: Tickets, title: `${failedCommands} 条指令失败或过期`, detail: `失败 ${summary.commands.FAILED || 0} · 过期 ${summary.commands.EXPIRED || 0}`, action: '查看指令记录', view: 'commands' })
  if (summary.queue.undelivered > 0) items.push({ tone: 'info', icon: Loading, title: `${summary.queue.undelivered} 条指令等待设备接收`, detail: '设备上线后可继续投递；离线本身不代表执行失败', action: '查看投递状态', view: 'commands' })
  if (!items.length && cloud.connectionState !== 'ONLINE' && cloud.connectionState !== 'REGISTERED') items.push({ tone: 'warning', icon: Cloudy, title: '云端连接需要检查', detail: cloudLabel(cloud.connectionState), action: '查看云端状态', view: 'cloud' })
  return items.slice(0, 4)
})
const latestCommands = computed(() => commands.value.slice(0, 4))
const weekdayLabel = computed(() => new Intl.DateTimeFormat('zh-CN', { weekday: 'long' }).format(new Date()))
const overviewDeviceCount = computed(() => demoMode ? 396 : summary.devices.total)
const overviewOnlineCount = computed(() => demoMode ? 89 : summary.devices.online)
const overviewOfflineCount = computed(() => summary.devices.offline)
const softwareDays = Array.from({ length: 7 }, (_, index) => {
  const date = new Date()
  date.setDate(date.getDate() - (6 - index))
  return `${String(date.getMonth() + 1).padStart(2, '0')}/${String(date.getDate()).padStart(2, '0')}`
})
const softwareUsage = [
  { teaching: 30, assisted: 14, other: 21 }, { teaching: 31, assisted: 32, other: 30 },
  { teaching: 47, assisted: 36, other: 8 }, { teaching: 66, assisted: 19, other: 24 },
  { teaching: 44, assisted: 16, other: 24 }, { teaching: 32, assisted: 18, other: 19 },
  { teaching: 44, assisted: 27, other: 22 },
]
const demoApps = [
  { name: '希沃管家', category: '辅助教学', hours: '2.6 小时', devices: 200 },
  { name: '希沃白板', category: '教学', hours: '1.5 小时', devices: 180 },
  { name: '易课堂', category: '教学', hours: '1.3 小时', devices: 160 },
  { name: '希沃品课', category: '教学', hours: '1 小时', devices: 150 },
  { name: '班级优化大师', category: '辅助教学', hours: '48 分钟', devices: 140 },
  { name: 'WPS Office', category: '非教学', hours: '32 分钟', devices: 130 },
  { name: '希沃浏览器', category: '非教学', hours: '31 分钟', devices: 120 },
]
const demoSites = [
  { category: '游戏', name: '4399小游戏', url: 'https://www.4399.com', views: '1,133', share: '22.2%', change: '+1.2%', devices: 320 },
  { category: '游戏', name: '7K7K游戏', url: 'https://www.7k7k.com', views: '1,018', share: '19.8%', change: '+2.3%', devices: 47 },
  { category: '游戏', name: '17173小游戏', url: 'https://www.17173.com', views: '826', share: '16.1%', change: '-1.4%', devices: 55 },
  { category: '资讯', name: '网易新闻', url: 'https://news.163.com', views: '612', share: '11.9%', change: '+0.8%', devices: 32 },
  { category: '视频', name: '哔哩哔哩', url: 'https://www.bilibili.com', views: '508', share: '9.9%', change: '+3.6%', devices: 40 },
  { category: '购物', name: '淘宝网', url: 'https://www.taobao.com', views: '331', share: '6.5%', change: '-0.6%', devices: 18 },
  { category: '资讯', name: '今日头条', url: 'https://www.toutiao.com', views: '286', share: '5.6%', change: '+0.4%', devices: 27 },
  { category: '游戏', name: '4399小游戏中心', url: 'https://www.4399.com/flash', views: '241', share: '4.7%', change: '+1.1%', devices: 23 },
  { category: '教学', name: '国家中小学智慧教育平台', url: 'https://basic.smartedu.cn', views: '198', share: '3.9%', change: '+2.8%', devices: 65 },
  { category: '教学', name: '希沃集控', url: 'https://campus.seewo.com/hugo', views: '164', share: '3.2%', change: '+0.7%', devices: 32 },
]

function setView(view) {
  if (!visibleNavItems.value.some(item => item.id === view) && !(view.startsWith('extension-') && featureSections.includes(view.slice(10)))) view = 'overview'
  activeView.value = view; showMobileNav.value = false
  if (window.location.hash !== `#${view}`) window.location.hash = view
  loadView(view)
}
function readHash() { const view = window.location.hash.slice(1); if (view && view !== activeView.value) setView(view) }
function switchFeatureAccount() { if (demoMode) window.location.assign(window.location.pathname); else logout() }
function openInsightSettings(type) {
  insightSettingsType.value = type
  showInsightSettings.value = true
}
function toggleDemoApp(name) {
  if (!demoMode) return
  blockedDemoApps.value = blockedDemoApps.value.includes(name) ? blockedDemoApps.value.filter((app) => app !== name) : [...blockedDemoApps.value, name]
}
function toggleDemoSite(name) {
  if (!demoMode) return
  blockedDemoSites.value = blockedDemoSites.value.includes(name) ? blockedDemoSites.value.filter((site) => site !== name) : [...blockedDemoSites.value, name]
}
function openOverviewAlert(alert) {
  if (alert.filter) Object.assign(filters, { q: '', online: '', groupId: '', ...alert.filter })
  setView(alert.view)
}
function openSummaryDevices(kind) {
  Object.assign(filters, { q: '', groupId: '', online: kind === 'online' ? 'true' : kind === 'offline' ? 'false' : '' })
  setView('devices')
}
function formatTime(value) {
  return formatTimestamp(value)
}
function field(row, camel, snake = camel.replace(/[A-Z]/g, (letter) => `_${letter.toLowerCase()}`)) { return row?.[camel] ?? row?.[snake] }
function relativeTime(value) {
  return formatRelativeTime(value)
}
function statusLabel(status) {
  return { PENDING: '待投递', DELIVERED: '已投递', EXECUTING: '执行中', SUCCESS: '成功', FAILED: '失败', EXPIRED: '过期' }[status] || status || '未知'
}
function statusType(status) {
  return { PENDING: 'warning', DELIVERED: 'info', EXECUTING: '', SUCCESS: 'success', FAILED: 'danger', EXPIRED: 'info' }[status] || 'info'
}
function roleLabel(role) { return { ADMIN: '校级管理员', OPERATOR: '运维人员', AUDITOR: '只读审计', TEACHER: '教师报修' }[role] || role }
function cloudLabel(state) { return { REGISTERED: '已连接', ONLINE: '在线', OFFLINE: '离线', UNREGISTERED: '未注册', AUTH_FAILED: '认证失败' }[state] || state || '未知' }
function cloudType(state) { return ['REGISTERED', 'ONLINE'].includes(state) ? 'success' : state === 'OFFLINE' ? 'warning' : 'danger' }

function demoData() {
  devices.value = [
    { id: 'd-001', sn: 'PC-LAB-001', name: '一号机房-01', online: true, lastSeenAt: Date.now() - 12000, agentVersion: '0.1.0', protocolVersion: '0.1', groupId: 'g-1', capabilities: ['device_state', 'command_relay'], metrics: { memoryFreeMB: 3890, storageFreeMB: 120400 } },
    { id: 'd-002', sn: 'PC-LAB-002', name: '一号机房-02', online: true, lastSeenAt: Date.now() - 49000, agentVersion: '0.1.0', protocolVersion: '0.1', groupId: 'g-1', capabilities: ['device_state', 'command_relay'], metrics: { memoryFreeMB: 2900, storageFreeMB: 88400 } },
    { id: 'd-003', sn: 'PC-LIB-014', name: '图书馆-014', online: false, lastSeenAt: Date.now() - 920000, agentVersion: '0.1.0', protocolVersion: '0.1', groupId: 'g-2', capabilities: ['device_state'], metrics: {} },
    { id: 'd-004', sn: 'PC-TEACH-003', name: '教师办公-03', online: true, lastSeenAt: Date.now() - 180000, agentVersion: '0.1.0', protocolVersion: '0.1', groupId: '', capabilities: ['device_state', 'command_relay'], metrics: { memoryFreeMB: 6130, storageFreeMB: 214000 } },
  ]
  groups.value = [{ id: 'g-1', name: '一号机房', parentId: null, sort: 1, deviceCount: 2 }, { id: 'g-2', name: '图书馆', parentId: null, sort: 2, deviceCount: 1 }]
  users.value = [{ id: 'u-1', username: 'admin', displayName: '校园管理员', role: 'ADMIN', enabled: true }, { id: 'u-2', username: 'operator', displayName: '值班运维', role: 'OPERATOR', enabled: true }, { id: 'u-3', username: 'auditor', displayName: '审计查看', role: 'AUDITOR', enabled: true }]
  commands.value = [{ id: 'cmd-001', type: 'DEVICE_INFO', createdAt: Date.now() - 160000, actor: 'admin', targets: 3, status: 'SUCCESS' }, { id: 'cmd-002', type: 'SCAN', createdAt: Date.now() - 650000, actor: 'operator', targets: 12, status: 'EXECUTING' }]
  audits.value = [{ id: 'a-1', actor: 'admin', action: 'COMMAND_CREATE', target: 'cmd-001', result: 'SUCCESS', createdAt: Date.now() - 160000 }, { id: 'a-2', actor: 'operator', action: 'DEVICE_GROUP_ASSIGN', target: 'PC-LAB-002', result: 'SUCCESS', createdAt: Date.now() - 900000 }]
  Object.assign(summary, { devices: { total: 396, online: 89, offline: 307, stale: 8 }, commands: { PENDING: 3, DELIVERED: 2, EXECUTING: 4, SUCCESS: 184, FAILED: 5, EXPIRED: 2 }, queue: { undelivered: 3, cloudOutbox: 6, cloudIsolated: 0 } })
  Object.assign(cloud, { connectionState: 'ONLINE', lastSuccessAt: Date.now() - 22000, pendingOutbox: 6, oldestPendingAt: Date.now() - 850000, isolatedCount: 0, notifications: { state: 'OPEN' } })
}

async function api(path, options = {}) {
  if (demoMode) {
    if (options.method && options.method !== 'GET') throw new Error('演示模式为只读，请登录服务端执行此操作')
    return null
  }
  const { rawResponse, ...request } = options
  const headers = { ...(request.body ? { 'Content-Type': 'application/json' } : {}), ...(request.headers || {}) }
  if (token.value) headers.Authorization = `Bearer ${token.value}`
  const response = await fetch(path, { ...request, headers })
  if (response.ok && rawResponse) return response
  let body = null
  try { body = await response.json() } catch { /* empty response */ }
  if (response.status === 401) { logout(); throw new Error('登录已过期，请重新登录') }
  if (!response.ok) {
    const error = new Error(body?.message || body?.error || body?.code || `请求失败 (${response.status})`)
    error.status = response.status; error.code = body?.code
    throw error
  }
  return body
}

async function login() {
  if (!loginForm.username || !loginForm.password) return ElMessage.warning('请输入账号和密码')
  loginLoading.value = true; errorText.value = ''
  try {
    const result = await api('/api/v1/auth/login', { method: 'POST', body: JSON.stringify(loginForm) })
    if (result.role === 'TEACHER') {
      const portal = new URL(location.href)
      portal.searchParams.set('portal', 'teacher')
      portal.searchParams.delete('demo')
      portal.hash = 'work-orders'
      sessionStorage.setItem('classaegis_teacher_repair', result.accessToken)
      location.assign(portal)
      return
    }
    token.value = result.accessToken
    localStorage.setItem('classaegis_admin_token', result.accessToken)
    localStorage.setItem('classaegis_admin_name', loginForm.username)
    localStorage.setItem('classaegis_admin_role', result.role || 'AUDITOR')
    await refreshAll()
    ElMessage.success('登录成功')
  } catch (error) { errorText.value = error.message; ElMessage.error(error.message) }
  finally { loginLoading.value = false }
}
function logout() {
  releaseSmartWorkspace(smartWorkspace)
  Object.assign(smartWorkspace, createSmartWorkspace(demoMode))
  Object.assign(featureDemoState, createFeatureDemo())
  Object.assign(terminalWorkspace, createTerminalWorkspace(demoMode, demoRooms))
  releaseInformationMedia(informationWorkspace)
  Object.assign(informationWorkspace, createInformationWorkspace(demoMode, demoRooms))
  releaseTeachingMedia(teachingWorkspace)
  Object.assign(teachingWorkspace, createTeachingWorkspace(demoMode, demoRooms))
  operationsWorkspace.audio.forEach(a => URL.revokeObjectURL(a.url))
  Object.assign(operationsWorkspace, createOperationsWorkspace(demoMode))
  Object.assign(patrolSession, createPatrolSession(demoMode))
  Object.assign(patrolSettings, createPatrolSettings(demoMode))
  Object.assign(timetableState, createTimetableState(demoMode, demoRooms))
  patrolInitialTab.value = 'live'
  token.value = ''; localStorage.removeItem('classaegis_admin_token'); localStorage.removeItem('classaegis_admin_name'); localStorage.removeItem('classaegis_admin_role'); activeView.value = 'overview'
}

async function loadSummary() {
  if (demoMode) return
  Object.assign(summary, await api('/api/v1/dashboard/summary'))
}
function normalizeDevices(rows) {
  return (rows || []).map((device) => ({
    ...device,
    groupId: field(device, 'groupId'),
    lastSeenAt: field(device, 'lastSeenAt'),
    agentVersion: field(device, 'agentVersion'),
    protocolVersion: field(device, 'protocolVersion'),
    capabilities: typeof device.capabilities === 'string' ? JSON.parse(device.capabilities || '[]') : device.capabilities,
    metrics: typeof device.metrics === 'string' ? JSON.parse(device.metrics || '{}') : device.metrics,
  }))
}
async function loadDevices() {
  if (demoMode) return
  const params = new URLSearchParams({ offset: '0', limit: '100' })
  if (filters.q.trim()) params.set('q', filters.q.trim())
  if (filters.online !== '') params.set('online', filters.online)
  if (filters.groupId) params.set('groupId', filters.groupId)
  devices.value = normalizeDevices(await api(`/api/v1/devices?${params}`))
}
async function loadPatrolDevices() {
  patrolLoading.value = true
  try {
    if (!demoMode) {
      const loaded = normalizeDevices(await api('/api/v1/devices?offset=0&limit=100'))
      const locations = loaded.length ? await api(`/api/v1/ops/assets/locations?deviceIds=${loaded.map(row => row.id).join(',')}`) : []
      const mapping = new Map(locations.map(row => [field(row, 'deviceId'), field(row, 'placeId')]))
      patrolDevices.value = loaded.map(row => ({ ...row, placeId: mapping.get(row.id) || '' }))
    }
    patrolUpdatedAt.value = Date.now()
  } finally { patrolLoading.value = false }
}
async function refreshPatrol() {
  try { await Promise.all([loadPatrolDevices(), loadGroups()]) }
  catch (error) { ElMessage.error(error.message) }
}
async function loadGroups() { if (!demoMode) groups.value = (await api('/api/v1/device-groups') || []).map((row) => ({ ...row, parentId: field(row, 'parentId'), deviceCount: field(row, 'deviceCount') ?? 0 })) }
async function loadUsers() { if (!demoMode) users.value = (await api('/api/v1/admin/users') || []).map((row) => ({ ...row, displayName: field(row, 'displayName') })) }
async function loadCommands() {
  if (demoMode) return
  commands.value = (await api('/api/v1/commands?limit=100') || []).map((row) => ({ ...row, createdAt: field(row, 'createdAt'), targets: row.targetCount ?? row.target_count ?? 0, status: row.status || 'PENDING' }))
}
async function loadAudits() {
  if (demoMode) return
  audits.value = (await api('/api/v1/audit-logs?limit=100') || []).map((row) => ({ ...row, createdAt: field(row, 'createdAt'), target: field(row, 'target', 'resource'), result: field(row, 'result', 'outcome') }))
}
async function loadCloud() {
  if (demoMode || currentUser.value.role !== 'ADMIN') return
  const state = await api('/api/v1/admin/cloud/status') || {}
  Object.assign(cloud, { ...state, connectionState: field(state, 'connectionState'), lastSuccessAt: field(state, 'lastSuccessAt'), pendingOutbox: state.queueDepth ?? state.pendingOutbox ?? 0, oldestPendingAt: state.oldestCreatedAt ?? state.oldestPendingAt, isolatedCount: state.isolatedCount ?? 0 })
  const rows = await api('/api/v1/admin/cloud/isolated') || {}
  Object.assign(isolated, {
    outbox: (rows.outbox || []).map((row) => ({ ...row, lastError: field(row, 'lastError'), createdAt: field(row, 'createdAt') })),
    inbox: (rows.inbox || []).map((row) => ({ ...row, commandId: field(row, 'commandId'), createdAt: field(row, 'createdAt') })),
  })
}
async function refreshAll() {
  loading.value = true
  try { await Promise.all([loadSummary(), loadDevices(), loadGroups(), loadCommands(), loadCloud(), campusPage.value?.refresh(), activeView.value === 'patrol' ? loadPatrolDevices() : Promise.resolve(), activeView.value === 'users' ? loadUsers() : Promise.resolve(), activeView.value === 'audit' ? loadAudits() : Promise.resolve()]) }
  catch (error) { ElMessage.error(error.message) }
  finally { loading.value = false }
}
async function loadView(view) {
  try {
    if (view === 'devices') await loadDevices()
    if (['patrol','lesson-patrol','cameras','patrol-settings',...Object.keys(teachingViews),...Object.keys(informationViews),...Object.keys(terminalViews)].includes(view)) await refreshPatrol()
    if (view === 'users') await loadUsers()
    if (view === 'audit') await loadAudits()
    if (view === 'cloud') await loadCloud()
    if (view === 'commands') await loadCommands()
  } catch (error) { ElMessage.error(error.message) }
}
async function openCommandDetail(row) {
  try {
    const detail = demoMode ? { task: row, targets: [{ id: 't-1', device_id: 'd-001', msg_id: 'msg-demo-001', seq: 42, status: row.status, result: '{"received":true}' }], receipts: [] } : await api(`/api/v1/commands/${row.id}`)
    selectedCommand.value = { ...detail, targets: (detail.targets || []).map((target) => ({ ...target, deviceId: field(target, 'deviceId'), msgId: field(target, 'msgId'), deliveredAt: field(target, 'deliveredAt'), executingAt: field(target, 'executingAt'), finishedAt: field(target, 'finishedAt') })), receipts: detail.receipts || [] }
    showCommandDetail.value = true
  } catch (error) { ElMessage.error(error.message) }
}
function handleTableSelection(rows) { selectedDevices.value = rows }
function deviceName(id) { return devices.value.find((device) => device.id === id)?.name || id }
function groupName(id) { return groups.value.find((group) => group.id === id)?.name || '未分组' }
function openDevice(device) { selectedDevice.value = device; showDeviceDrawer.value = true }

async function assignGroup(device, groupId) {
  try { await api(`/api/v1/device-groups/devices/${device.id}`, { method: 'PUT', body: JSON.stringify({ groupId: groupId || null }) }); device.groupId = groupId || null; ElMessage.success('设备分组已更新') }
  catch (error) { ElMessage.error(error.message); await loadDevices() }
}
function openNewGroup() { editingGroup.value = null; Object.assign(groupForm, { name: '', parentId: '', sort: 0 }); showGroupDialog.value = true }
function openEditGroup(group) { editingGroup.value = group; Object.assign(groupForm, { name: group.name, parentId: group.parentId || '', sort: group.sort || 0 }); showGroupDialog.value = true }
async function saveGroup() {
  try {
    const body = { name: groupForm.name, parentId: groupForm.parentId || null, sort: Number(groupForm.sort || 0) }
    if (editingGroup.value) await api(`/api/v1/device-groups/${editingGroup.value.id}`, { method: 'PATCH', body: JSON.stringify(body) })
    else await api('/api/v1/device-groups', { method: 'POST', body: JSON.stringify(body) })
    showGroupDialog.value = false; await loadGroups(); ElMessage.success('分组已保存')
  } catch (error) { ElMessage.error(error.message) }
}
async function deleteGroup(group) {
  try { await ElMessageBox.confirm(`确定删除“${group.name}”吗？空分组才允许删除。`, '删除分组', { type: 'warning' }); await api(`/api/v1/device-groups/${group.id}`, { method: 'DELETE' }); await loadGroups(); ElMessage.success('分组已删除') } catch (error) { if (error !== 'cancel') ElMessage.error(error.message) }
}
function openNewUser() { editingUser.value = null; Object.assign(userForm, { username: '', password: '', displayName: '', role: 'OPERATOR', enabled: true }); showUserDialog.value = true }
function openEditUser(user) { editingUser.value = user; Object.assign(userForm, { username: user.username, password: '', displayName: user.displayName, role: user.role, enabled: user.enabled }); showUserDialog.value = true }
async function saveUser() {
  try {
    if (editingUser.value) {
      const body = { displayName: userForm.displayName, role: userForm.role, enabled: userForm.enabled }
      if (userForm.password) body.password = userForm.password
      await api(`/api/v1/admin/users/${editingUser.value.id}`, { method: 'PATCH', body: JSON.stringify(body) })
    } else {
      await api('/api/v1/admin/users', { method: 'POST', body: JSON.stringify({ username: userForm.username, password: userForm.password, role: userForm.role }) })
    }
    showUserDialog.value = false; await loadUsers(); ElMessage.success('用户已保存')
  } catch (error) { ElMessage.error(error.message) }
}
function openCommandDialog() {
  if (!selectedDevices.value.length) return ElMessage.warning('请先选择设备')
  Object.assign(commandForm, { type: 'DEVICE_INFO', payload: '{}', expiresMinutes: 30 }); showCommandDialog.value = true
}
async function sendCommand() {
  try {
    let payload
    try { payload = JSON.parse(commandForm.payload || '{}') } catch { return ElMessage.error('参数必须是合法 JSON') }
    await api('/api/v1/commands', { method: 'POST', body: JSON.stringify({ deviceIds: selectedDevices.value.map((device) => device.id), type: commandForm.type, payload, expiresAt: Date.now() + Number(commandForm.expiresMinutes || 30) * 60000 }) })
    showCommandDialog.value = false; selectedDevices.value = []; await Promise.all([loadCommands(), loadSummary()]); ElMessage.success('指令已入队，设备确认后才会执行')
  } catch (error) { ElMessage.error(error.message) }
}
async function retryCommand(row) { try { await api(`/api/v1/commands/${row.id}/retry`, { method: 'POST' }); await loadCommands(); ElMessage.success('已创建新的人工重发任务') } catch (error) { ElMessage.error(error.message) } }
async function retryCloud(kind, id) { try { const path = kind === 'outbox' ? `/api/v1/admin/cloud/outbox/${id}/retry` : `/api/v1/admin/cloud/inbox/${id}/retry`; await api(path, { method: 'POST' }); await loadCloud(); ElMessage.success('已加入重试队列') } catch (error) { ElMessage.error(error.message) } }
async function retryCloudControl() { try { await api('/api/v1/admin/cloud/retry-control', { method: 'POST' }); await loadCloud(); ElMessage.success('云连接重试已触发') } catch (error) { ElMessage.error(error.message) } }
function connectWs() {
  wsState.value = '30 秒轮询'
}

onMounted(async () => {
  window.addEventListener('hashchange', readHash)
  const initial = window.location.hash.slice(1)
  if (visibleNavItems.value.some(item => item.id === initial) || (initial.startsWith('extension-') && featureSections.includes(initial.slice(10)))) activeView.value = initial
  if (demoMode) { wsState.value = '演示数据'; demoData(); return }
  if (isLoggedIn.value) { await refreshAll(); connectWs(); refreshTimer = setInterval(() => Promise.all([loadSummary(), activeView.value === 'overview' ? loadDevices() : Promise.resolve()]).catch(() => {}), 30000) }
})
onBeforeUnmount(() => { if (refreshTimer) clearInterval(refreshTimer); window.removeEventListener('hashchange', readHash); operationsWorkspace.audio.forEach(a => URL.revokeObjectURL(a.url)); releaseTeachingMedia(teachingWorkspace); releaseInformationMedia(informationWorkspace) })
</script>

<template>
  <div v-if="!isLoggedIn" class="login-shell">
    <main class="login-frame">
      <section class="login-intro" aria-label="校园管理台介绍">
        <div class="login-brand"><div class="brand-mark"><el-icon><Connection /></el-icon></div><div><strong>课佑</strong><span>校园管理台</span></div></div>
        <div class="login-intro-copy"><span class="login-kicker">校园管理，从这里开始</span><h2>校园设备，<br />一处管理。</h2><p>连接每一间教室，<br />让日常管理更有条理。</p></div>
        <div class="login-features"><div><el-icon><Monitor /></el-icon><span>设备与场地</span></div><div><el-icon><Tickets /></el-icon><span>课表与计划</span></div><div><el-icon><FirstAidKit /></el-icon><span>运维与记录</span></div></div>
      </section>
      <section class="login-panel" aria-labelledby="login-title">
      <h1 id="login-title">欢迎登录</h1>
      <p class="login-copy">使用校内管理员账号进入管理台</p>
      <el-form label-position="top" size="large" @submit.prevent="login">
        <el-form-item label="管理员账号"><el-input v-model="loginForm.username" autocomplete="username" placeholder="输入管理员账号" /></el-form-item>
        <el-form-item label="密码"><el-input v-model="loginForm.password" type="password" show-password autocomplete="current-password" placeholder="输入密码" @keyup.enter="login" /></el-form-item>
        <el-alert v-if="errorText" type="error" :closable="false" :title="errorText" class="login-error" />
        <el-button type="primary" size="large" :loading="loginLoading" class="login-submit" @click="login">进入管理台</el-button>
      </el-form>
      <div class="login-foot"><el-icon aria-hidden="true"><Lock /></el-icon><span>登录凭证仅保存在当前浏览器</span></div>
      </section>
    </main>
    <footer class="login-copyright">课佑 · 校园设备管理</footer>
  </div>

  <div v-else class="console-shell">
    <button v-if="showMobileNav" class="nav-scrim" aria-label="关闭导航" @click="showMobileNav = false"></button>
    <aside class="sidebar" :class="{ open: showMobileNav }">
      <div class="brand-block"><div class="brand-mark"><Connection /></div><div><strong>课佑</strong><span>校园 SP</span></div></div>
      <div class="school-chip"><span class="online-dot"></span><span>{{ demoMode ? '演示数据' : '校内服务正常' }}</span><small>协议 0.1</small></div>
      <SidebarNav :items="visibleNavItems" :active-view="activeView" :cloud-isolated="summary.queue.cloudIsolated" @select="setView" />
      <div class="sidebar-foot"><div class="resource-line"><span>概览更新</span><strong>{{ wsState }}</strong></div><div class="resource-line"><span>云端队列</span><strong>{{ summary.queue.cloudOutbox }}</strong></div></div>
    </aside>

    <main class="main-shell">
      <header class="topbar">
        <button class="mobile-menu" aria-label="展开导航" :aria-expanded="showMobileNav" @click="showMobileNav = !showMobileNav"><Expand /></button>
        <div class="console-breadcrumb"><div class="breadcrumb">校园管理台 <span>/</span> {{ viewTitle }}</div><h2>{{ viewTitle }}</h2></div>
        <GlobalSearch :items="visibleNavItems" :active-view="activeView" :find-records="findConsoleRecords" @select="selectSearchResult" />
        <div class="top-actions"><el-tag v-if="demoMode" type="warning" effect="plain">演示环境 · 本地预览</el-tag><span v-else class="top-status"><i></i> 已连接校内服务</span><el-button circle text :loading="loading" title="刷新数据" @click="refreshAll"><Refresh /></el-button><el-dropdown trigger="click"><span class="user-menu"><span class="avatar">{{ currentUser.username.slice(0, 1).toUpperCase() }}</span><span>{{ currentUser.username }}</span><el-icon><MoreFilled /></el-icon></span><template #dropdown><el-dropdown-menu><el-dropdown-item @click="setView('extension-account')"><User />个人中心</el-dropdown-item><el-dropdown-item v-if="currentUser.role === 'ADMIN'" @click="setView('users')"><User />账户与权限</el-dropdown-item><el-dropdown-item divided @click="logout"><SwitchButton />退出登录</el-dropdown-item></el-dropdown-menu></template></el-dropdown></div>
      </header>

      <section class="content-area">
        <div v-if="featureShortcut && !featureSection" class="feature-shortcut"><span>扩展设置已支持校内持久化与任务结果查询。</span><el-button link type="primary" @click="setView(`extension-${featureShortcut}`)">打开{{({policies:'高级策略',software:'软件资产与正版化',network:'网络质量诊断'})[featureShortcut]}}</el-button></div>
        <SmartConsole v-if="smartPage" :page="activeView" :state="smartWorkspace" :demo-mode="demoMode" :can-write="canWriteCampus" :is-admin="currentUser.role === 'ADMIN'" :username="currentUser.username" :devices="devices" :api="api" @navigate="setView" />
        <template v-else-if="featureSection"><KeepAlive><FeatureConsole :key="currentUser.username" :api="api" :demo-mode="demoMode" :can-write="canWriteCampus" :is-admin="currentUser.role === 'ADMIN'" :section="featureSection" :demo-state="featureDemoState" @section-change="s=>setView(`extension-${s}`)" @switch-account="switchFeatureAccount" /></KeepAlive></template>
        <template v-else-if="activeView === 'overview'">
          <div class="page-heading"><div><h1>校园运行概览</h1><p>了解设备运行，发现使用问题，让校园管理更从容。</p></div><span class="update-stamp"><i></i>{{ demoMode ? '演示环境 · 示例数据' : wsState }}</span></div>
          <div class="page-tabbar" role="tablist" aria-label="概览视图"><button id="analytics-tab" role="tab" aria-controls="analytics-panel" :aria-selected="overviewTab === 'analytics'" :class="{ active: overviewTab === 'analytics' }" @click="overviewTab = 'analytics'">数据总览</button><button id="operations-tab" role="tab" aria-controls="operations-panel" :aria-selected="overviewTab === 'operations'" :class="{ active: overviewTab === 'operations' }" @click="overviewTab = 'operations'">校内运行<span class="tab-count" v-if="overviewAlerts.length">{{ overviewAlerts.length }}</span></button></div>
          <OverviewSummary
            :demo-mode="demoMode"
            :username="currentUser.username"
            :weekday-label="weekdayLabel"
            :device-count="overviewDeviceCount"
            :online-count="overviewOnlineCount"
            :offline-count="overviewOfflineCount"
            @open-devices="openSummaryDevices"
            @open-weekly-report="setView('reports')"
          />

          <OperationsOverview id="operations-panel" role="tabpanel" aria-labelledby="operations-tab" v-if="overviewTab === 'operations'"
            :summary="summary"
            :cloud="cloud"
            :devices="devices"
            :groups="groups"
            :alerts="overviewAlerts"
            :commands="latestCommands"
            @open-view="setView"
            @open-alert="openOverviewAlert"
            @open-device="openDevice"
            @open-command="openCommandDetail"
          />

          <div v-if="overviewTab === 'analytics'" id="analytics-panel" role="tabpanel" aria-labelledby="analytics-tab">
          <div class="insight-grid">
            <DeviceUsagePanel :demo-mode="demoMode" @open-devices="setView('devices')" />

            <SoftwareUsagePanel :demo-mode="demoMode" :software-days="softwareDays" :software-usage="softwareUsage" :demo-apps="demoApps" :blocked-demo-apps="blockedDemoApps" @settings="setView('apps-policy')" @toggle-app="toggleDemoApp" />
          </div>

          <WebsiteUsagePanel :demo-mode="demoMode" :demo-sites="demoSites" :blocked-demo-sites="blockedDemoSites" @settings="setView('web-policy')" @toggle-site="toggleDemoSite" />
          </div>

        </template>

        <DevicePatrol v-else-if="['patrol','lesson-patrol'].includes(activeView)" :key="activeView" :api="api" :session="patrolSession" :settings="patrolSettings" :timetable-state="timetableState" :initial-tab="activeView === 'lesson-patrol' ? 'lesson' : patrolInitialTab" :initial-plan-id="patrolRecordPlan" :demo-mode="demoMode" :can-write="canWriteCampus" :devices="patrolDevices" :groups="groups" :updated-at="patrolUpdatedAt" :loading="patrolLoading" @tab-change="patrolInitialTab = $event" @refresh="refreshPatrol" @open-device="openDevice" @open-settings="openPatrolSettings" @open-timetables="setView('timetables')" />

        <component :is="terminalComponent" v-else-if="terminalComponent" :key="activeView" :workspace="terminalWorkspace" :rooms="terminalRooms" :module-key="activeView" :demo-mode="demoMode" :can-write="canWriteCampus" />

        <component :is="informationComponent" v-else-if="informationComponent" :key="activeView" :workspace="informationWorkspace" :rooms="teachingRooms" :module-key="activeView" :demo-mode="demoMode" :can-write="canWriteCampus" @open-view="setView" />

        <component :is="teachingViews[activeView]" v-else-if="teachingViews[activeView]" :key="activeView" :workspace="teachingWorkspace" :rooms="teachingRooms" :session="patrolSession" :settings="patrolSettings" :demo-mode="demoMode" :can-write="canWriteCampus" @open-settings="openPatrolSettings" @open-records="openPatrolRecords" @open-access="setView('teaching-access')" />

        <PatrolSettingsPage v-else-if="['patrol-settings','cameras'].includes(activeView)" :key="activeView + patrolSettingsSection" :settings="patrolSettings" :initial-section="activeView === 'cameras' ? 'cameras' : patrolSettingsSection" :demo-mode="demoMode" :can-write="canWriteCampus" :devices="devices" />
        <TimetablePage v-else-if="activeView === 'timetables' && demoMode" :state="timetableState" :rooms="demoRooms" :demo-mode="demoMode" :can-write="canWriteCampus" @open-patrol="openLessonPatrol" />

        <template v-else-if="activeView === 'devices'">
          <div class="page-tools"><div class="tool-filters"><el-input v-model="filters.q" clearable placeholder="搜索 SN 或设备名称" class="search-input" @keyup.enter="loadDevices"><template #prefix><Search /></template></el-input><el-select v-model="filters.online" clearable placeholder="在线状态" @change="loadDevices"><el-option label="在线" value="true" /><el-option label="离线" value="false" /></el-select><el-select v-model="filters.groupId" clearable placeholder="设备分组" @change="loadDevices"><el-option v-for="group in groups" :key="group.id" :label="group.name" :value="group.id" /></el-select><el-button @click="loadDevices"><Search /> 查询</el-button></div><div class="tool-actions"><el-button type="primary" :disabled="!selectedDevices.length" @click="openCommandDialog"><Promotion /> 批量下发 <span v-if="selectedDevices.length">({{ selectedDevices.length }})</span></el-button><el-button @click="loadDevices"><Refresh /> 刷新</el-button></div></div>
          <div class="panel table-panel"><div class="panel-head"><div><h3>设备列表</h3><p>{{ demoMode ? '演示样本' : '已加载' }} {{ displayedDevices.length }} 台 · 设备令牌和密钥不会在页面展示</p></div><el-button text @click="setView('groups')"><FolderOpened /> 管理分组</el-button></div><el-table :data="displayedDevices" stripe @selection-change="handleTableSelection"><el-table-column type="selection" width="48" /><el-table-column label="设备" min-width="220"><template #default="{ row }"><div class="device-cell"><span class="device-state" :class="row.online ? 'is-online' : 'is-offline'"></span><div><strong>{{ row.name || row.sn }}</strong><small>{{ row.sn }}</small></div></div></template></el-table-column><el-table-column label="状态" width="110"><template #default="{ row }"><el-tag :type="row.online ? 'success' : 'info'" effect="light">{{ row.online ? '在线' : '离线' }}</el-tag></template></el-table-column><el-table-column label="所属分组" min-width="170"><template #default="{ row }"><el-select :model-value="row.groupId || ''" size="small" placeholder="未分组" @change="(value) => assignGroup(row, value)"><el-option label="未分组" value="" /><el-option v-for="group in groups" :key="group.id" :label="group.name" :value="group.id" /></el-select></template></el-table-column><el-table-column label="版本" width="130"><template #default="{ row }"><span class="muted-text">{{ row.agentVersion || '暂无' }}</span></template></el-table-column><el-table-column label="最近心跳" width="150"><template #default="{ row }"><span class="muted-text">{{ relativeTime(row.lastSeenAt) }}</span></template></el-table-column><el-table-column label="操作" width="100" fixed="right"><template #default="{ row }"><el-button text type="primary" @click="openDevice(row)">详情</el-button></template></el-table-column><template #empty><el-empty description="暂无匹配设备" /></template></el-table></div>
        </template>

        <template v-else-if="activeView === 'commands'">
          <div class="page-tools"><div><div class="eyebrow">投递与回执</div><h3 class="page-lead">指令中心</h3><p class="page-subtitle">每条指令先持久化，再投递到 MQTT；设备执行中不会被误判为终态。</p></div><div class="tool-actions"><el-button type="primary" :disabled="!selectedDevices.length" @click="openCommandDialog"><Plus /> 新建指令</el-button><el-button @click="loadCommands"><Refresh /> 刷新</el-button></div></div><div class="panel table-panel"><el-table :data="commands" stripe><el-table-column label="指令" min-width="230"><template #default="{ row }"><div class="command-cell"><strong>{{ row.type || row.commandType || '未命名指令' }}</strong><small>{{ row.id || row.taskId }}</small></div></template></el-table-column><el-table-column label="创建人" width="130"><template #default="{ row }">{{ row.actor || row.createdBy || row.created_by || '系统' }}</template></el-table-column><el-table-column label="目标" width="100"><template #default="{ row }">{{ row.targets }} 台</template></el-table-column><el-table-column label="创建时间" width="180"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column><el-table-column label="状态" width="120"><template #default="{ row }"><el-tag :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag></template></el-table-column><el-table-column label="操作" width="150"><template #default="{ row }"><el-button text type="primary" @click="openCommandDetail(row)">结果详情</el-button><el-button v-if="['FAILED', 'EXPIRED'].includes(row.status)" text type="primary" @click="retryCommand(row)">重发</el-button></template></el-table-column><template #empty><el-empty description="暂无指令记录" /></template></el-table></div>
        </template>

        <template v-else-if="activeView === 'groups'">
          <div class="page-tools"><div><div class="eyebrow">设备归属</div><h3 class="page-lead">设备分组</h3><p class="page-subtitle">分组用于筛选和批量运维，删除前必须先解除设备和子分组。</p></div><div class="tool-actions"><el-button type="primary" @click="openNewGroup"><Plus /> 新建分组</el-button><el-button @click="loadGroups"><Refresh /> 刷新</el-button></div></div><div class="panel table-panel"><el-table :data="groups" stripe><el-table-column label="分组名称" min-width="260"><template #default="{ row }"><div class="group-cell"><span class="group-icon"><FolderOpened /></span><div><strong>{{ row.name }}</strong><small>{{ row.parentId ? `上级：${groupName(row.parentId)}` : '顶级分组' }}</small></div></div></template></el-table-column><el-table-column prop="deviceCount" label="设备数" width="120" /><el-table-column prop="sort" label="排序" width="100" /><el-table-column label="操作" width="160"><template #default="{ row }"><el-button text type="primary" @click="openEditGroup(row)"><Edit /> 编辑</el-button><el-button text type="danger" @click="deleteGroup(row)"><Delete /> 删除</el-button></template></el-table-column><template #empty><el-empty description="还没有设备分组" /></template></el-table></div>
        </template>

        <template v-else-if="activeView === 'users'">
          <div class="page-tools"><div><div class="eyebrow">最小权限</div><h3 class="page-lead">用户与权限</h3><p class="page-subtitle">校级管理员负责账号和角色，运维人员负责设备操作，只读审计只能查看。</p></div><div class="tool-actions"><el-button type="primary" @click="openNewUser"><Plus /> 新建用户</el-button><el-button @click="loadUsers"><Refresh /> 刷新</el-button></div></div><div class="panel table-panel"><el-table :data="users" stripe><el-table-column label="用户" min-width="240"><template #default="{ row }"><div class="user-cell"><span class="avatar small">{{ row.username.slice(0, 1).toUpperCase() }}</span><div><strong>{{ row.displayName || row.username }}</strong><small>{{ row.username }}</small></div></div></template></el-table-column><el-table-column label="角色" width="150"><template #default="{ row }"><el-tag effect="plain">{{ roleLabel(row.role) }}</el-tag></template></el-table-column><el-table-column label="状态" width="120"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'" effect="light">{{ row.enabled ? '启用' : '已停用' }}</el-tag></template></el-table-column><el-table-column label="操作" width="120"><template #default="{ row }"><el-button text type="primary" @click="openEditUser(row)"><Edit /> 编辑</el-button></template></el-table-column></el-table></div>
        </template>

        <template v-else-if="activeView === 'cloud'">
          <div class="page-tools"><div><div class="eyebrow">独立后台任务</div><h3 class="page-lead">云端连接</h3><p class="page-subtitle">云端异常不会阻塞本校设备接入；失败请求进入隔离区后可以人工重试。</p></div><div class="tool-actions"><el-button type="primary" @click="retryCloudControl"><Refresh /> 触发连接重试</el-button><el-button @click="loadCloud"><Refresh /> 刷新</el-button></div></div><div class="cloud-grid"><div class="panel cloud-hero"><div class="cloud-hero-icon"><Cloudy /></div><div><span>当前连接状态</span><strong>{{ cloudLabel(cloud.connectionState) }}</strong><p>最近成功：{{ formatTime(cloud.lastSuccessAt) }}</p></div><el-tag :type="cloudType(cloud.connectionState)" effect="dark">{{ cloud.connectionState || 'UNKNOWN' }}</el-tag></div><div class="panel cloud-metrics"><div><span>待上传</span><strong>{{ cloud.pendingOutbox }}</strong><small>最老记录 {{ formatTime(cloud.oldestPendingAt) }}</small></div><div><span>隔离记录</span><strong>{{ cloud.isolatedCount }}</strong><small>需人工关注</small></div><div><span>通知通道</span><strong>{{ cloud.notifications?.state || '未启用' }}</strong><small>WSS / WebSocket</small></div></div></div><div class="panel table-panel"><div class="panel-head"><div><h3>隔离记录</h3><p>永久错误不会静默丢弃</p></div></div><el-tabs><el-tab-pane label="云端出站"><el-table :data="isolated.outbox" size="small"><el-table-column prop="id" label="ID" width="90" /><el-table-column prop="kind" label="类型" /><el-table-column prop="attempts" label="尝试" width="80" /><el-table-column prop="lastError" label="最近错误" min-width="220" /><el-table-column label="操作" width="100"><template #default="{ row }"><el-button text type="primary" @click="retryCloud('outbox', row.id)">重试</el-button></template></el-table-column></el-table></el-tab-pane><el-tab-pane label="云端入站"><el-table :data="isolated.inbox" size="small"><el-table-column prop="commandId" label="命令 ID" /><el-table-column prop="seq" label="序号" width="90" /><el-table-column prop="reason" label="原因" /><el-table-column label="操作" width="100"><template #default="{ row }"><el-button text type="primary" @click="retryCloud('inbox', row.commandId)">重试</el-button></template></el-table-column></el-table></el-tab-pane></el-tabs></div>
        </template>

        <template v-else-if="activeView === 'audit'">
          <div class="page-tools"><div><div class="eyebrow">可追溯性</div><h3 class="page-lead">审计记录</h3><p class="page-subtitle">保留登录、分组、指令、云适配和设备激活等操作摘要。</p></div><div class="tool-actions"><el-button @click="loadAudits"><Refresh /> 刷新</el-button></div></div><div class="panel table-panel"><el-table :data="audits" stripe><el-table-column prop="createdAt" label="时间" width="190"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></el-table-column><el-table-column prop="actor" label="操作者" width="150" /><el-table-column prop="action" label="动作" min-width="220" /><el-table-column prop="target" label="目标" min-width="190" /><el-table-column label="结果" width="120"><template #default="{ row }"><el-tag :type="row.result === 'SUCCESS' ? 'success' : 'danger'" effect="light">{{ row.result === 'SUCCESS' ? '成功' : row.result || '失败' }}</el-tag></template></el-table-column><template #empty><el-empty description="暂无审计记录" /></template></el-table></div>
        </template>
        <KeepAlive><component :is="campusComponent" v-if="campusComponent" ref="campusPage" :key="activeView" :api="api" :demo-mode="demoMode" :can-write="canWriteCampus" :user-key="currentUser.username" v-bind="activeView === 'assets' ? { demoRequest: operationsDemoRequest, searchedPlace } : activeView === 'schedules' ? { demoRequest: operationsDemoRequest } : ['files','software','upgrades','energy','bells'].includes(activeView) ? { workspace: operationsWorkspace, moduleKey: activeView } : {}" @place-search-applied="searchedPlace = ''" /></KeepAlive>
      </section>
    </main>

    <el-dialog v-model="showInsightSettings" :title="insightSettingsType === 'software' ? '软件分类设置' : '网址分类设置'" width="520px"><el-alert v-if="demoMode" title="演示设置，修改不会保存到服务端" type="warning" :closable="false" /><div class="insight-settings-preview"><template v-if="insightSettingsType === 'software'"><div><span>教学软件</span><strong>希沃白板、易课堂、希沃品课</strong></div><div><span>辅助教学</span><strong>希沃管家、班级优化大师</strong></div><div><span>非教学软件</span><strong>WPS Office、浏览器等</strong></div></template><template v-else><div><span>游戏网址分类</span><strong>4399、7K7K、17173</strong></div><div><span>访问处置</span><strong>仅演示页面内切换</strong></div><div><span>真实拦截</span><strong>尚未接入网络策略</strong></div></template></div><template #footer><el-button @click="showInsightSettings = false">关闭</el-button></template></el-dialog>

    <el-dialog v-model="showCommandDialog" title="下发指令" width="520px"><el-alert type="info" :closable="false" class="dialog-alert" :title="`将发送到 ${selectedDevices.length} 台设备，指令落库后才会投递。`" /><el-form label-position="top"><el-form-item label="指令类型"><el-input v-model="commandForm.type" placeholder="例如 DEVICE_INFO、SCAN" /></el-form-item><el-form-item label="参数 JSON"><el-input v-model="commandForm.payload" type="textarea" :rows="5" spellcheck="false" /></el-form-item><el-form-item label="有效期（分钟）"><el-input-number v-model="commandForm.expiresMinutes" :min="1" :max="1440" /></el-form-item></el-form><template #footer><el-button @click="showCommandDialog = false">取消</el-button><el-button type="primary" @click="sendCommand">确认入队</el-button></template></el-dialog>
    <el-dialog v-model="showCommandDetail" title="指令执行结果" width="760px"><template v-if="selectedCommand"><div class="detail-list command-summary"><div><span>指令类型</span><strong>{{ selectedCommand.task?.type || '指令' }}</strong></div><div><span>来源</span><strong>{{ selectedCommand.task?.origin || 'LOCAL' }}</strong></div><div><span>创建时间</span><strong>{{ formatTime(selectedCommand.task?.created_at || selectedCommand.task?.createdAt) }}</strong></div><div><span>目标数量</span><strong>{{ selectedCommand.targets.length }} 台</strong></div></div><el-table :data="selectedCommand.targets" size="small"><el-table-column label="设备" min-width="180"><template #default="{ row }"><div class="command-cell"><strong>{{ deviceName(row.deviceId) }}</strong><small>{{ row.deviceId }}</small></div></template></el-table-column><el-table-column prop="seq" label="序号" width="80" /><el-table-column label="状态" width="120"><template #default="{ row }"><el-tag :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag></template></el-table-column><el-table-column label="执行时间" width="170"><template #default="{ row }">{{ formatTime(row.finishedAt || row.executingAt || row.deliveredAt) }}</template></el-table-column><el-table-column label="错误" min-width="160"><template #default="{ row }">{{ row.error || '—' }}</template></el-table-column></el-table></template></el-dialog>
    <el-dialog v-model="showGroupDialog" :title="editingGroup ? '编辑分组' : '新建分组'" width="460px"><el-form label-position="top"><el-form-item label="分组名称"><el-input v-model="groupForm.name" maxlength="128" show-word-limit /></el-form-item><el-form-item label="上级分组"><el-select v-model="groupForm.parentId" clearable placeholder="顶级分组"><el-option v-for="group in groups.filter((item) => item.id !== editingGroup?.id)" :key="group.id" :label="group.name" :value="group.id" /></el-select></el-form-item><el-form-item label="排序"><el-input-number v-model="groupForm.sort" :min="-100000" :max="100000" /></el-form-item></el-form><template #footer><el-button @click="showGroupDialog = false">取消</el-button><el-button type="primary" @click="saveGroup">保存分组</el-button></template></el-dialog>
    <el-dialog v-model="showUserDialog" :title="editingUser ? '编辑用户' : '新建用户'" width="480px"><el-form label-position="top"><el-form-item v-if="!editingUser" label="登录账号"><el-input v-model="userForm.username" autocomplete="off" /></el-form-item><el-form-item :label="editingUser ? '新密码（不修改则留空）' : '初始密码'"><el-input v-model="userForm.password" type="password" show-password autocomplete="new-password" /></el-form-item><el-form-item v-if="editingUser" label="显示名称"><el-input v-model="userForm.displayName" /></el-form-item><el-form-item label="角色"><el-select v-model="userForm.role"><el-option label="校级管理员" value="ADMIN" /><el-option label="运维人员" value="OPERATOR" /><el-option label="只读审计" value="AUDITOR" /><el-option label="教师报修" value="TEACHER" /></el-select></el-form-item><el-form-item v-if="editingUser" label="账号状态"><el-switch v-model="userForm.enabled" active-text="启用" inactive-text="停用" /></el-form-item></el-form><template #footer><el-button @click="showUserDialog = false">取消</el-button><el-button type="primary" @click="saveUser">保存用户</el-button></template></el-dialog>
    <el-drawer v-model="showDeviceDrawer" title="设备详情" size="420px"><template v-if="selectedDevice"><div class="detail-header"><span class="device-state large" :class="selectedDevice.online ? 'is-online' : 'is-offline'"></span><div><h3>{{ selectedDevice.name || selectedDevice.sn }}</h3><p>{{ selectedDevice.sn }}</p></div></div><div class="detail-list"><div><span>连接状态</span><strong>{{ selectedDevice.online ? '在线' : '离线' }}</strong></div><div><span>最近心跳</span><strong>{{ formatTime(selectedDevice.lastSeenAt) }}</strong></div><div><span>Agent 版本</span><strong>{{ selectedDevice.agentVersion || '暂无' }}</strong></div><div><span>协议版本</span><strong>{{ selectedDevice.protocolVersion || '暂无' }}</strong></div><div><span>设备分组</span><strong>{{ groupName(selectedDevice.groupId) }}</strong></div><div><span>能力</span><strong>{{ Array.isArray(selectedDevice.capabilities) ? selectedDevice.capabilities.join('、') : selectedDevice.capabilities || '暂无' }}</strong></div></div><el-button type="primary" class="full-button" @click="selectedDevices = [selectedDevice]; showDeviceDrawer = false; openCommandDialog"><Promotion /> 向此设备下发指令</el-button></template></el-drawer>
  </div>
</template>
