<script setup>
import { computed } from 'vue'
import { Document, ArrowRight, Monitor, CircleCheck, Warning } from '@element-plus/icons-vue'
const props = defineProps({ demoMode: Boolean, username: String, weekdayLabel: String, deviceCount: Number, onlineCount: Number, offlineCount: Number })
const emit = defineEmits(['open-devices', 'open-weekly-report'])
const onlineRate = computed(() => props.deviceCount ? (props.onlineCount / props.deviceCount * 100).toFixed(1) : '0.0')
</script>
<template>
  <section class="campus-summary" aria-label="校园设备摘要">
    <div class="summary-intro"><div><h2>你好，{{ demoMode ? '校园管理员' : username }}</h2><p>今天是{{ weekdayLabel }}，以下是校园设备的运行情况。</p></div><span class="summary-period">{{ demoMode ? '示例快照' : '当前状态' }}</span></div>
    <div class="summary-grid">
      <button class="summary-stat" @click="emit('open-devices', 'all')"><span><el-icon><Monitor /></el-icon>纳管设备</span><strong>{{ deviceCount }}<small>台</small></strong><p>全校设备统一管理 <el-icon><ArrowRight /></el-icon></p></button>
      <button class="summary-stat" @click="emit('open-devices', 'online')"><span><el-icon><CircleCheck /></el-icon>当前在线</span><strong>{{ onlineCount }}<small>台</small></strong><p><i class="status-dot"></i>在线率 {{ onlineRate }}% <el-icon><ArrowRight /></el-icon></p></button>
      <button class="summary-stat attention-stat" @click="emit('open-devices', 'offline')"><span><el-icon><Warning /></el-icon>离线设备</span><strong>{{ offlineCount }}<small>台</small></strong><p>查看最近心跳与状态 <el-icon><ArrowRight /></el-icon></p></button>
      <button class="summary-report" @click="emit('open-weekly-report')"><span class="report-icon"><el-icon><Document /></el-icon></span><span><strong>校园运营周报</strong><small>设备使用与运行情况回顾</small><b>查看本周报告 <el-icon><ArrowRight /></el-icon></b></span></button>
    </div>
  </section>
</template>
