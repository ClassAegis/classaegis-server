<script setup>
import { computed, ref, watch } from 'vue'
import { Download, Search } from '@element-plus/icons-vue'
import { downloadFile, recordTypes } from '../../utils/patrol.js'
import { campusTime, filterPatrolRecords } from '../../utils/patrol-session.js'
const props = defineProps({ rows: Array, logs: Boolean, demoMode: Boolean, plans: { type: Array, default: () => [] }, initialPlanId: { type: String, default: '' } })
const emit = defineEmits(['plan-change'])
const query = ref(''), kind = ref(''), dates = ref([]), selected = ref([]), detail = ref(null), page = ref(1)
const roomId = ref(''), planId = ref(props.initialPlanId), origin = ref(''), table = ref(null)
const filtered = computed(() => filterPatrolRecords(props.rows || [], { query: query.value, type: kind.value, roomId: roomId.value, planId: planId.value, origin: origin.value, dates: dates.value }))
const visible = computed(() => filtered.value.slice((page.value - 1) * 8, page.value * 8))
const rooms = computed(() => [...new Map((props.rows || []).map(row => [row.roomId, row.roomName])).entries()])
const plans = computed(() => {
  const entries = new Map(props.plans.map(plan => [plan.id, plan.name]))
  for (const row of props.rows || []) if (row.planId && !entries.has(row.planId)) entries.set(row.planId, `${row.planName || '巡视计划'}（已删除）`)
  if (planId.value && !entries.has(planId.value)) entries.set(planId.value, '历史计划（无记录）')
  return [...entries.entries()]
})
const types = computed(() => props.logs ? ['进入巡视', '结束巡视', '计划跳过', ...recordTypes] : recordTypes)
watch(() => props.initialPlanId, value => { planId.value = value })
watch(planId, value => emit('plan-change', value))
watch([query, kind, roomId, planId, origin, dates], () => { page.value = 1 }, { deep: true })
watch(filtered, () => { page.value = Math.min(page.value, Math.max(1, Math.ceil(filtered.value.length / 8))) })
watch(visible, () => { selected.value = []; table.value?.clearSelection() })
function reset() { query.value = ''; kind.value = ''; roomId.value = ''; planId.value = ''; origin.value = ''; dates.value = [] }
function exportRows() {
  const ids = new Set(selected.value.map(row => row.id))
  const rows = visible.value.filter(row => ids.has(row.id))
  if (!props.demoMode || !rows.length) return
  downloadFile('classaegis-demo-patrol-records.json', JSON.stringify({ demo: true, exportedAt: new Date().toISOString(), description: '仅前端样例；录制项不包含视频', records: rows }, null, 2))
}
function imageUrl(row) { return row.image ? `data:image/svg+xml;charset=utf-8,${encodeURIComponent(row.image)}` : '' }
</script>

