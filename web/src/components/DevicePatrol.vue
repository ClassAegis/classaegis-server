<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, FolderOpened, Refresh, Setting, VideoCamera, Monitor, ArrowRight, VideoPlay, VideoPause } from '@element-plus/icons-vue'
import PatrolScene from './patrol/PatrolScene.vue'
import PatrolRoomDialog from './patrol/PatrolRoomDialog.vue'
import PatrolRecords from './patrol/PatrolRecords.vue'
import PatrolPlans from './patrol/PatrolPlans.vue'
import { demoRooms, filterRooms, patrolTabs, watermarkText } from '../utils/patrol.js'
import { appendPatrolLog, appendPatrolRecord } from '../utils/patrol-session.js'
import { demoLessonDate, resolveLesson } from '../utils/timetable.js'
import { lessonDevices } from '../utils/lesson-devices.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, devices: { type: Array, default: () => [] }, groups: { type: Array, default: () => [] }, updatedAt: Number, loading: Boolean, session: { type: Object, required: true }, settings: { type: Object, required: true }, timetableState: { type: Object, required: true }, initialTab: { type: String, default: 'live' }, initialPlanId: String })
const emit = defineEmits(['open-device', 'refresh', 'open-settings', 'open-timetables', 'tab-change'])
const tab = ref(props.initialTab), query = ref(''), selectedGroup = ref(''), status = ref('all'), source = ref('camera')
const concurrency = ref(9), quality = ref('540p'), page = ref(1), subject = ref(''), teacher = ref(''), lessonPeriod = ref('current')
const selected = ref(null), rotating = ref(false), refreshed = ref(Date.now())
const watermark = computed(() => props.settings.watermark)
const watermarkNow = ref(Date.now())
const watermarkTimer = setInterval(() => { watermarkNow.value = Date.now() }, 1000)
onBeforeUnmount(() => clearInterval(watermarkTimer))
const watermarkValue = computed(() => watermarkText(watermark.value, '演示管理员', '手动巡视', watermarkNow.value))
const lessonDate = ref(demoLessonDate), lessonTime = ref('09:30')
const activeTimetable = computed(() => props.timetableState.plans.find(plan => plan.enabled))
const lessonContext = computed(() => props.demoMode ? resolveLesson(props.timetableState, lessonDate.value, lessonTime.value, lessonPeriod.value) : null)
const realLessons = ref(null), lessonError = ref('')
let lessonGeneration = 0, lessonBusy = false
async function loadRealLessons() {
  if (props.demoMode || tab.value !== 'lesson' || lessonBusy) return
  const generation = ++lessonGeneration, mode = lessonPeriod.value
  lessonBusy = true
  try {
    const result = await props.api(`/api/v1/ops/timetables/resolve?mode=${mode}`)
    if (generation === lessonGeneration && mode === lessonPeriod.value) { realLessons.value = result; lessonError.value = '' }
  } catch (e) { if (generation === lessonGeneration) { realLessons.value = null; lessonError.value = e.message } }
  finally { lessonBusy = false }
}
watch([tab, lessonPeriod], () => { realLessons.value = null; loadRealLessons() }, { immediate: true })
const lessonTimer = setInterval(loadRealLessons, 30000)
onBeforeUnmount(() => { ++lessonGeneration; clearInterval(lessonTimer) })
const rooms = computed(() => {
  const base = props.demoMode ? demoRooms : props.devices
  if (tab.value !== 'lesson') return base
  if (!props.demoMode) return lessonDevices(base, realLessons.value?.items || [])
  return base.flatMap(room => {
    const lesson = lessonContext.value?.lessons.find(row => row.roomId === room.id)
    return lesson ? [{ ...room, lesson: lesson.subject, teacher: lesson.teacher }] : []
  })
})
const lessonSubjects = computed(() => [...new Set(rooms.value.map(room => room.lesson).filter(Boolean))])
const lessonTeachers = computed(() => [...new Set(rooms.value.map(room => room.teacher).filter(Boolean))])
const groups = computed(() => props.demoMode ? [{ id: 'building-1', name: '一年级' }, { id: 'building-2', name: '二年级' }] : props.groups)
const filtered = computed(() => filterRooms(rooms.value, { query: query.value, group: selectedGroup.value, status: status.value, subject: tab.value === 'lesson' ? subject.value : '', teacher: tab.value === 'lesson' ? teacher.value : '' }))
const visibleRooms = computed(() => filtered.value.slice((page.value - 1) * concurrency.value, page.value * concurrency.value))
const online = computed(() => rooms.value.filter(room => room.online).length)
const gridStyle = computed(() => ({ '--patrol-columns': concurrency.value === 4 ? 2 : concurrency.value === 9 ? 3 : 4 }))
const records = computed(() => props.session.records), logs = computed(() => props.session.logs), recordPlan = ref(props.initialPlanId || '')
const allRooms = computed(() => props.demoMode ? demoRooms : props.devices)
let rotationTimer
watch([query, selectedGroup, status, concurrency, subject, teacher, lessonPeriod, lessonDate, lessonTime, tab], () => { page.value = 1 })
watch([lessonDate, lessonTime, lessonPeriod], () => { subject.value = ''; teacher.value = '' })
watch(filtered, () => { if ((page.value - 1) * concurrency.value >= filtered.value.length) page.value = 1 })
watch(tab, value => { stopRotation(); emit('tab-change', value) })
onBeforeUnmount(stopRotation)
function stopRotation() { clearInterval(rotationTimer); rotating.value = false }
function toggleRotation() {
  if (rotating.value) return stopRotation()
  rotating.value = true
  rotationTimer = setInterval(() => { page.value = page.value >= Math.max(1, Math.ceil(filtered.value.length / concurrency.value)) ? 1 : page.value + 1 }, 10000)
}
function log(type, room, content) {
  appendPatrolLog(props.session, { type, roomId: room.id, roomName: room.name || room.sn, content })
}
function openRoom(room) { selected.value = room; stopRotation(); if (props.demoMode) log('进入巡视', room, '进入教室巡视演示') }
function closeRoom() { if (props.demoMode && selected.value) log('结束巡视', selected.value, '结束教室巡视演示'); selected.value = null }
function addRecord(row) {
  if (!props.demoMode || !props.canWrite) return
  appendPatrolRecord(props.session, row)
}
function openRecords(planId) { recordPlan.value = planId; tab.value = 'records' }
function refresh() { refreshed.value = Date.now(); emit('refresh'); if (props.demoMode) ElMessage.info('已刷新演示视图，未连接真实画面') }
</script>

