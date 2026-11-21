<script setup>
defineOptions({ inheritAttrs: false })
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import TeachingNotice from './TeachingNotice.vue'
import { accessActions, copy, saveGrant, decideApplication, auditAccess, syncTeachingScopes, validateGrant } from '../../utils/teaching-workspace.js'
import { downloadFile } from '../../utils/patrol.js'
const props = defineProps({ workspace: Object, rooms: Array, demoMode: Boolean, canWrite: Boolean })
const writable = computed(() => props.demoMode && props.canWrite)
const tab = ref('grants'), query = ref(''), now = ref(Date.now()), dialog = ref(false), applicationMode = ref(false), form = ref({}), error = ref('')
const tick = setInterval(() => { now.value = Date.now() }, 1000); onBeforeUnmount(() => clearInterval(tick))
const teacher = id => props.workspace.teachers.find(t => t.id === id)?.name || '教师已移除'
const roomNames = ids => ids.map(id => props.rooms.find(r => r.id === id)?.name || '教室已移除').join('、')
const grants = computed(() => props.workspace.grants.filter(g => `${teacher(g.teacherId)} ${roomNames(g.roomIds)}`.includes(query.value.trim())))
const pending = computed(() => props.workspace.applications.filter(a => a.status === 'pending').length)
function edit(grant, application = false) {
  if (!writable.value) return
  const defaults = { id: '', teacherId: '', roomIds: [], actions: ['view'], expiresAt: '2027-01-31T23:59', reason: '' }
  form.value = grant ? { ...copy(grant), expiresAt: localDate(grant.expiresAt) } : defaults
  applicationMode.value = application; error.value = ''; dialog.value = true
}
function localDate(iso) { const date = new Date(iso); return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16) }
function save() {
  if (!writable.value) return
  const expiresAt = new Date(form.value.expiresAt).getTime()
  const value = { ...copy(form.value), expiresAt: Number.isFinite(expiresAt) ? new Date(expiresAt).toISOString() : '' }
  error.value = validateGrant(value, props.workspace, props.rooms)
  if (error.value) return
  if (applicationMode.value) {
    if (!value.reason?.trim()) { error.value = '请填写申请原因'; return }
    props.workspace.applications.unshift({ ...value, id: crypto.randomUUID(), status: 'pending', at: Date.now() })
    auditAccess(props.workspace, '提交示例申请', `${teacher(value.teacherId)} · ${value.reason}`)
  } else error.value = saveGrant(value, props.workspace, props.rooms)
  if (!error.value) { dialog.value = false; ElMessage.success(applicationMode.value ? '已提交示例申请' : '授权已保存，移动预览同步更新') }
}
async function revoke(grant) {
  if (!writable.value) return
  try { await ElMessageBox.confirm(`撤销${teacher(grant.teacherId)}的这条授权？`, '撤销授权', { confirmButtonText: '撤销', cancelButtonText: '取消' }); props.workspace.grants = props.workspace.grants.filter(g => g.id !== grant.id); auditAccess(props.workspace, '撤销授权', teacher(grant.teacherId)) } catch { /* 取消 */ }
}
async function decide(row, approved) {
  if (!writable.value) return
  let reason = ''
  if (!approved) { try { reason = (await ElMessageBox.prompt('填写驳回原因', '驳回申请', { inputValidator: v => Boolean(v?.trim()) || '原因不能为空', confirmButtonText: '确认驳回', cancelButtonText: '取消' })).value } catch { return } }
  const error = decideApplication(props.workspace, row.id, approved, reason, props.rooms)
  if (error) ElMessage.warning(error); else ElMessage.success(approved ? '申请已通过，授权已生效' : '已驳回申请')
}
function sync() { if (writable.value) { syncTeachingScopes(props.workspace); ElMessage.success('已按教师目录更新查看权限；其他权限单独保留') } }
</script>
<template>
  <div class="teaching-page">
    <div class="page-heading"><div><h1>教师巡视权限</h1><p>以教室、动作和有效期授权，查看画面与控制设备分别审批。</p></div><div class="teaching-actions"><el-button :disabled="!writable" @click="sync"><el-icon><Refresh /></el-icon>同步任教范围</el-button><el-button type="primary" :disabled="!writable" @click="edit()"><el-icon><Plus /></el-icon>新增授权</el-button></div></div>
    <TeachingNotice :demo-mode="demoMode" text="授权用于本次页面的操作与移动预览，不代表服务端身份鉴权已完成。任教同步仅授予查看权限。" />
    <nav class="page-tabbar"><button :class="{ active: tab === 'grants' }" @click="tab = 'grants'">授权管理</button><button :class="{ active: tab === 'applications' }" @click="tab = 'applications'">申请审核<span class="tab-count">{{ pending }}</span></button><button :class="{ active: tab === 'audit' }" @click="tab = 'audit'">权限操作记录</button></nav>
    <section class="teaching-panel">
      <template v-if="tab === 'grants'"><div class="teaching-toolbar"><el-input v-model="query" clearable placeholder="搜索教师或教室" aria-label="搜索授权" /><span class="teaching-grow"/><small>{{ grants.length }} 条授权 · 过期自动失效</small></div><div class="teaching-table"><el-table :data="grants"><el-table-column label="教师" min-width="110"><template #default="{ row }"><strong>{{ teacher(row.teacherId) }}</strong><small class="teaching-secondary">{{ row.source }}</small></template></el-table-column><el-table-column label="可访问教室" min-width="200"><template #default="{ row }">{{ roomNames(row.roomIds) }}</template></el-table-column><el-table-column label="动作权限" min-width="240"><template #default="{ row }"><div class="teaching-tags"><el-tag v-for="a in row.actions" :key="a" size="small" :type="['control','talk'].includes(a) ? 'warning' : 'info'" effect="plain">{{ accessActions[a] }}</el-tag></div></template></el-table-column><el-table-column label="有效期" min-width="155"><template #default="{ row }">{{ new Date(row.expiresAt).toLocaleString('zh-CN', { hour12: false }) }}<small class="teaching-secondary" :class="{ 'teaching-danger': Date.parse(row.expiresAt) <= now }">{{ Date.parse(row.expiresAt) > now ? '有效' : '已过期' }}</small></template></el-table-column><el-table-column label="操作" width="140" fixed="right"><template #default="{ row }"><el-button text type="primary" :disabled="!writable" @click="edit(row)">编辑</el-button><el-button text type="danger" :disabled="!writable" @click="revoke(row)">撤销</el-button></template></el-table-column><template #empty><el-empty description="暂无授权" :image-size="56" /></template></el-table></div></template>
      <template v-else-if="tab === 'applications'"><div class="teaching-toolbar"><span>申请审核后才加入授权范围</span><span class="teaching-grow" /><el-button :disabled="!writable" @click="edit(null, true)">提交示例申请</el-button></div><div class="teaching-table"><el-table :data="workspace.applications"><el-table-column label="申请人 / 原因" min-width="190"><template #default="{ row }"><strong>{{ teacher(row.teacherId) }}</strong><small class="teaching-secondary">{{ row.reason }}</small></template></el-table-column><el-table-column label="范围" min-width="170"><template #default="{ row }">{{ roomNames(row.roomIds) }}</template></el-table-column><el-table-column label="申请权限" min-width="160"><template #default="{ row }">{{ row.actions.map(a => accessActions[a]).join('、') }}</template></el-table-column><el-table-column label="状态" width="95"><template #default="{ row }"><el-tag :type="row.status === 'pending' ? 'warning' : row.status === 'approved' ? 'success' : 'info'">{{ { pending: '待审核', approved: '已通过', rejected: '已驳回' }[row.status] }}</el-tag></template></el-table-column><el-table-column label="操作" width="140"><template #default="{ row }"><el-button text type="primary" :disabled="!writable || row.status !== 'pending'" @click="decide(row,true)">通过</el-button><el-button text type="danger" :disabled="!writable || row.status !== 'pending'" @click="decide(row,false)">驳回</el-button></template></el-table-column><template #empty><el-empty description="暂无申请" :image-size="56" /></template></el-table></div></template>
      <template v-else><div class="teaching-toolbar"><span>仅记录本次会话的权限变更</span><span class="teaching-grow" /><el-button @click="downloadFile('teaching-access-audit.json', JSON.stringify(workspace.accessAudit,null,2))">导出记录</el-button></div><el-table :data="workspace.accessAudit" max-height="600"><el-table-column label="时间" min-width="170"><template #default="{ row }">{{ new Date(row.at).toLocaleString('zh-CN') }}</template></el-table-column><el-table-column prop="action" label="操作" min-width="130" /><el-table-column prop="detail" label="摘要" min-width="300" /><template #empty><el-empty description="尚无权限变更" :image-size="56" /></template></el-table></template>
    </section>
  </div>
  <el-dialog v-model="dialog" :title="applicationMode ? '提交示例申请' : form.id ? '编辑教师授权' : '新增教师授权'" width="590px" class="teaching-dialog" destroy-on-close><el-form label-position="top" @submit.prevent="save"><el-form-item label="教师" required><el-select v-model="form.teacherId" filterable><el-option v-for="t in workspace.teachers" :key="t.id" :value="t.id" :label="`${t.name} · ${t.code}`" /></el-select></el-form-item><el-form-item label="教室范围" required><el-select v-model="form.roomIds" multiple filterable collapse-tags collapse-tags-tooltip><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="r.name || r.sn" /></el-select></el-form-item><el-form-item label="动作权限"><el-checkbox-group v-model="form.actions"><el-checkbox v-for="(label, key) in accessActions" :key="key" :value="key" :disabled="key === 'view'">{{ label }}</el-checkbox></el-checkbox-group></el-form-item><el-form-item label="到期时间（当前浏览器时区）" required><el-input v-model="form.expiresAt" type="datetime-local" aria-label="授权到期时间" /></el-form-item><el-form-item v-if="applicationMode" label="申请原因" required><el-input v-model="form.reason" type="textarea" maxlength="200" /></el-form-item><p class="teaching-footnote">控制与喊话为独立权限；所有授权包含查看画面。相同教师的有效授权取并集。</p><el-alert v-if="error" :title="error" type="error" :closable="false" /></el-form><template #footer><el-button @click="dialog = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="save">{{ applicationMode ? '提交申请' : '保存授权' }}</el-button></template></el-dialog>
</template>
