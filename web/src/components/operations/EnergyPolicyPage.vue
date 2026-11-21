<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import DevicePicker from '../campus/DevicePicker.vue'
import DraftNotice from './DraftNotice.vue'
import { copy, validateDraft, weekdays } from '../../utils/operations-workspace.js'
const props = defineProps({ api: Function, demoMode: Boolean, canWrite: Boolean, workspace: Object })
const query = ref(''), editorOpen = ref(false), form = reactive({}), selected = ref([]), error = ref(''), previewOpen = ref(false), preview = ref(null)
const rows = computed(() => props.workspace.policies.filter(p => p.name.includes(query.value.trim())))
const actions = { lock: '锁屏', sleep: '睡眠', shutdown: '关机' }
function edit(row) {
  Object.assign(form, row ? copy(row) : { id: '', name: '', enabled: false, days: [1,2,3,4,5], start: '18:00', end: '23:00', idle: 15, action: 'lock', bootLock: false, wakeLock: false, reminder: 60, allowCancel: true, deviceIds: [] })
  selected.value = form.deviceIds.map(id => ({ id, name: props.workspace.assets.find(a => a.id === id)?.name || id })); error.value = ''; editorOpen.value = true
}
async function save() {
  if (!props.canWrite) return
  const value = { ...copy(form), deviceIds: selected.value.map(d => d.id) }
  error.value = validateDraft('policies', value); if (error.value) return
  if (value.enabled && value.action === 'shutdown') { try { await ElMessageBox.confirm('此处仅启用关机策略草稿，不会真实关机。确认保存这些设置？', '关机设置') } catch { return } }
  const row = props.workspace.policies.find(p => p.id === value.id)
  if (row) Object.assign(row, value); else props.workspace.policies.unshift({ ...value, id: crypto.randomUUID() })
  editorOpen.value = false; ElMessage.success('已保存本次会话策略草稿，未应用到终端')
}
async function remove(row) { try { await ElMessageBox.confirm(`删除策略“${row.name}”？`, '删除策略') } catch { return }; if (props.canWrite) props.workspace.policies.splice(props.workspace.policies.indexOf(row), 1) }
function show(row) { preview.value = copy(row); previewOpen.value = true }
</script>
<template>
  <div class="ops-page"><header class="page-heading"><div><h1>锁屏与节能策略</h1><p>按教学时段设置空闲行为与开机、唤醒锁屏规则。</p></div><el-button type="primary" :disabled="!canWrite" @click="edit()"><el-icon><Plus /></el-icon>创建策略</el-button></header>
    <DraftNotice :demo-mode="demoMode" />
    <div class="ops-metrics"><div><span>策略草稿</span><strong>{{ workspace.policies.length }} <small>项</small></strong></div><div><span>草稿开关已启用</span><strong>{{ workspace.policies.filter(p => p.enabled).length }} <small>项</small></strong></div><div><span>生效时区</span><strong class="ops-metric-text">Asia/Shanghai</strong></div></div>
    <section class="ops-panel"><div class="ops-toolbar"><el-input v-model="query" placeholder="搜索策略名称" clearable /><span class="ops-spacer" /><p>新策略默认停用，客户端尚未应用。</p></div><el-table :data="rows" empty-text="暂无策略，先创建一项设置草稿">
      <el-table-column label="策略" min-width="200"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="ops-secondary">{{ row.deviceIds.length }} 台设备 · 空闲 {{ row.idle }} 分钟后{{ actions[row.action] }}</small></template></el-table-column>
      <el-table-column label="生效时段" min-width="180"><template #default="{ row }">{{ row.start }} — {{ row.end }}{{ row.end < row.start ? '（次日）' : '' }}<small class="ops-secondary">周{{ row.days.map(d => weekdays[d-1]).join('、') }}</small></template></el-table-column>
      <el-table-column label="启动规则" min-width="160"><template #default="{ row }">{{ [row.bootLock ? '开机锁屏' : '', row.wakeLock ? '唤醒锁屏' : ''].filter(Boolean).join(' / ') || '不额外锁屏' }}</template></el-table-column>
      <el-table-column label="草稿开关" width="100"><template #default="{ row }"><el-switch :model-value="row.enabled" :disabled="!canWrite" :aria-label="row.name + '草稿开关'" @change="edit({ ...row, enabled: !row.enabled })" /></template></el-table-column>
      <el-table-column label="操作" width="190"><template #default="{ row }"><el-button link type="primary" @click="show(row)">预览</el-button><el-button link :disabled="!canWrite" @click="edit(row)">编辑</el-button><el-button link type="danger" :disabled="!canWrite" @click="remove(row)">删除</el-button></template></el-table-column>
    </el-table></section>
    <el-dialog v-model="editorOpen" destroy-on-close :title="form.id ? '编辑节能策略' : '创建节能策略'" width="740px" :close-on-click-modal="false"><el-form label-position="top">
      <el-form-item label="策略名称"><el-input v-model="form.name" maxlength="80" /></el-form-item><div class="ops-form-grid"><el-form-item label="生效开始"><el-time-picker v-model="form.start" value-format="HH:mm" format="HH:mm" :clearable="false" /></el-form-item><el-form-item label="生效结束（可跨午夜）"><el-time-picker v-model="form.end" value-format="HH:mm" format="HH:mm" :clearable="false" /></el-form-item></div>
      <el-form-item label="生效星期"><el-checkbox-group v-model="form.days"><el-checkbox v-for="(day,i) in weekdays" :key="day" :value="i+1">周{{ day }}</el-checkbox></el-checkbox-group></el-form-item>
      <div class="ops-form-grid"><el-form-item label="空闲阈值（分钟）"><el-input-number v-model="form.idle" :min="1" :max="240" /></el-form-item><el-form-item label="空闲后动作"><el-select v-model="form.action"><el-option v-for="(label,value) in actions" :key="value" :label="label" :value="value" /></el-select></el-form-item><el-form-item label="执行前提醒（秒）"><el-input-number v-model="form.reminder" :min="30" :max="600" /></el-form-item><el-form-item label="允许终端用户取消本次动作"><el-switch v-model="form.allowCancel" /></el-form-item><el-form-item label="开机后锁屏"><el-switch v-model="form.bootLock" /></el-form-item><el-form-item label="唤醒后锁屏"><el-switch v-model="form.wakeLock" /></el-form-item><el-form-item label="保存后启用草稿开关"><el-switch v-model="form.enabled" /></el-form-item></div>
      <el-form-item label="目标设备"><DevicePicker v-model="selected" :api="api" :demo-mode="demoMode" hint="仅设置策略覆盖范围，不会触发锁屏、睡眠或关机。" /></el-form-item>
    </el-form><el-alert v-if="error" :title="error" type="error" :closable="false" /><template #footer><el-button @click="editorOpen = false">取消</el-button><el-button type="primary" :disabled="!canWrite" @click="save">保存策略草稿</el-button></template></el-dialog>
    <el-dialog v-model="previewOpen" title="终端提醒样式预览" width="470px"><div v-if="preview" class="ops-device-preview"><span class="ops-preview-kicker">ClassAegis · {{ preview.name }}</span><h2>设备即将{{ actions[preview.action] }}</h2><p>设备已空闲 {{ preview.idle }} 分钟，将在 {{ preview.reminder }} 秒后{{ actions[preview.action] }}。</p><el-button v-if="preview.allowCancel" @click="ElMessage.info('演示：已取消本次提醒'); previewOpen = false">取消本次动作</el-button><small>静态样式预览，不会倒计时或操作设备。</small></div></el-dialog>
  </div>
</template>
