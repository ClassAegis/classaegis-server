<script setup>
import { computed, ref } from 'vue'
import InteractiveTrendChart from './InteractiveTrendChart.vue'
import { Cpu, DataLine, Histogram, Setting } from '@element-plus/icons-vue'
const props = defineProps({ demoMode: Boolean, softwareDays: Array, softwareUsage: Array, demoApps: Array, blockedDemoApps: Array })
const emit = defineEmits(['settings', 'toggle-app'])
const softwareChartMode = ref('bar')
const softwareSeries = computed(() => [
  { key: 'teaching', name: '教学', color: '#4b83ed' },
  { key: 'assisted', name: '辅助教学', color: '#42bba0' },
  { key: 'other', name: '非教学', color: '#efbf52' },
].map(series => ({ ...series, values: props.softwareUsage.map(day => day[series.key]) })))
</script>

<template>
<section class="insight-panel software-panel">
                <div class="insight-heading"><div><h2>软件使用情况</h2><p>日均使用时长 / 台 <span class="help-dot" title="按设备上报的软件运行时间汇总">?</span></p></div><div class="insight-tools"><div class="segmented-control"><button :class="{ active: softwareChartMode === 'bar' }" title="柱状图" :aria-pressed="softwareChartMode === 'bar'" aria-label="柱状图" @click="softwareChartMode = 'bar'"><el-icon><Histogram /></el-icon></button><button :class="{ active: softwareChartMode === 'line' }" title="折线图" :aria-pressed="softwareChartMode === 'line'" aria-label="折线图" @click="softwareChartMode = 'line'"><el-icon><DataLine /></el-icon></button></div><button class="icon-action" title="软件分类设置" aria-label="软件分类设置" @click="emit('settings')"><Setting /></button></div></div>
              <div v-if="demoMode" class="software-insight-content">
                <div class="software-chart-block"><div class="chart-caption"><span>近 7 日分类使用时长</span><small>分钟 / 台</small></div><InteractiveTrendChart title="软件分类使用时长" :labels="softwareDays" :series="softwareSeries" :mode="softwareChartMode" unit="分钟" /></div>
                <div class="software-ranking"><div class="ranking-title"><strong>昨日软件排行</strong><span>日均时长</span><span>使用设备</span></div><div v-for="(app, index) in demoApps" :key="app.name" class="software-rank-row"><span class="rank-index">{{ index + 1 }}</span><span class="app-mark" :class="`app-mark-${index % 5}`">{{ app.name.slice(0, 1) }}</span><span class="app-name"><strong>{{ app.name }}</strong><small>{{ app.category }}</small></span><span class="app-hours">{{ app.hours }}</span><span class="app-devices">{{ app.devices }}</span><el-switch :aria-label="`拦截 ${app.name}（演示）`" :model-value="blockedDemoApps.includes(app.name)" :disabled="!demoMode" size="small" inline-prompt active-text="拦" inactive-text="允" @change="emit('toggle-app', app.name)" /></div></div>
              </div>
              <div v-else class="analytics-empty"><Cpu /><strong>软件使用分析尚未接入</strong><span>软件运行时间和分类数据暂不可用。</span></div>
              <div v-if="demoMode" class="insight-recommendation"><span class="recommendation-mark"><Cpu /></span><p>“希沃管家”“希沃白板”“易课堂”日均使用时长较同期上升 <strong>10%</strong>；“班级优化大师”下降 10%。共 3 款新增软件，12 款非教学软件累计使用 12.3 小时。</p></div>
            </section>
</template>
