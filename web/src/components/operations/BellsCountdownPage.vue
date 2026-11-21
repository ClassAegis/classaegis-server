<script setup>
import { computed, onBeforeUnmount, onDeactivated, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Upload } from '@element-plus/icons-vue'
import DraftNotice from './DraftNotice.vue'
import DevicePicker from '../campus/DevicePicker.vue'
import { copy, validateDraft, weekdays, countdownDays } from '../../utils/operations-workspace.js'
import { bytesLabel } from './useOperations.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, workspace: Object })
const tab = ref('bells'), editorOpen = ref(false), editingKind = ref('bells'), form = reactive({}), selected = ref([]), error = ref(''), audioInput = ref(null), player = ref(null), playing = ref(null), preview = ref(null), previewOpen = ref(false)
const names = { bells: '铃声计划', countdowns: '倒计日' }
const rows = computed(() => props.workspace[tab.value])
function edit(kind, row) {
  editingKind.value = kind; error.value = ''
  Object.keys(form).forEach(k => delete form[k])
  Object.assign(form, row ? copy(row) : kind === 'bells' ? { id: '', name: '', enabled: false, audioId: '', days: [1,2,3,4,5], time: '08:00', volume: 60, loops: 1, deviceIds: [] } : { id: '', name: '', date: '', text: '', color: '#3478ed', enabled: false, deviceIds: [] })
  selected.value = form.deviceIds.map(id => ({ id, name: props.workspace.assets.find(a => a.id === id)?.name || id })); editorOpen.value = true
}
function save() {
  if (!props.canWrite) return
  const value = { ...copy(form), deviceIds: selected.value.map(d => d.id) }
  error.value = validateDraft(editingKind.value, value)
  if (editingKind.value === 'bells' && !props.workspace.audio.some(a => a.id === value.audioId)) error.value = '铃声素材不存在，请先添加本地音频'
  if (error.value) return
  const list = props.workspace[editingKind.value], row = list.find(r => r.id === value.id)
  if (row) Object.assign(row, value); else list.unshift({ ...value, id: crypto.randomUUID() })
  editorOpen.value = false; ElMessage.success('设置已保存至本次会话，未下发到终端')
}
function addAudio(event) {
  const file = event.target.files?.[0]; event.target.value = ''; if (!file || !props.canWrite) return
  if (!/\.(mp3|wav|ogg|m4a)$/i.test(file.name) || !file.size || file.size > 30 * 1048576) return ElMessage.error('请选择非空MP3/WAV/OGG/M4A音频，最大30MiB')
  props.workspace.audio.unshift({ id: crypto.randomUUID(), name: file.name, size: file.size, url: URL.createObjectURL(file) }); ElMessage.success('音频已添加到本次会话，可本机试听；未上传')
}
async function remove(kind, row) {
  if (!props.canWrite) return
  if (kind === 'audio' && props.workspace.bells.some(b => b.audioId === row.id)) return ElMessage.warning('该铃声已被计划引用，请先更换或删除计划')
  try { await ElMessageBox.confirm(`移除“${row.name}”？`, '移除设置') } catch { return }
  if (kind === 'audio') { if (playing.value?.id === row.id) { player.value?.pause(); playing.value = null }; URL.revokeObjectURL(row.url) }
  const list = props.workspace[kind]; list.splice(list.indexOf(row), 1)
}
function listen(row) { player.value?.pause(); playing.value = row }
function audioError() { ElMessage.error('此音频无法解码，请换用浏览器支持的格式') }
function show(row) { preview.value = copy(row); previewOpen.value = true }
function toggle(row, value) {
  if (!props.canWrite) return
  const kind = tab.value
  const message = validateDraft(kind, { ...row, enabled: value })
  if (value && (message || (kind === 'bells' && !props.workspace.audio.some(a => a.id === row.audioId)))) return ElMessage.warning(message || '请先编辑计划并选择铃声素材')
  row.enabled = value; ElMessage.success('已更新草稿开关，不会自动播放或显示')
}
onDeactivated(() => player.value?.pause())
onBeforeUnmount(() => player.value?.pause())
</script>
<template>
  <div class="ops-page"><header class="page-heading"><div><h1>打铃与倒计日</h1><p>安排上下课铃声、听力播放时段和教室倒计日展示。</p></div><el-button v-if="tab !== 'audio'" type="primary" :disabled="!canWrite" @click="edit(tab)"><el-icon><Plus /></el-icon>新增{{ names[tab] }}</el-button><el-button v-else type="primary" :disabled="!canWrite" @click="audioInput.click()"><el-icon><Upload /></el-icon>添加本地音频</el-button></header>
    <DraftNotice :demo-mode="demoMode" />
    <div v-if="!demoMode" class="ops-inline"><a href="?action=bell#schedules">管理正式打铃计划</a></div>
    <div class="ops-metrics"><div><span>铃声计划</span><strong>{{ workspace.bells.length }} <small>项</small></strong></div><div><span>本地音频</span><strong>{{ workspace.audio.length }} <small>个</small></strong></div><div><span>倒计日</span><strong>{{ workspace.countdowns.length }} <small>项</small></strong></div></div>
    <el-tabs v-model="tab"><el-tab-pane label="铃声时间表" name="bells" /><el-tab-pane label="铃声与听力素材" name="audio" /><el-tab-pane label="倒计日展示" name="countdowns" /></el-tabs>
    <section class="ops-panel"><div class="ops-toolbar"><p>{{ tab === 'bells' ? '校园时区 Asia/Shanghai；这里只保存计划草稿，不会到点播放。' : tab === 'audio' ? '音频仅在本机试听，刷新后需要重新选择，不会上传。' : '按校园日期计算剩余天数，可先预览终端展示样式。' }}</p></div>
      <el-table v-if="tab === 'bells'" :data="rows" empty-text="暂无铃声计划"><el-table-column label="计划 / 素材" min-width="240"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ workspace.audio.find(a => a.id === row.audioId)?.name || '待选择铃声素材' }}</small></template></el-table-column><el-table-column label="响铃时间" min-width="170"><template #default="{ row }">{{ row.time }}<small class="ops-secondary">周{{ row.days.map(d => weekdays[d-1]).join('、') }}</small></template></el-table-column><el-table-column label="播放设置" min-width="150"><template #default="{ row }">音量 {{ row.volume }}% · {{ row.loops }} 遍<small class="ops-secondary">{{ row.deviceIds.length }} 台设备</small></template></el-table-column><el-table-column label="草稿开关" width="100"><template #default="{ row }"><el-switch :model-value="row.enabled" :disabled="!canWrite" :aria-label="row.name + '草稿开关'" @change="value => toggle(row, value)" /></template></el-table-column><el-table-column label="操作" width="140"><template #default="{ row }"><el-button link type="primary" :disabled="!canWrite" @click="edit('bells', row)">编辑</el-button><el-button link type="danger" :disabled="!canWrite" @click="remove('bells', row)">删除</el-button></template></el-table-column></el-table>
      <template v-else-if="tab === 'audio'"><input ref="audioInput" type="file" accept=".mp3,.wav,.ogg,.m4a,audio/*" hidden @change="addAudio" /><el-table :data="rows" empty-text="暂无音频，添加本地铃声或听力素材"><el-table-column prop="name" label="音频名称" min-width="230" /><el-table-column label="大小" width="120"><template #default="{ row }">{{ bytesLabel(row.size) }}</template></el-table-column><el-table-column label="存储状态" min-width="150"><template #default>本次会话 · 未上传</template></el-table-column><el-table-column label="操作" width="170"><template #default="{ row }"><el-button link type="primary" @click="listen(row)">本机试听</el-button><el-button link type="danger" :disabled="!canWrite" @click="remove('audio', row)">移除</el-button></template></el-table-column></el-table><div v-if="playing" class="ops-audio-player"><span>{{ playing.name }} · 点击播放器播放</span><audio ref="player" :src="playing.url" controls preload="metadata" @error="audioError" /></div></template>
      <el-table v-else :data="rows" empty-text="暂无倒计日"><el-table-column prop="name" label="标题" min-width="180" /><el-table-column prop="date" label="目标日期" width="140" /><el-table-column label="剩余天数" min-width="140"><template #default="{ row }">{{ countdownDays(row.date) < 0 ? '已结束' : countdownDays(row.date) === 0 ? '就是今天' : countdownDays(row.date) + ' 天' }}</template></el-table-column><el-table-column label="展示范围" width="110"><template #default="{ row }">{{ row.deviceIds.length }} 台设备</template></el-table-column><el-table-column label="草稿开关" width="100"><template #default="{ row }"><el-switch :model-value="row.enabled" :disabled="!canWrite" :aria-label="row.name + '草稿开关'" @change="value => toggle(row, value)" /></template></el-table-column><el-table-column label="操作" width="190"><template #default="{ row }"><el-button link type="primary" @click="show(row)">预览</el-button><el-button link :disabled="!canWrite" @click="edit('countdowns', row)">编辑</el-button><el-button link type="danger" :disabled="!canWrite" @click="remove('countdowns', row)">删除</el-button></template></el-table-column></el-table>
    </section>
    <el-dialog v-model="editorOpen" destroy-on-close :title="(form.id ? '编辑' : '新增') + names[editingKind]" width="720px" :close-on-click-modal="false"><el-form label-position="top"><el-form-item label="名称"><el-input v-model="form.name" maxlength="80" /></el-form-item>
      <template v-if="editingKind === 'bells'"><div class="ops-form-grid"><el-form-item label="铃声 / 听力素材"><el-select v-model="form.audioId" placeholder="先在素材页添加本地音频"><el-option v-for="a in workspace.audio" :key="a.id" :label="a.name" :value="a.id" /></el-select></el-form-item><el-form-item label="响铃时间"><el-time-picker v-model="form.time" value-format="HH:mm" format="HH:mm" :clearable="false" /></el-form-item></div><el-form-item label="执行星期"><el-checkbox-group v-model="form.days"><el-checkbox v-for="(day,i) in weekdays" :key="day" :value="i+1">周{{ day }}</el-checkbox></el-checkbox-group></el-form-item><div class="ops-form-grid"><el-form-item label="播放音量"><el-slider v-model="form.volume" show-input /></el-form-item><el-form-item label="播放遍数"><el-input-number v-model="form.loops" :min="1" :max="10" /></el-form-item></div></template>
      <template v-else><div class="ops-form-grid"><el-form-item label="目标日期 · 校园时间"><el-date-picker v-model="form.date" value-format="YYYY-MM-DD" /></el-form-item><el-form-item label="强调色"><el-color-picker v-model="form.color" :predefine="['#3478ed','#229b79','#e18a35','#9b6ad5']" /></el-form-item></div><el-form-item label="鼓励语"><el-input v-model="form.text" maxlength="100" /></el-form-item></template>
      <el-form-item label="启用草稿开关"><el-switch v-model="form.enabled" /></el-form-item><el-form-item label="目标设备"><DevicePicker v-model="selected" :api="api" :demo-mode="demoMode" hint="仅保存播放或展示范围，不会实际发送到终端。" /></el-form-item></el-form><el-alert v-if="error" :title="error" type="error" :closable="false" /><template #footer><el-button @click="editorOpen = false">取消</el-button><el-button type="primary" :disabled="!canWrite" @click="save">保存设置草稿</el-button></template></el-dialog>
    <el-dialog v-model="previewOpen" title="倒计日 · 终端样式预览" width="500px"><div v-if="preview" class="ops-countdown-preview" :style="{ '--countdown-color': preview.color || '#3478ed' }"><span>{{ preview.name }}</span><strong>{{ Math.max(0, countdownDays(preview.date)) }}<small>天</small></strong><p>{{ countdownDays(preview.date) < 0 ? '活动已结束' : countdownDays(preview.date) === 0 ? '就是今天' : '距离 ' + preview.date }}</p><p>{{ preview.text }}</p></div><p class="ops-help">样式预览，未在任何终端展示。</p></el-dialog>
  </div>
</template>
