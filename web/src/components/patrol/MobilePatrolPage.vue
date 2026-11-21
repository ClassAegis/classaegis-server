<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Cellphone, Check, Connection, Lock, Monitor, Refresh, Search, Setting, User, Warning } from '@element-plus/icons-vue'
import PatrolScene from './PatrolScene.vue'
import { demoRooms } from '../../utils/patrol.js'

const props = defineProps({ demoMode: Boolean, canWrite: Boolean, devices: { type: Array, default: () => [] } })
const enabled = ref(props.demoMode)
const remoteControl = ref(true)
const syncTeaching = ref(true)
const syncRoles = ref(['班主任', '任课老师'])
const query = ref('')
const activeTab = ref('permissions')
const selectedRoom = ref(demoRooms[0])
const showClearConfirm = ref(false)
const showPermissionDialog = ref(false)
const permissionForm = reactive({ username: '', displayName: '', scope: 'class', roomIds: ['preview-0'] })
const teachers = ref([
  { id: 'teacher-1', name: '陈老师', phone: '138****2024', source: '任教关系', scope: '一年级 1 班、二年级 1 班', status: '已授权' },
  { id: 'teacher-2', name: '林老师', phone: '139****3178', source: '管理员分配', scope: '一年级 2 班', status: '已授权' },
  { id: 'teacher-3', name: '周老师', phone: '137****9081', source: '移动端申请', scope: '待审核', status: '待审核' },
  { id: 'teacher-4', name: '许老师', phone: '136****6642', source: '移动端申请', scope: '待审核', status: '待审核' },
])
const channels = computed(() => [
  { name: '希沃白板 App', detail: '工作台 · 掌上看班', enabled: enabled.value, icon: Cellphone },
  { name: '物联校园公众号', detail: '设备管控 · 掌上看班', enabled: enabled.value, icon: Connection },
  { name: 'PC 端看班', detail: '办公室查看班级动态', enabled: enabled.value, icon: Monitor },
])
const rooms = computed(() => props.demoMode ? demoRooms : props.devices.map((room, index) => ({ ...room, name: room.name || room.sn, id: room.id || `device-${index}` })))
const filteredTeachers = computed(() => teachers.value.filter(row => `${row.name} ${row.phone} ${row.source}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const pendingCount = computed(() => teachers.value.filter(row => row.status === '待审核').length)

function requireWrite() {
  if (!props.demoMode) { ElMessage.info('掌上看班服务尚未接入校内 API，当前仅展示页面结构'); return false }
  if (!props.canWrite) { ElMessage.warning('当前账号只有只读权限'); return false }
  return true
}
function toggleService(value) {
  if (!requireWrite()) return
  enabled.value = value
  ElMessage.success(value ? '已在本次演示中开启掌上看班' : '已在本次演示中关闭掌上看班')
}
function toggleRemote(value) {
  if (!requireWrite()) return
  remoteControl.value = value
}
function toggleSync(value) {
  if (!requireWrite()) return
  syncTeaching.value = value
  if (!value) syncRoles.value = []
}
function approve(row) {
  if (!requireWrite()) return
  row.status = '已授权'; row.source = '管理员审核'; row.scope = '申请班级'
  ElMessage.success(`已通过 ${row.name} 的看班权限申请`)
}
function reject(row) {
  if (!requireWrite()) return
  row.status = '已拒绝'; row.scope = '未授权'
  ElMessage.info(`已拒绝 ${row.name} 的申请`)
}
function revoke(row) {
  if (!requireWrite()) return
  row.status = '已撤销'; row.scope = '未授权'
  ElMessage.success(`已撤销 ${row.name} 的看班权限`)
}
async function clearPermissions() {
  if (!requireWrite()) return
  try {
    await ElMessageBox.confirm('将清空管理员分配和教师主动申请的权限，任教关系同步权限不受影响。', '清空看班权限', { type: 'warning', confirmButtonText: '确认清空', cancelButtonText: '取消' })
    teachers.value.forEach(row => { if (row.source !== '任教关系') { row.status = '已撤销'; row.scope = '未授权' } })
    ElMessage.success('已清空演示权限')
  } catch { /* 用户取消 */ }
}
function savePermission() {
  if (!requireWrite()) return
  if (!permissionForm.displayName.trim() || !permissionForm.username.trim() || !permissionForm.roomIds.length) return ElMessage.warning('请填写姓名、手机号并选择至少一个班级')
  teachers.value.unshift({ id: crypto.randomUUID(), name: permissionForm.displayName.trim(), phone: permissionForm.username.trim(), source: '管理员分配', scope: permissionForm.roomIds.map(id => rooms.value.find(room => room.id === id)?.name).filter(Boolean).join('、'), status: '已授权' })
  showPermissionDialog.value = false; permissionForm.displayName = ''; permissionForm.username = ''; permissionForm.roomIds = ['preview-0']
  ElMessage.success('已添加演示看班权限')
}
function roomName(room) { return room?.name || room?.sn || '未选择教室' }
</script>

<template>
  <div class="mobile-patrol-page">
    <div class="page-heading"><div><h1>移动巡视</h1><p>让班主任和任课老师在手机或办公室查看教室动态。</p></div><div class="mobile-patrol-head-status"><i :class="{ online: enabled }"></i>{{ enabled ? '服务已开启' : '服务未开启' }}</div></div>
    <div class="patrol-mode-notice"><span class="patrol-demo-dot"></span><span>{{ demoMode ? '前端交互演示 · 权限、服务开关和移动端预览只保留在本次页面会话。' : '掌上看班服务尚未接入校内 API，当前页面为只读结构预览。' }}</span></div>
    <div class="mobile-patrol-hero">
      <div class="mobile-patrol-hero-copy"><div class="mobile-patrol-icon"><Cellphone /></div><div><span class="eyebrow">MOBILE CLASSROOM VIEW</span><h2>掌上看班</h2><p>通过希沃白板 App、物联校园公众号或 PC 端，查看已授权班级的实时画面与声音。</p><div class="mobile-patrol-hero-actions"><el-switch :model-value="enabled" active-text="开启服务" inactive-text="关闭服务" :disabled="!demoMode || !canWrite" @update:model-value="toggleService" /><el-tag v-if="demoMode" type="warning" effect="plain">演示状态</el-tag></div></div></div>
      <div class="mobile-patrol-kpis"><div><strong>{{ teachers.filter(row => row.status === '已授权').length }}</strong><span>已授权老师</span></div><div><strong>{{ pendingCount }}</strong><span>待审核申请</span></div><div><strong>{{ syncTeaching ? syncRoles.length : 0 }}</strong><span>同步职务</span></div></div>
    </div>
    <div class="mobile-patrol-grid">
      <section class="mobile-patrol-panel mobile-patrol-settings"><div class="mobile-patrol-panel-head"><div><h3>服务设置</h3><p>选择移动端入口和远程管控范围。</p></div><el-button text @click="ElMessage.info('设置仅在演示页面内生效')"><Setting /></el-button></div><div class="mobile-channel-list"><div v-for="channel in channels" :key="channel.name" class="mobile-channel"><el-icon><component :is="channel.icon" /></el-icon><div><strong>{{ channel.name }}</strong><small>{{ channel.detail }}</small></div><el-tag :type="channel.enabled ? 'success' : 'info'" effect="plain">{{ channel.enabled ? '可用' : '关闭' }}</el-tag></div></div><div class="mobile-setting-row"><div><strong>允许远程管控</strong><small>开启后，老师可执行锁屏、关机等设备操作。</small></div><el-switch :model-value="remoteControl" :disabled="!enabled || !demoMode || !canWrite" @update:model-value="toggleRemote" /></div><div class="mobile-setting-row"><div><strong>同步任教班级权限</strong><small>自动同步班主任、任课老师和电教主任的任教范围。</small></div><el-switch :model-value="syncTeaching" :disabled="!enabled || !demoMode || !canWrite" @update:model-value="toggleSync" /></div><div v-if="syncTeaching" class="mobile-role-checks"><span>同步职务</span><el-checkbox-group v-model="syncRoles" :disabled="!demoMode || !canWrite"><el-checkbox value="班主任">班主任</el-checkbox><el-checkbox value="任课老师">任课老师</el-checkbox><el-checkbox value="电教主任">电教主任</el-checkbox></el-checkbox-group></div></section>
      <section class="mobile-patrol-panel mobile-preview-panel"><div class="mobile-patrol-panel-head"><div><h3>移动端预览</h3><p>模拟老师在手机端进入教室后的查看页面。</p></div><el-select v-model="selectedRoom" value-key="id" size="small" aria-label="选择移动预览教室"><el-option v-for="room in rooms.slice(0, 12)" :key="room.id" :label="roomName(room)" :value="room" /></el-select></div><div class="mobile-preview-frame"><div class="mobile-preview-top"><span>9:41</span><span>掌上看班</span><span>● ◔</span></div><div class="mobile-preview-crumb">我的班级 <span>›</span> {{ roomName(selectedRoom) }}</div><PatrolScene :room="selectedRoom" source="camera" :watermark="enabled ? '掌上看班 · 演示管理员' : ''" :offline="!selectedRoom?.online" /><div class="mobile-preview-info"><strong>{{ roomName(selectedRoom) }}</strong><span>{{ selectedRoom?.online ? '在线 · 前置摄像头' : '设备离线' }}</span></div><div class="mobile-preview-actions"><button :disabled="!enabled"><Cellphone />看画面</button><button :disabled="!enabled"><Connection />听声音</button><button :disabled="!enabled || !remoteControl"><Lock />远程管控</button></div></div></section>
    </div>
    <section class="mobile-patrol-panel mobile-permission-panel"><div class="mobile-patrol-panel-head"><div><h3>看班权限</h3><p>管理员可分配权限，也可以审核老师从移动端提交的申请。</p></div><div class="mobile-permission-actions"><el-button :disabled="!demoMode || !canWrite" @click="clearPermissions"><el-icon><Refresh /></el-icon>清空权限</el-button><el-button type="primary" :disabled="!demoMode || !canWrite" @click="showPermissionDialog = true"><el-icon><User /></el-icon>分配权限</el-button></div></div><div class="mobile-permission-toolbar"><el-input v-model="query" clearable placeholder="搜索老师姓名或手机号" aria-label="搜索看班老师"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-radio-group v-model="activeTab" size="small"><el-radio-button value="permissions">全部老师</el-radio-button><el-radio-button value="pending">待审核 <span v-if="pendingCount">{{ pendingCount }}</span></el-radio-button></el-radio-group></div><div class="patrol-table-scroll"><el-table :data="filteredTeachers.filter(row => activeTab === 'pending' ? row.status === '待审核' : true)" stripe><el-table-column label="老师" min-width="180"><template #default="{ row }"><div class="mobile-teacher-cell"><span class="avatar small">{{ row.name.slice(0, 1) }}</span><div><strong>{{ row.name }}</strong><small>{{ row.phone }}</small></div></div></template></el-table-column><el-table-column prop="source" label="权限来源" width="140" /><el-table-column prop="scope" label="看班范围" min-width="220" /><el-table-column label="状态" width="110"><template #default="{ row }"><el-tag :type="row.status === '已授权' ? 'success' : row.status === '待审核' ? 'warning' : 'info'" effect="light">{{ row.status }}</el-tag></template></el-table-column><el-table-column label="操作" width="180" fixed="right"><template #default="{ row }"><template v-if="row.status === '待审核'"><el-button text type="primary" :disabled="!demoMode || !canWrite" @click="approve(row)"><Check />通过</el-button><el-button text type="danger" :disabled="!demoMode || !canWrite" @click="reject(row)">拒绝</el-button></template><el-button v-else-if="row.status === '已授权'" text type="danger" :disabled="!demoMode || !canWrite" @click="revoke(row)">撤销</el-button><span v-else class="muted-text">无操作</span></template></el-table-column><template #empty><el-empty description="暂无符合条件的老师" /></template></el-table></div></section>
    <el-alert v-if="!enabled" title="掌上看班服务已关闭，移动端入口和权限不会生效。" type="warning" :closable="false" class="mobile-patrol-alert" />
    <el-dialog v-model="showPermissionDialog" title="分配看班权限" width="560px" class="patrol-form-dialog"><el-form label-position="top" @submit.prevent="savePermission"><el-form-item label="老师姓名" required><el-input v-model="permissionForm.displayName" placeholder="例如：王老师" /></el-form-item><el-form-item label="手机号" required><el-input v-model="permissionForm.username" placeholder="用于移动端账号匹配" /></el-form-item><el-form-item label="看班班级" required><el-select v-model="permissionForm.roomIds" multiple collapse-tags collapse-tags-tooltip placeholder="选择班级"><el-option v-for="room in rooms.slice(0, 12)" :key="room.id" :label="roomName(room)" :value="room.id" /></el-select></el-form-item><el-alert title="演示模式：保存后直接显示为已授权，不会同步到账号系统。" type="info" :closable="false" /></el-form><template #footer><el-button @click="showPermissionDialog = false">取消</el-button><el-button type="primary" :disabled="!demoMode || !canWrite" @click="savePermission">保存演示权限</el-button></template></el-dialog>
  </div>
</template>
