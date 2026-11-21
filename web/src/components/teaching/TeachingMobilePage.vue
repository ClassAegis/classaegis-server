<script setup>
defineOptions({ inheritAttrs: false })
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import TeachingNotice from './TeachingNotice.vue'
import PatrolScene from '../patrol/PatrolScene.vue'
import { accessActions, hasTeachingAccess, validateGrant, auditAccess } from '../../utils/teaching-workspace.js'
import { appendPatrolRecord } from '../../utils/patrol-session.js'
import { downloadFile, watermarkText } from '../../utils/patrol.js'
const props = defineProps({ workspace: Object, rooms: Array, session: Object, settings: Object, demoMode: Boolean, canWrite: Boolean })
const emit = defineEmits(['open-access'])
const teacherId = ref(props.workspace.teachers[0]?.id || ''), tab = ref('rooms'), query = ref(''), status = ref('all'), selectedId = ref(''), source = ref('camera'), scene = ref(null), note = ref(''), score = ref(4), now = ref(Date.now()), draft = ref({ ...props.workspace.mobile }), requestOpen = ref(false), requestRoom = ref(''), requestReason = ref('')
const writable = computed(() => props.demoMode && props.canWrite)
const teacher = computed(() => props.workspace.teachers.find(t => t.id === teacherId.value))
const permitted = computed(() => props.workspace.mobile.enabled ? props.rooms.filter(r => hasTeachingAccess(props.workspace,teacherId.value,r.id,'view',now.value) && (!props.workspace.mobile.teachingOnly || teacher.value?.roomIds.includes(r.id))) : [])
const rooms = computed(() => permitted.value.filter(r => `${r.name} ${r.sn}`.includes(query.value.trim()) && (status.value === 'all' || r.online === (status.value === 'online'))))
const selected = computed(() => permitted.value.find(r => r.id === selectedId.value))
const stamp = computed(() => watermarkText(props.settings.watermark, teacher.value?.name || '教师', '移动巡视', now.value))
const grants = computed(() => props.workspace.grants.filter(g => g.teacherId === teacherId.value && Date.parse(g.expiresAt) > now.value))
const recent = computed(() => props.session.records.filter(r => permitted.value.some(room => room.id === r.roomId)).slice(0,12))
const tick = setInterval(() => { now.value = Date.now(); if (selectedId.value && !selected.value) selectedId.value = '' },1000); onBeforeUnmount(() => clearInterval(tick))
function allowed(action) { return writable.value && selected.value?.online && hasTeachingAccess(props.workspace,teacherId.value,selected.value.id,action,Date.now()) && (!['control','talk'].includes(action) || props.workspace.mobile.allowControl) }
function save() { if (writable.value) { Object.assign(props.workspace.mobile,draft.value); ElMessage.success('已保存移动轻端演示设置') } }
function action(type) {
  const perm = { '监听':'listen','远程控制':'control','远程喊话':'talk','教学评价':'evaluate','巡视截图':'capture' }[type]
  if (!allowed(perm)) return ElMessage.warning('当前教师没有该项有效权限，或设备离线')
  const content = type === '教学评价' ? note.value.trim() : `${teacher.value.name}在移动端预演${type}，未连接真实设备。`
  if (!content) return ElMessage.warning('请先填写评价备注')
  appendPatrolRecord(props.session, { roomId:selected.value.id,roomName:selected.value.name,type:type === '监听' ? '巡视备注' : type,content,operator:teacher.value.name,score:type === '教学评价' ? score.value : undefined,watermark:stamp.value })
  note.value = ''; ElMessage.success('已加入演示巡视记录')
}
function capture() {
  if (!allowed('capture')) return
  const svg = scene.value?.querySelector('svg')?.cloneNode(true)
  if (!svg) return ElMessage.warning('暂无可导出的示意画面')
  svg.setAttribute('xmlns','http://www.w3.org/2000/svg')
  const image = new XMLSerializer().serializeToString(svg)
  appendPatrolRecord(props.session,{ roomId:selected.value.id,roomName:selected.value.name,type:'巡视截图',content:'移动巡视示意图；非真实教室画面。',image,watermark:stamp.value,operator:teacher.value.name })
  downloadFile(`mobile-${selected.value.sn}-示意.svg`,image,'image/svg+xml'); ElMessage.success('示意截图已下载，可到影像资料查看')
}
function submitRequest() {
  if (!writable.value) return
  const value = { teacherId:teacherId.value,roomIds:[requestRoom.value],actions:['view'],expiresAt:new Date(Date.now()+7*86400000).toISOString() }
  const error = validateGrant(value,props.workspace,props.rooms)
  if (error) return ElMessage.warning(error)
  if (!requestReason.value.trim()) return ElMessage.warning('请填写申请原因')
  if (props.workspace.applications.some(a => a.status === 'pending' && a.teacherId === teacherId.value && a.roomIds.includes(requestRoom.value))) return ElMessage.warning('该教室已有待审核申请')
  props.workspace.applications.unshift({ ...value,id:crypto.randomUUID(),reason:requestReason.value.trim(),status:'pending',at:Date.now() }); auditAccess(props.workspace,'移动端示例申请',teacher.value.name); requestOpen.value = false; ElMessage.success('已提交，可到教师巡视权限审核')
}
</script>
<template>
  <div class="teaching-page"><div class="page-heading"><div><h1>移动轻端</h1><p>以教师身份预览授权班级、设备异常与移动巡视流程。</p></div><el-button @click="emit('open-access')">教师权限管理</el-button></div><TeachingNotice :demo-mode="demoMode" text="手机预览与教师授权、任教范围、有效期实时联动。当前不是独立发布的手机端，画面与操作为本地演示。"/>
    <div class="teaching-mobile-layout"><section class="teaching-panel teaching-mobile-config"><h2>移动访问设置</h2><el-form label-position="top" :disabled="!writable"><div class="teaching-setting-row"><div><strong>移动预览入口</strong><small>关闭后不展示授权教室</small></div><el-switch v-model="draft.enabled" aria-label="移动预览入口"/></div><div class="teaching-setting-row"><div><strong>仅限任教范围</strong><small>有效授权还须在教师任教范围内</small></div><el-switch v-model="draft.teachingOnly" aria-label="仅限任教范围"/></div><div class="teaching-setting-row"><div><strong>允许控制与喊话预演</strong><small>还须具备对应动作权限</small></div><el-switch v-model="draft.allowControl" aria-label="移动端允许控制与喊话"/></div><el-button type="primary" :disabled="!writable" @click="save">保存演示设置</el-button></el-form><div class="teaching-mobile-identity"><h3>预览身份</h3><el-select v-model="teacherId" aria-label="预览教师身份" @change="selectedId = ''"><el-option v-for="t in workspace.teachers" :key="t.id" :value="t.id" :label="`${t.name} · ${t.subject}`"/></el-select><p class="teaching-footnote">可见教室 {{ permitted.length }} 间 · 有效授权 {{ grants.length }} 条。授权撤销或过期会结束当前预览。</p></div></section>
      <section class="teaching-phone"><header><span>ClassAegis</span><small>校内巡视 · 演示</small></header><div class="teaching-phone-body"><div class="teaching-phone-greeting"><div><small>{{ teacher?.subject || '教师' }}</small><h2>{{ teacher?.name || '请选择身份' }}</h2></div><el-button size="small" :disabled="!writable" @click="requestReason = ''; requestRoom = ''; requestOpen = true">申请权限</el-button></div>
        <template v-if="tab === 'rooms'"><div class="teaching-phone-stats"><div><strong>{{ permitted.length }}</strong><span>授权教室</span></div><div><strong>{{ permitted.filter(r => r.online).length }}</strong><span>在线</span></div><div><strong>{{ permitted.filter(r => !r.online).length }}</strong><span>离线异常</span></div></div><el-input v-model="query" placeholder="搜索授权教室" clearable aria-label="移动端搜索教室"/><div class="teaching-phone-filters"><button :class="{ active:status === 'all' }" @click="status = 'all'">全部</button><button :class="{ active:status === 'online' }" @click="status = 'online'">在线</button><button :class="{ active:status === 'offline' }" @click="status = 'offline'">异常</button></div><button v-for="r in rooms" :key="r.id" class="teaching-phone-room" @click="selectedId = r.id; source = 'camera'"><div class="teaching-phone-thumb"><PatrolScene v-if="demoMode" :room="r" :offline="!r.online" source="camera"/></div><div><strong>{{ r.name || r.sn }}</strong><small>{{ r.sn }}</small><span :class="{ 'teaching-danger':!r.online }">{{ r.online ? '在线 · 点击巡视' : '离线 · 暂不可操作' }}</span></div><b>›</b></button><el-empty v-if="!rooms.length" :description="workspace.mobile.enabled ? '暂无符合范围的授权教室' : '移动入口已关闭'" :image-size="48"/></template>
        <template v-else-if="tab === 'events'"><h3>授权班级最近记录</h3><div v-for="r in recent" :key="r.id" class="teaching-mobile-record"><strong>{{ r.roomName }} · {{ r.type }}</strong><p>{{ r.content }}</p><small>{{ new Date(r.at).toLocaleString('zh-CN') }}</small></div><el-empty v-if="!recent.length" description="暂无授权范围内的记录" :image-size="48"/></template>
        <template v-else><h3>我的有效授权</h3><div v-for="g in grants" :key="g.id" class="teaching-mobile-record"><strong>{{ g.roomIds.map(id => props.rooms.find(r => r.id === id)?.name).join('、') }}</strong><p>{{ g.actions.map(a => accessActions[a]).join(' / ') }}</p><small>至 {{ new Date(g.expiresAt).toLocaleDateString('zh-CN') }} · {{ g.source }}</small></div><el-empty v-if="!grants.length" description="暂无有效授权" :image-size="48"/></template>
      </div><nav class="teaching-phone-nav"><button :class="{ active:tab === 'rooms' }" @click="tab = 'rooms'">教室</button><button :class="{ active:tab === 'events' }" @click="tab = 'events'">记录</button><button :class="{ active:tab === 'me' }" @click="tab = 'me'">我的权限</button></nav></section>
    </div>
  </div>
  <el-dialog :model-value="!!selected" :title="selected?.name || '教室巡视'" width="780px" class="teaching-dialog" destroy-on-close @close="selectedId = ''"><template v-if="selected"><div class="teaching-actions"><el-radio-group v-model="source" size="small"><el-radio-button value="camera">摄像头</el-radio-button><el-radio-button value="screen">桌面</el-radio-button></el-radio-group><el-tag effect="plain" type="info">{{ selected.online ? '在线 · 示意画面' : '离线 · 操作不可用' }}</el-tag></div><div ref="scene" class="teaching-mobile-scene"><PatrolScene :room="selected" :source="source" :watermark="stamp" :watermark-color="settings.watermark.color" :offline="!selected.online"/></div><div class="teaching-actions"><el-button :disabled="!allowed('listen')" @click="action('监听')">监听预演</el-button><el-button :disabled="!allowed('capture')" @click="capture">截图</el-button><el-button :disabled="!allowed('control')" @click="action('远程控制')">控制预演</el-button><el-button :disabled="!allowed('talk')" @click="action('远程喊话')">喊话预演</el-button></div><p class="teaching-footnote">灰色操作表示缺少有效权限、移动策略未允许，或设备离线。</p><el-form label-position="top"><el-form-item label="教学评价"><el-rate v-model="score" :disabled="!allowed('evaluate')"/><el-input v-model="note" type="textarea" :rows="2" maxlength="500" :disabled="!allowed('evaluate')" placeholder="输入课堂评价备注"/></el-form-item><el-button :disabled="!allowed('evaluate') || !note.trim()" @click="action('教学评价')">保存评价</el-button></el-form></template></el-dialog>
  <el-dialog v-model="requestOpen" title="申请查看权限（示例）" width="440px" class="teaching-dialog" destroy-on-close><el-form label-position="top"><el-form-item label="申请教室"><el-select v-model="requestRoom" filterable><el-option v-for="r in props.rooms" :key="r.id" :value="r.id" :label="r.name || r.sn"/></el-select></el-form-item><el-form-item label="申请原因"><el-input v-model="requestReason" type="textarea" maxlength="200"/></el-form-item></el-form><p class="teaching-footnote">申请有效期为 7 天，审核通过后仍受任教范围策略约束。</p><template #footer><el-button @click="requestOpen = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="submitRequest">提交申请</el-button></template></el-dialog>
</template>