<template>
  <section class="patrol-records">
    <div class="patrol-section-title"><div><h2>{{ logs ? '巡视日志' : '巡视记录' }}</h2><p>{{ logs ? '查看进入教室、结束巡视及各项操作的演示轨迹。' : '集中查看截图、录制信息、备注、消息与教学评价。' }}</p></div><el-button :disabled="!demoMode || !selected.length" @click="exportRows"><el-icon><Download /></el-icon>导出所选 {{ selected.length || '' }}</el-button></div>
    <div class="patrol-record-filters patrol-session-filters"><el-input v-model="query" clearable placeholder="搜索教室、计划或内容" aria-label="搜索巡视记录"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-select v-model="kind" clearable placeholder="全部类型" aria-label="巡视记录类型"><el-option v-for="type in types" :key="type" :label="type" :value="type" /></el-select>
      <el-select v-model="roomId" clearable placeholder="全部教室" aria-label="记录教室"><el-option v-for="[id, name] in rooms" :key="id" :label="name" :value="id" /></el-select>
      <el-select v-model="origin" clearable placeholder="全部来源" aria-label="记录来源"><el-option label="手动巡视" value="manual" /><el-option label="自动巡视计划" value="plan" /></el-select>
      <el-select v-model="planId" clearable placeholder="全部计划" aria-label="记录计划"><el-option v-for="[id, name] in plans" :key="id" :label="name" :value="id" /></el-select>
      <el-date-picker v-model="dates" type="daterange" start-placeholder="开始日期" end-placeholder="结束日期" range-separator="至" /><el-button text @click="reset">重置筛选</el-button></div>
    <div class="patrol-table-scroll"><el-table ref="table" :data="visible" row-key="id" @selection-change="selected = $event">
      <el-table-column type="selection" width="42" :reserve-selection="false" />
      <el-table-column prop="roomName" label="教室" min-width="130" />
      <el-table-column prop="type" label="类型" width="110"><template #default="{ row }"><span class="record-kind">{{ row.type }}</span></template></el-table-column>
      <el-table-column label="来源 / 计划" min-width="165"><template #default="{ row }"><span>{{ row.planId ? '自动巡视计划' : '手动巡视' }}</span><small v-if="row.planId" class="patrol-plan-secondary">{{ row.planName }}</small></template></el-table-column>
      <el-table-column prop="content" label="记录内容" min-width="235" show-overflow-tooltip />
      <el-table-column prop="operator" label="巡视人" width="115" />
      <el-table-column label="校园时间" width="175"><template #default="{ row }">{{ campusTime(row.at) }}</template></el-table-column>
      <el-table-column width="80" label="操作" fixed="right"><template #default="{ row }"><el-button text type="primary" @click="detail = row">详情</el-button></template></el-table-column>
      <template #empty><el-empty :description="demoMode ? '暂无符合条件的演示记录' : '巡视记录服务尚未接入'" /></template>
    </el-table></div>
    <div class="patrol-pagination"><small>{{ filtered.length }} 条 · {{ demoMode ? '会话内保留最近 200 条；翻页或筛选后清空勾选' : '未接入记录服务，不显示样例' }}</small><el-pagination v-model:current-page="page" :page-size="8" :total="filtered.length" layout="prev, pager, next" /></div>
  </section>
  <el-drawer :model-value="Boolean(detail)" :title="detail?.type || '巡视详情'" size="470px" class="patrol-record-drawer" @close="detail = null">
    <dl v-if="detail?.planId" class="patrol-detail-list"><dt>计划</dt><dd>{{ detail.planName }}</dd><dt>执行标识</dt><dd>{{ detail.runId }}</dd><dt>模拟时长</dt><dd>{{ detail.duration || '—' }} 秒</dd><dt>清晰度 / 保留</dt><dd>{{ detail.quality || '—' }} / {{ detail.retention || '—' }} 天</dd><dt>水印快照</dt><dd>{{ detail.watermark || '未设置' }}</dd><dt>校园时间</dt><dd>{{ campusTime(detail.at) }}</dd></dl>
    <template v-if="detail"><el-tag type="warning" effect="plain">前端演示记录</el-tag><dl class="patrol-detail-list"><dt>教室</dt><dd>{{ detail.roomName }}</dd><dt>巡视人</dt><dd>{{ detail.operator }}</dd><dt>记录时间</dt><dd>{{ new Date(detail.at).toLocaleString('zh-CN', { hour12: false }) }}</dd><dt v-if="detail.mode">消息方式</dt><dd v-if="detail.mode">{{ detail.mode }}</dd><dt v-if="detail.score">评分</dt><dd v-if="detail.score">{{ detail.score }} / 5</dd><dt>内容</dt><dd>{{ detail.content }}</dd></dl><img v-if="detail.image" :src="imageUrl(detail)" class="patrol-capture-preview" alt="巡视示意截图" /><el-button v-if="detail.image" @click="downloadFile('classaegis-demo-capture.svg', detail.image, 'image/svg+xml;charset=utf-8')">下载示意截图</el-button><el-alert v-if="detail.type === '巡视录制'" title="这是模拟录制时长记录，未生成真实视频。" type="info" :closable="false" /></template>
  </el-drawer>
</template>