<template>
  <div class="patrol-v2">
    <div class="page-heading"><div><h1>{{ tab === 'lesson' ? '教学点播' : '设备巡视' }}</h1><p>从全校到一间教室，安静地了解每一堂课。</p></div><div class="patrol-heading-tools"><el-button @click="emit('open-settings', 'cameras')"><el-icon><VideoCamera /></el-icon>关联网络摄像头</el-button><el-button @click="emit('open-settings', 'watermark')"><el-icon><Setting /></el-icon>巡视设置</el-button></div></div>
    <div class="patrol-mode-notice"><span class="patrol-demo-dot"></span><span>{{ demoMode ? '前端交互演示 · 示意画面，计划与记录在本次会话内跨页保留，刷新或退出登录重置。' : '巡视媒体服务尚未接入；设备状态来自校内服务，当前展示前 100 台已加载设备。' }}</span></div>
    <nav class="page-tabbar patrol-tabs" aria-label="巡视功能"><button v-for="[key, name] in patrolTabs" :key="key" :class="{ active: tab === key }" :aria-current="tab === key ? 'page' : undefined" @click="tab = key">{{ name }}<span v-if="key === 'records' && records.length" class="tab-count">{{ records.length }}</span></button></nav>
    <template v-if="tab === 'live' || tab === 'lesson'">
      <div v-if="tab === 'lesson'" class="lesson-demand-bar"><div><strong>{{ demoMode ? lessonContext ? (lessonContext.upcoming ? '即将上课' : '当前课节') : '暂无课节' : realLessons?.items?.length ? '教室课程' : '暂无课节' }}</strong><span>{{ demoMode ? lessonContext ? lessonContext.multiProfile ? '多套作息 · 按教室实际时间匹配' : `${lessonContext.period.name} · ${lessonContext.period.start}—${lessonContext.period.end}` : '所选日期或时间没有可用课表' : realLessons?.planId ? `${realLessons.date} ${realLessons.time} · ${realLessons.zone}，按教室作息匹配` : '当前没有可用课程' }}</span><el-tag size="small" effect="plain">{{ demoMode ? activeTimetable?.name || '课表未启用' : realLessons?.planName || '课表未启用' }}</el-tag></div><el-radio-group v-model="lessonPeriod" size="small"><el-radio-button value="current">当前课节</el-radio-button><el-radio-button value="next">下节课</el-radio-button></el-radio-group></div>
      <div v-if="tab === 'lesson'" class="lesson-preview-clock"><span>{{ demoMode ? '演示查询时间' : '校园当前时间' }}</span><el-input v-if="demoMode" v-model="lessonDate" type="date" :disabled="!demoMode" aria-label="点播查询日期" /><el-input v-if="demoMode" v-model="lessonTime" type="time" :disabled="!demoMode" aria-label="点播查询时间" /><small>课间自动显示下一课节</small><el-button text type="primary" @click="emit('open-timetables')">管理课表 →</el-button></div>
      <el-alert v-if="tab === 'lesson' && lessonError" :title="lessonError" type="error" :closable="false" /><div class="patrol-workspace">
        <aside class="room-directory" aria-label="教室分组"><h2><el-icon><FolderOpened /></el-icon>教室目录</h2><button :class="{ active: !selectedGroup }" @click="selectedGroup = ''"><span>全部教室</span><small>{{ rooms.length }}</small></button><button v-for="group in groups" :key="group.id" :class="{ active: selectedGroup === group.id }" @click="selectedGroup = group.id"><span>{{ group.name }}</span><small>{{ rooms.filter(room => room.groupId === group.id).length }}</small></button><div class="directory-health"><span><i class="status-dot"></i>在线 {{ online }}</span><span><i class="status-dot is-muted"></i>离线 {{ rooms.length - online }}</span></div><p class="patrol-directory-tip">{{ tab === 'lesson' ? '按科目与授课人，快速找到想听的一堂课。' : '选择一间教室，查看多视角并记录巡视情况。' }}</p></aside>
        <section class="patrol-main">
          <div class="patrol-toolbar"><div class="source-tabs" role="group" aria-label="画面来源"><button :class="{ active: source === 'camera' }" :aria-pressed="source === 'camera'" @click="source = 'camera'"><el-icon><VideoCamera /></el-icon>摄像头</button><button :class="{ active: source === 'screen' }" :aria-pressed="source === 'screen'" @click="source = 'screen'"><el-icon><Monitor /></el-icon>设备画面</button></div><div class="patrol-filters"><el-input v-model="query" clearable placeholder="搜索教室 / 设备 / 老师" aria-label="搜索教室或设备"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-select v-model="status" aria-label="巡视设备状态"><el-option label="全部状态" value="all" /><el-option label="在线" value="online" /><el-option label="离线" value="offline" /></el-select></div></div>
          <div v-if="tab === 'lesson'" class="lesson-demand-filters"><el-select v-model="subject" clearable placeholder="全部科目" aria-label="点播科目"><el-option v-for="item in lessonSubjects" :key="item" :label="item" :value="item" /></el-select><el-select v-model="teacher" clearable placeholder="全部授课人" aria-label="点播授课人"><el-option v-for="item in lessonTeachers" :key="item" :label="item" :value="item" /></el-select><span>课程来自已启用排课计划。</span></div>
          <div class="patrol-subbar"><span>共 {{ filtered.length }} 间教室 <small>更新于 {{ new Date(demoMode ? refreshed : updatedAt || Date.now()).toLocaleTimeString('zh-CN', { hour12: false }) }}</small></span><div class="patrol-view-tools"><el-select v-model="quality" aria-label="巡视清晰度" title="仅调整演示清晰度标签"><el-option v-for="item in ['540p', '720p', '1080p']" :key="item" :label="item" :value="item" /></el-select><el-select v-model="concurrency" aria-label="并发画面数"><el-option v-for="count in [4, 9, 16, 20]" :key="count" :label="`${count} 画面`" :value="count" /></el-select><el-button text :type="rotating ? 'primary' : ''" :disabled="!demoMode || filtered.length <= concurrency" @click="toggleRotation"><el-icon><VideoPause v-if="rotating" /><VideoPlay v-else /></el-icon>{{ rotating ? '停止轮巡' : '轮巡' }}</el-button><el-button text :loading="loading" aria-label="刷新巡视视图" @click="refresh"><el-icon><Refresh /></el-icon></el-button></div></div>
          <div v-if="rotating" class="patrol-rotation-note">正在演示自动翻页，每 10 秒切换一组画面；进入教室后自动停止。</div>
          <div v-if="visibleRooms.length" class="patrol-scene-grid" :class="{ dense: concurrency >= 16 }" :style="gridStyle">
            <button v-for="room in visibleRooms" :key="room.id" class="patrol-tile" :aria-label="`巡视${room.name || room.sn}`" @click="openRoom(room)"><div class="patrol-tile-picture"><PatrolScene v-if="demoMode" :room="room" :source="source" :watermark="watermarkValue" :watermark-color="watermark.color" :offline="!room.online" /><div v-else class="patrol-live-placeholder"><el-icon><Monitor /></el-icon><span>{{ room.online ? '画面尚未接入' : '设备离线' }}</span></div><span class="patrol-tile-state"><i :class="{ online: room.online }"></i>{{ room.online ? '在线' : '离线' }}</span><span v-if="room.online" class="patrol-tile-hover"><el-icon><VideoPlay /></el-icon>进入教室</span></div><div class="patrol-tile-caption"><div><strong>{{ room.name || room.sn }}</strong><small>{{ tab === 'lesson' ? `${room.lesson || '无课表'} · ${room.teacher || '暂无授课人'}` : room.sn }}</small></div><el-icon><ArrowRight /></el-icon></div></button>
          </div><el-empty v-else description="没有匹配的教室或设备" />
          <div class="patrol-pagination"><small>{{ quality }}{{ demoMode ? ' · 示意画面，不改变真实码流' : ' · 待媒体接入' }}</small><el-pagination v-model:current-page="page" :page-size="concurrency" :total="filtered.length" layout="prev, pager, next" /></div>
        </section>
      </div>
    </template>
    <PatrolRecords v-else-if="tab === 'records' || tab === 'logs'" :key="tab" :rows="tab === 'records' ? records : logs" :initial-plan-id="recordPlan" :plans="session.plans" :logs="tab === 'logs'" :demo-mode="demoMode" @plan-change="recordPlan = $event" />
    <div v-show="tab === 'plans'"><PatrolPlans :demo-mode="demoMode" :can-write="canWrite" :rooms="allRooms" :session="session" :settings="settings" @open-settings="emit('open-settings', $event)" @open-records="openRecords" /></div>
    <PatrolRoomDialog :room="selected" :initial-source="source" :demo-mode="demoMode" :can-write="canWrite" :watermark="watermarkValue" :watermark-color="watermark.color" :records="records" @close="closeRoom" @record="addRecord" @inspect-device="emit('open-device', $event)" />
  </div>
</template>
