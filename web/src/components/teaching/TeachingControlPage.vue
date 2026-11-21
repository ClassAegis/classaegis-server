<script setup>
defineOptions({ inheritAttrs: false })
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Monitor, Microphone, VideoPause } from '@element-plus/icons-vue'
import TeachingNotice from './TeachingNotice.vue'
import PatrolScene from '../patrol/PatrolScene.vue'
import { startRemoteSession, sessionEvent, endRemoteSession } from '../../utils/teaching-workspace.js'
import { appendPatrolRecord } from '../../utils/patrol-session.js'
import { downloadFile, watermarkText } from '../../utils/patrol.js'
const props = defineProps({ workspace: Object, rooms: Array, settings: Object, session: Object, demoMode: Boolean, canWrite: Boolean })
const writable = computed(() => props.demoMode && props.canWrite)
const roomId = ref(props.rooms[0]?.id || ''), kind = ref('control'), minutes = ref(10), keyText = ref(''), talkText = ref(''), cursor = ref(null), selectedId = ref(''), tab = ref('workbench'), now = ref(Date.now()), detail = ref(null)
const room = computed(() => props.rooms.find(r => r.id === roomId.value))
const active = computed(() => props.workspace.remoteSessions.find(s => s.id === selectedId.value))
const running = computed(() => active.value?.status === 'active' && active.value.expiresAt > now.value)
const stamp = computed(() => watermarkText(props.settings.watermark, '演示管理员', '远控会话', now.value))
function finish(s, status = 'ended') {
  if (!writable.value || !endRemoteSession(s, status)) return
  appendPatrolRecord(props.session, { roomId: s.roomId, roomName: s.roomName, type: s.kind === 'talk' ? '远程喊话' : '远程控制', content: `${status === 'expired' ? '到期结束' : '手动结束'}示例会话，${s.events.length} 条本地事件；未连接实际设备。`, sessionId: s.id, watermark: stamp.value })
}
const tick = setInterval(() => { now.value = Date.now(); props.workspace.remoteSessions.filter(s => s.status === 'active' && s.expiresAt <= now.value).forEach(s => finish(s, 'expired')) }, 1000)
onBeforeUnmount(() => clearInterval(tick))
function start() {
  if (!writable.value) return
  const response = startRemoteSession(props.workspace, room.value, kind.value, minutes.value)
  if (response.error) return ElMessage.warning(response.error)
  selectedId.value = response.session.id; now.value = Date.now(); cursor.value = null; keyText.value = ''; talkText.value = ''
}
function record(action, detail) { if (!writable.value || !active.value) return; const error = sessionEvent(active.value, action, detail); if (error) ElMessage.warning(error) }
function point(e) {
  if (!running.value || active.value.kind !== 'control') return
  const rect = e.currentTarget.getBoundingClientRect(); cursor.value = { x: Math.round((e.clientX - rect.left) / rect.width * 100), y: Math.round((e.clientY - rect.top) / rect.height * 100) }
  record('鼠标定位', `(${cursor.value.x}%, ${cursor.value.y}%) · 未发送`)
}
function sendKeys() { if (!keyText.value.trim()) return; record('键盘输入', keyText.value); keyText.value = '' }
function speak() { if (!talkText.value.trim()) return; record('喊话内容预演', talkText.value); talkText.value = '' }
</script>
<template>
  <div class="teaching-page">
    <div class="page-heading"><div><h1>远控与喊话</h1><p>选择教室，建立有时限、可结束、可追溯的操作会话。</p></div><el-tag type="info" effect="plain">本地交互沙盒</el-tag></div>
    <TeachingNotice :demo-mode="demoMode" text="画面、鼠标键盘和喊话均为本地演示，不访问麦克风，不向设备传输事件。切页保留会话，到期后不可继续操作。" />
    <nav class="page-tabbar"><button :class="{ active: tab === 'workbench' }" @click="tab = 'workbench'">会话工作台</button><button :class="{ active: tab === 'history' }" @click="tab = 'history'">会话审计<span class="tab-count">{{ workspace.remoteSessions.length }}</span></button></nav>
    <div v-if="tab === 'workbench'" class="teaching-control-layout">
      <section class="teaching-panel teaching-control-settings"><h2>连接配置</h2><el-form label-position="top" :disabled="!writable || running"><el-form-item label="目标教室"><el-select v-model="roomId" filterable aria-label="远控目标教室"><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="`${r.name || r.sn}${r.online ? '' : ' · 离线'}`" /></el-select></el-form-item><el-form-item label="会话类型"><el-radio-group v-model="kind"><el-radio value="control">远程控制</el-radio><el-radio value="talk">单班喊话</el-radio></el-radio-group></el-form-item><el-form-item label="会话有效期"><el-input-number v-model="minutes" :min="1" :max="30" /><span class="teaching-unit">分钟</span></el-form-item></el-form><el-button v-if="!running" type="primary" :disabled="!writable || !room?.online" @click="start">开始演示会话</el-button><el-button v-else type="danger" plain @click="finish(active)"><el-icon><VideoPause /></el-icon>结束会话</el-button><p class="teaching-footnote">同一教室同一时刻只允许一个演示会话。离线设备不可开始。</p><div v-for="s in workspace.remoteSessions.filter(s => s.status === 'active' && s.expiresAt > now)" :key="s.id" class="teaching-session-link"><span>{{ s.roomName }}</span><el-button text type="primary" @click="selectedId = s.id; roomId = s.roomId; kind = s.kind">恢复查看</el-button></div></section>
      <section class="teaching-panel teaching-control-stage"><div class="teaching-section-head"><h2><el-icon><Monitor v-if="kind === 'control'"/><Microphone v-else/></el-icon>{{ room?.name || '请选择教室' }}</h2><small>{{ running ? `会话剩余 ${Math.ceil((active.expiresAt - now) / 1000)} 秒` : '未建立会话' }}</small></div><div class="teaching-remote-screen" :class="{ interactive: running && active.kind === 'control' }" tabindex="0" role="button" aria-label="模拟远控画面，点击定位" @click="point" @keydown.enter.prevent="record('键盘快捷键','Enter')"><PatrolScene v-if="demoMode && room" :room="room" source="screen" :offline="!room.online" :watermark="stamp" :watermark-color="settings.watermark.color" /><div v-else class="teaching-empty">真实桌面尚未接入</div><span v-if="cursor && running" class="inspection-pointer" :style="{ left: cursor.x + '%', top: cursor.y + '%' }">＋</span></div><div v-if="running" class="teaching-control-input"><template v-if="active.kind === 'control'"><el-input v-model="keyText" maxlength="100" placeholder="键盘输入预演，不发送到设备" aria-label="模拟键盘输入" @keyup.enter="sendKeys" /><el-button :disabled="!keyText.trim()" @click="sendKeys">记录输入</el-button><el-button @click="record('组合键','Ctrl+Alt+Delete · 仅记录')">Ctrl+Alt+Del</el-button></template><template v-else><el-input v-model="talkText" maxlength="200" placeholder="输入喊话内容，模拟一次发送记录" aria-label="喊话预演内容" @keyup.enter="speak"/><el-button :disabled="!talkText.trim()" @click="speak">预演喊话</el-button></template></div><div class="teaching-event-list"><div v-for="(event, i) in (active?.events || []).slice(-5).reverse()" :key="i"><time>{{ new Date(event.at).toLocaleTimeString('zh-CN') }}</time><strong>{{ event.action }}</strong><span>{{ event.detail }}</span></div><p v-if="!active" class="teaching-footnote">开始会话后，此处显示鼠标、键盘或喊话的本地记录。</p></div></section>
    </div>
    <section v-else class="teaching-panel"><div class="teaching-toolbar"><span>会话及事件保留在当前演示会话</span><span class="teaching-grow"/><el-button @click="downloadFile('remote-sessions.json', JSON.stringify(workspace.remoteSessions,null,2))">导出会话审计</el-button></div><div class="teaching-table"><el-table :data="workspace.remoteSessions"><el-table-column prop="roomName" label="教室" min-width="150"/><el-table-column label="类型" width="110"><template #default="{ row }">{{ row.kind === 'control' ? '远程控制' : '单班喊话' }}</template></el-table-column><el-table-column label="开始时间" min-width="180"><template #default="{ row }">{{ new Date(row.at).toLocaleString('zh-CN') }}</template></el-table-column><el-table-column label="状态" width="100"><template #default="{ row }"><el-tag :type="row.status === 'active' ? 'success' : 'info'">{{ { active:'演示中', ended:'已结束', expired:'已到期' }[row.status] }}</el-tag></template></el-table-column><el-table-column label="事件" width="80"><template #default="{ row }">{{ row.events.length }}</template></el-table-column><el-table-column label="操作" width="160"><template #default="{ row }"><el-button text type="primary" @click="detail = row">详情</el-button><el-button text type="danger" :disabled="!writable || row.status !== 'active'" @click="finish(row)">结束</el-button></template></el-table-column><template #empty><el-empty description="尚无演示会话" :image-size="56"/></template></el-table></div></section>
  </div>
  <el-drawer :model-value="!!detail" title="会话事件" size="min(560px, 100vw)" @close="detail = null"><template v-if="detail"><p>{{ detail.roomName }} · {{ detail.id }}</p><el-timeline><el-timeline-item v-for="(event, i) in detail.events" :key="i" :timestamp="new Date(event.at).toLocaleTimeString('zh-CN')"><strong>{{ event.action }}</strong><p>{{ event.detail }}</p></el-timeline-item></el-timeline></template></el-drawer>
</template>
