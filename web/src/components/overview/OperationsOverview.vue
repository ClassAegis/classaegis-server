<script setup>
import { CircleCheck, Cloudy, Monitor, Promotion, Tickets } from '@element-plus/icons-vue'
import { formatRelativeTime, formatTimestamp } from '../../utils/datetime.js'

const props = defineProps({
  summary: { type: Object, required: true },
  cloud: { type: Object, required: true },
  devices: { type: Array, required: true },
  groups: { type: Array, required: true },
  alerts: { type: Array, required: true },
  commands: { type: Array, required: true },
})

const emit = defineEmits(['open-view', 'open-alert', 'open-device', 'open-command'])

function groupName(id) {
  return props.groups.find((group) => group.id === id)?.name || '未分组'
}

function statusLabel(status) {
  return { PENDING: '待投递', DELIVERED: '已投递', EXECUTING: '执行中', SUCCESS: '成功', FAILED: '失败', EXPIRED: '过期' }[status] || status || '未知'
}

function statusType(status) {
  return { PENDING: 'warning', DELIVERED: 'info', EXECUTING: '', SUCCESS: 'success', FAILED: 'danger', EXPIRED: 'info' }[status] || 'info'
}

function cloudLabel(state) {
  return { REGISTERED: '已连接', ONLINE: '在线', OFFLINE: '离线', UNREGISTERED: '未注册', AUTH_FAILED: '认证失败' }[state] || state || '未知'
}

function cloudType(state) {
  return ['REGISTERED', 'ONLINE'].includes(state) ? 'success' : state === 'OFFLINE' ? 'warning' : 'danger'
}
</script>

<template>
  <section class="operations-overview" aria-label="校内运行状态">
    <div class="overview-heading">
      <div>
        <div class="eyebrow">校内服务状态</div>
        <h1>设备连接与指令服务</h1>
        <p>截至 {{ formatTimestamp(summary.generatedAt) }} · 设备离线时指令仍保留在校内队列</p>
      </div>
      <div class="welcome-actions">
        <el-button type="primary" @click="emit('open-view', 'commands')"><Promotion /> 下发指令</el-button>
        <el-button @click="emit('open-view', 'devices')"><Monitor /> 设备管理</el-button>
      </div>
    </div>

    <div class="overview-main-grid">
      <section class="overview-section device-overview">
        <div class="overview-section-head">
          <div><span class="section-kicker">设备健康</span><h2>终端在线情况</h2><p>查看设备最近心跳、在线状态与所属分组。</p></div>
          <button class="text-link" @click="emit('open-view', 'devices')">全部设备 <el-icon><Promotion /></el-icon></button>
        </div>
        <div class="overview-device-list">
          <button v-for="device in devices.slice(0, 4)" :key="device.id" class="overview-device-row" @click="emit('open-device', device)">
            <span class="device-state" :class="device.online ? 'is-online' : 'is-offline'"></span>
            <span class="overview-device-name"><strong>{{ device.name || device.sn }}</strong><small>{{ device.sn }} · {{ groupName(device.groupId) }}</small></span>
            <el-tag size="small" :type="device.online ? 'success' : 'info'" effect="plain">{{ device.online ? '在线' : '离线' }}</el-tag>
            <time>{{ formatRelativeTime(device.lastSeenAt) }}</time>
          </button>
          <div v-if="!devices.length" class="overview-empty">暂无设备记录</div>
        </div>
      </section>

      <section class="overview-section attention-section">
        <div class="overview-section-head"><div><span class="section-kicker">优先处理</span><h2>运行提醒</h2><p>按影响优先级整理当前待处理事项。</p></div><span class="attention-count" :class="{ calm: !alerts.length }">{{ alerts.length ? `${alerts.length} 项` : '正常' }}</span></div>
        <div v-if="alerts.length" class="attention-list">
          <button v-for="(alert, index) in alerts" :key="alert.title" class="attention-item" :class="`attention-${alert.tone}`" @click="emit('open-alert', alert)">
            <span class="attention-index">{{ String(index + 1).padStart(2, '0') }}</span><span class="attention-copy"><strong>{{ alert.title }}</strong><small>{{ alert.detail }}</small></span><span class="attention-action">{{ alert.action }} <el-icon><Promotion /></el-icon></span>
          </button>
        </div>
        <div v-else class="attention-clear"><CircleCheck /><div><strong>当前没有需要优先处理的事项</strong><span>设备、指令和云同步队列运行正常。</span></div></div>
        <div class="attention-foot"><span>本地操作不依赖云端连接</span><button @click="emit('open-view', 'audit')">查看审计记录 <el-icon><Promotion /></el-icon></button></div>
      </section>
    </div>

    <div class="overview-bottom-grid">
      <section class="overview-section recent-command-section">
        <div class="overview-section-head"><div><span class="section-kicker">指令执行</span><h2>最近指令</h2></div><button class="text-link" @click="emit('open-view', 'commands')">指令中心 <el-icon><Promotion /></el-icon></button></div>
        <div v-if="commands.length" class="recent-command-list">
          <button v-for="command in commands" :key="command.id || command.taskId" class="recent-command-row" @click="emit('open-command', command)">
            <span class="command-type-mark"><Tickets /></span><span class="recent-command-copy"><strong>{{ command.type || command.commandType || '指令' }}</strong><small>{{ formatTimestamp(command.createdAt) }} · {{ command.targets }} 台设备</small></span><el-tag size="small" :type="statusType(command.status)" effect="light">{{ statusLabel(command.status) }}</el-tag>
          </button>
        </div>
        <div v-else class="overview-empty">暂无指令记录</div>
      </section>
      <section class="overview-section sync-section">
        <div class="overview-section-head"><div><span class="section-kicker">云端同步</span><h2>数据链路</h2></div><el-tag :type="cloudType(cloud.connectionState)" effect="light">{{ cloudLabel(cloud.connectionState) }}</el-tag></div>
        <div class="sync-summary"><div><span>最近成功</span><strong>{{ formatTimestamp(cloud.lastSuccessAt) }}</strong></div><div><span>队列积压</span><strong>{{ cloud.pendingOutbox }}<small> 条</small></strong></div><div><span>隔离记录</span><strong :class="{ 'text-danger': cloud.isolatedCount }">{{ cloud.isolatedCount }}</strong></div></div>
        <button class="sync-link" @click="emit('open-view', 'cloud')"><Cloudy />查看连接详情与重试记录 <el-icon><Promotion /></el-icon></button>
      </section>
    </div>
  </section>
</template>
