<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Cpu, Monitor, Promotion, Setting } from '@element-plus/icons-vue'
import InteractiveTrendChart from './InteractiveTrendChart.vue'

const props = defineProps({ demoMode: { type: Boolean, required: true } })
const emit = defineEmits(['open-devices'])
const showSettings = ref(false)
const teachingPeriods = reactive([{ start: '08:00', end: '12:00' }, { start: '14:00', end: '17:00' }])
const periodDraft = reactive([{ start: '08:00', end: '12:00' }, { start: '14:00', end: '17:00' }])
const activityLabels = ['00:00', '04:00', '08:00', '12:00', '16:00', '20:00', '24:00']
const activitySeries = [
  { key: 'previous', name: '前日', color: '#4a86ee', values: [17, 33, 63, 63, 47, 119, 34] },
  { key: 'yesterday', name: '昨日', color: '#42bba0', values: [0, 10, 103, 25, 73, 88, 0] },
]

const nonTeachingBands = computed(() => {
  const ranges = teachingPeriods
    .map(({ start, end }) => ({ start: timeMinutes(start), end: timeMinutes(end) }))
    .sort((a, b) => a.start - b.start)
  const bands = []
  let cursor = 0

  for (const range of ranges) {
    if (range.start > cursor) bands.push({ start: cursor, end: range.start })
    cursor = Math.max(cursor, range.end)
  }
  if (cursor < 1440) bands.push({ start: cursor, end: 1440 })

  return bands.map(({ start, end }) => ({
    start: start / 1440,
    end: end / 1440,
  }))
})

function timeMinutes(value) {
  const [hours, minutes] = String(value).split(':').map(Number)
  return (hours * 60) + minutes
}

function openSettings() {
  teachingPeriods.forEach((period, index) => Object.assign(periodDraft[index], period))
  showSettings.value = true
}

function saveSettings() {
  if (!props.demoMode) return
  if (periodDraft.some(({ start, end }) => !start || !end)) {
    ElMessage.warning('请为每个教学时段选择开始和结束时间')
    return
  }

  const ranges = periodDraft
    .map(({ start, end }) => ({ start: timeMinutes(start), end: timeMinutes(end) }))
    .sort((a, b) => a.start - b.start)

  if (ranges.some(({ start, end }) => start >= end)
    || ranges.some((range, index) => index > 0 && range.start < ranges[index - 1].end)) {
    ElMessage.warning('请检查时间范围，教学时段不能重叠或倒置')
    return
  }

  teachingPeriods.forEach((period, index) => Object.assign(period, periodDraft[index]))
  showSettings.value = false
  ElMessage.success('教学时段已应用于本次演示')
}
</script>

<template>
  <section class="insight-panel device-usage-panel">
    <div class="insight-heading">
      <div>
        <h2>设备使用情况</h2>
        <p>活跃趋势与开机时长 <span class="help-dot" title="按设备在各时段的活跃情况汇总">?</span></p>
      </div>
      <button
        class="icon-action"
        title="教学时段设置"
        aria-label="教学时段设置"
        @click="openSettings"
      ><el-icon><Setting /></el-icon></button>
    </div>

    <div v-if="demoMode" class="device-insight-content">
      <div class="activity-chart-block">
        <div class="chart-caption"><span>全天设备活跃趋势</span><small>活跃设备 / 台</small></div>
        <InteractiveTrendChart title="设备活跃趋势" :labels="activityLabels" :series="activitySeries" :bands="nonTeachingBands"><template #note><em>灰色为非教学时段</em></template></InteractiveTrendChart>
      </div>

      <div class="duration-chart-block">
        <div class="chart-caption"><span>开机时长分布</span><small>昨日 · 100 台抽样</small></div>
        <div class="duration-chart">
          <div class="duration-donut" role="img" aria-label="开机时长分布：60台正常、20台1至2小时、12台2至3小时、8台超过3小时"></div>
          <div class="duration-breakdown">
            <div><i class="duration-normal"></i><span>正常</span><strong>60 台</strong><small>60%</small></div>
            <div><i class="duration-one"></i><span>1–2 小时</span><strong>20 台</strong><small>20%</small></div>
            <div><i class="duration-two"></i><span>2–3 小时</span><strong>12 台</strong><small>12%</small></div>
            <div><i class="duration-three"></i><span>超 3 小时</span><strong>8 台</strong><small>8%</small></div>
          </div>
        </div>
      </div>
    </div>
    <div v-else class="analytics-empty">
      <Monitor />
      <strong>设备使用分析尚未接入</strong>
      <span>当前可查看在线状态和最近心跳。</span>
    </div>

    <div v-if="demoMode" class="insight-recommendation">
      <span class="recommendation-mark"><Cpu /></span>
      <p>建议结合灰色非教学时段复核设备活动趋势，并检查教学时段配置。</p>
      <button @click="openSettings">设置 <el-icon><Promotion /></el-icon></button>
      <button @click="emit('open-devices')">设备管理 <el-icon><Promotion /></el-icon></button>
    </div>

    <el-dialog v-model="showSettings" title="教学时段设置" width="520px">
      <el-alert v-if="demoMode" title="演示设置仅保存在当前页面，不会下发到设备" type="info" :closable="false" />
      <div class="insight-settings-preview">
        <template v-if="demoMode">
          <div v-for="(period, index) in periodDraft" :key="index" class="period-editor">
            <span>教学时段 {{ index + 1 }}</span>
            <el-time-picker v-model="period.start" :clearable="false" format="HH:mm" value-format="HH:mm" placeholder="开始时间" />
            <span class="period-separator">至</span>
            <el-time-picker v-model="period.end" :clearable="false" format="HH:mm" value-format="HH:mm" placeholder="结束时间" />
          </div>
          <small class="settings-note">其余时间按非教学时段统计。</small>
        </template>
        <template v-else>
          <div><span>教学时段</span><strong>服务端配置尚未接入</strong></div>
          <div><span>非教学时段</span><strong>其余时间</strong></div>
        </template>
      </div>
      <template #footer>
        <el-button @click="showSettings = false">取消</el-button>
        <el-button v-if="demoMode" type="primary" @click="saveSettings">保存演示设置</el-button>
      </template>
    </el-dialog>
  </section>
</template>
