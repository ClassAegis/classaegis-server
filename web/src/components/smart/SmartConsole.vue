<script setup>
import { computed, defineAsyncComponent, provide } from 'vue'
import { ElMessage } from 'element-plus'
import { smartPages } from '../../utils/smart-workspace.js'
const props = defineProps({ page: String, state: Object, demoMode: Boolean, canWrite: Boolean, isAdmin: Boolean, username: String, devices: Array, api: Function })
const emit = defineEmits(['navigate'])
const page = computed(() => smartPages.find(p => p.id === props.page))
const connected = computed(() => !props.demoMode && ['school-calendar', 'work-orders', 'preflight', 'approvals', 'asset-lifecycle',
  'automation', 'policy-history', 'resource-cache'].includes(props.page))
const views = {
  automation: defineAsyncComponent(() => import('./AutomationPage.vue')),
  'policy-history': defineAsyncComponent(() => import('./PolicyHistoryPage.vue')),
  'work-orders': defineAsyncComponent(() => import('./WorkOrdersPage.vue')),
  'school-calendar': defineAsyncComponent(() => import('./CalendarPage.vue')),
  preflight: defineAsyncComponent(() => import('./PreflightPage.vue')),
  'asset-lifecycle': defineAsyncComponent(() => import('./LifecyclePage.vue')),
  'resource-cache': defineAsyncComponent(() => import('./CachePage.vue')),
  identity: defineAsyncComponent(() => import('./IdentityPage.vue')),
  approvals: defineAsyncComponent(() => import('./ApprovalsPage.vue')),
}
const liveViews = {
  automation: defineAsyncComponent(() => import('./AutomationLive.vue')),
  'policy-history': defineAsyncComponent(() => import('./PolicyHistoryLive.vue')),
  'resource-cache': defineAsyncComponent(() => import('./ResourceCacheLive.vue')),
  preflight: defineAsyncComponent(() => import('./PreflightLive.vue')),
  approvals: defineAsyncComponent(() => import('./BatchApprovalsLive.vue')),
}
const ctx = {
  state: props.state,
  get devices() { return props.demoMode ? props.state.devices : props.devices || [] },
  get editable() { return (props.demoMode || connected.value) && props.canWrite && (props.page !== 'identity' || props.isAdmin) },
  api: (path, options) => props.api(path, options),
  get isAdmin() { return props.isAdmin },
  get demoMode() { return props.demoMode }, get username() { return props.username },
  navigate: id => emit('navigate', id),
  async act(fn, message = '本次演示会话已更新') {
    if (!ctx.editable) return ElMessage.warning('当前入口不能保存或执行此操作')
    try { const result = await fn(); ElMessage.success(message); return result } catch (e) { ElMessage.error(e.message); return false }
  },
}
provide('smart-console',ctx)
</script>
<template>
  <div class="smart-page">
    <div class="page-heading"><div><h1>{{ page.label }}</h1><p>{{ page.description }}</p></div><el-tag effect="plain" :type="connected ? 'success' : demoMode ? 'warning' : 'info'">{{ connected ? '校内服务' : demoMode ? '会话演示' : '待接入后台' }}</el-tag></div>
    <div v-if="!connected" class="smart-boundary"><span class="smart-boundary-dot" />{{ demoMode ? '设置与流程仅在本次会话演示，刷新重置；不下发设备指令。' : '当前提供功能预览，尚未接入服务端。' }}</div>
    <KeepAlive :max="9"><component :is="(!demoMode && liveViews[props.page]) || views[props.page]" :key="props.page" /></KeepAlive>
  </div>
</template>
