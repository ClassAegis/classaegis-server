<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Monitor, VideoCamera, Microphone, Headset, Camera, VideoPlay, VideoPause, EditPen, ChatDotRound, Star, Lock, SwitchButton, FullScreen, Mouse } from '@element-plus/icons-vue'
import PatrolScene from './PatrolScene.vue'
import { downloadFile } from '../../utils/patrol.js'

const props = defineProps({ room: Object, demoMode: Boolean, canWrite: Boolean, watermark: String, watermarkColor: String, records: Array, initialSource: String })
const emit = defineEmits(['close', 'record', 'inspect-device'])
const view = ref('screen'), sound = ref(false), talk = ref(false), volume = ref(60), locked = ref(false)
const wide = ref(false), recordingAt = ref(0), seconds = ref(0), scene = ref(null), editor = ref('')
const content = ref(''), messageMode = ref('置顶消息'), score = ref(4), remote = ref(false), pointer = ref(null)
let clock
const available = computed(() => props.demoMode && props.canWrite && props.room?.online)
const roomRecords = computed(() => (props.records || []).filter(row => row.roomId === props.room?.id).slice(0, 4))
const source = computed(() => view.value === 'screen' ? 'screen' : 'camera')
function add(type, extra = {}, room = props.room) { if (room) emit('record', { type, roomId: room.id, roomName: room.name || room.sn, watermark: props.watermark, ...extra }) }
function stopRecording(room = props.room) {
  if (!recordingAt.value) return
  const duration = Math.max(1, Math.floor((Date.now() - recordingAt.value) / 1000))
  add('巡视录制', { content: `模拟录制 ${duration} 秒；未生成视频文件。`, duration }, room)
  recordingAt.value = 0; clearInterval(clock)
}
watch(() => props.room, (room, previous) => {
  if (previous) stopRecording(previous)
  view.value = props.initialSource === 'camera' ? 'front' : 'screen'; sound.value = false; talk.value = false; locked.value = false; remote.value = false; pointer.value = null
})
function close() { stopRecording(); editor.value = ''; emit('close') }
onBeforeUnmount(() => stopRecording())
function toggleRecording() {
  if (!available.value) return
  if (recordingAt.value) { stopRecording(); return }
  recordingAt.value = Date.now(); seconds.value = 0
  clock = setInterval(() => { seconds.value = Math.floor((Date.now() - recordingAt.value) / 1000) }, 1000)
}
function capture() {
  if (!available.value) return
  const node = scene.value?.querySelector('svg')?.cloneNode(true)
  if (!node) return
  const label = document.createElementNS('http://www.w3.org/2000/svg', 'text')
  label.setAttribute('x', '15'); label.setAttribute('y', '345'); label.setAttribute('fill', '#778b9b'); label.setAttribute('font-size', '10')
  label.textContent = 'ClassAegis 前端示意截图 · 非真实教室画面'
  node.appendChild(label)
  const image = new XMLSerializer().serializeToString(node)
  add('巡视截图', { content: `${view.value === 'screen' ? '设备画面' : '摄像头'}示意图，非实际媒体截图。`, image })
  downloadFile(`classaegis-demo-${props.room.sn}.svg`, image, 'image/svg+xml;charset=utf-8')
  ElMessage.success('已下载示意图，并加入演示巡视记录')
}
function submit() {
  if (!available.value || !content.value.trim()) return
  add(editor.value, { content: content.value.trim(), ...(editor.value === '教学评价' ? { score: score.value } : {}), ...(editor.value === '发布消息' ? { mode: messageMode.value } : {}) })
  editor.value = ''; content.value = ''; ElMessage.success('已保存到本次演示记录')
}
function edit(type) { if (!available.value) return; editor.value = type; content.value = '' }
function toggleTalk() {
  if (!available.value) return
  talk.value = !talk.value
  if (!talk.value) add('远程喊话', { content: '完成一次喊话交互演示；未访问麦克风，未传输声音。' })
}
function control(type) {
  if (!available.value) return
  if (type === '锁屏') { locked.value = !locked.value; add('基础指令', { content: locked.value ? '模拟锁屏' : '模拟解锁' }) }
  else if (type === '关机') edit('基础指令')
}
function shutdown() {
  if (!available.value) return
  stopRecording(); add('基础指令', { content: '模拟关机确认；未发送设备指令。' }); editor.value = ''; emit('close')
}
function remoteClick(event) {
  if (!remote.value || !available.value) return
  const bounds = event.currentTarget.getBoundingClientRect()
  pointer.value = { x: (event.clientX - bounds.left) / bounds.width * 100, y: (event.clientY - bounds.top) / bounds.height * 100 }
  add('远程控制', { content: `模拟桌面定位 (${Math.round(pointer.value.x)}%, ${Math.round(pointer.value.y)}%)；未发送鼠标事件。` })
}
</script>

<template>
  <el-dialog :model-value="Boolean(room)" :title="room?.name || room?.sn || '教室巡视'" :width="wide ? '96%' : '1120px'" class="patrol-room-dialog" destroy-on-close :before-close="close">
    <template v-if="room">
      <div class="inspection-meta"><span><i class="status-dot" :class="{ 'is-muted': !room.online }"></i>{{ room.online ? '在线' : '离线' }}</span><span>{{ room.sn }}</span><span>{{ room.lesson || '暂无课表' }}<template v-if="room.teacher"> · {{ room.teacher }}</template></span><el-tag size="small" type="info">{{ demoMode ? '交互演示' : '媒体未接入' }}</el-tag></div>
      <div class="inspection-viewer">
        <div class="inspection-primary">
          <div ref="scene" class="inspection-picture" :class="{ 'remote-active': remote }" @click="remoteClick">
            <PatrolScene v-if="demoMode" :room="room" :source="source" :angle="view === 'back' ? 'back' : 'front'" :watermark="watermark" :watermark-color="watermarkColor" :offline="!room.online" :locked="locked" />
            <div v-else class="inspection-unavailable"><el-icon><Monitor /></el-icon><strong>实时画面尚未接入</strong><p>可查看设备详情与现有指令能力。</p></div>
            <span v-if="recordingAt" class="inspection-recording">● 模拟录制 {{ seconds }}s</span>
            <span v-if="pointer && remote" class="inspection-pointer" :style="{ left: pointer.x + '%', top: pointer.y + '%' }">＋</span>
          </div>
          <div class="inspection-player"><span>{{ view === 'screen' ? '设备画面' : view === 'back' ? '后置摄像头' : '前置摄像头' }} <small>· {{ demoMode ? '本地示意画面' : '等待媒体能力' }}</small></span><div><el-button text :type="sound ? 'primary' : ''" :disabled="!available" :aria-pressed="sound" aria-label="切换监听声音" @click="sound = !sound"><el-icon><Headset /></el-icon>{{ sound ? '监听演示已开' : '声音关闭' }}</el-button><el-button text aria-label="放大巡视画面" :aria-pressed="wide" @click="wide = !wide"><el-icon><FullScreen /></el-icon></el-button></div></div>
        </div>
        <div class="inspection-sources" aria-label="教室画面来源">
          <button v-for="item in [['screen', '设备画面', Monitor], ['front', '前置摄像头', VideoCamera], ['back', '后置摄像头', VideoCamera]]" :key="item[0]" :class="{ active: view === item[0] }" :aria-label="item[1]" :aria-pressed="view === item[0]" @click="view = item[0]">
            <PatrolScene v-if="demoMode" :room="room" :source="item[0] === 'screen' ? 'screen' : 'camera'" :angle="item[0]" :offline="!room.online" :watermark="watermark" :watermark-color="watermarkColor" /><span><el-icon><component :is="item[2]" /></el-icon>{{ item[1] }}</span>
          </button>
        </div>
      </div>
      <div class="inspection-actions" aria-label="巡视操作">
        <el-button :disabled="!available" @click="control('锁屏')"><el-icon><Lock /></el-icon>{{ locked ? '模拟解锁' : '锁屏' }}</el-button>
        <el-button :disabled="!available" @click="control('关机')"><el-icon><SwitchButton /></el-icon>关机</el-button>
        <el-button :disabled="!available" :type="remote ? 'primary' : ''" :aria-pressed="remote" @click="remote = !remote"><el-icon><Mouse /></el-icon>远程控制</el-button>
        <el-button :disabled="!available" @click="edit('发布消息')"><el-icon><ChatDotRound /></el-icon>发布消息</el-button>
        <el-button :disabled="!available" @click="edit('巡视备注')"><el-icon><EditPen /></el-icon>巡视备注</el-button>
        <el-button :disabled="!available" @click="capture"><el-icon><Camera /></el-icon>巡视截图</el-button>
        <el-button :disabled="!available" :type="recordingAt ? 'danger' : ''" @click="toggleRecording"><el-icon><VideoPause v-if="recordingAt" /><VideoPlay v-else /></el-icon>{{ recordingAt ? '结束录制' : '巡视录制' }}</el-button>
        <el-button :disabled="!available" :type="talk ? 'primary' : ''" :aria-pressed="talk" @click="toggleTalk"><el-icon><Microphone /></el-icon>{{ talk ? '结束喊话' : '远程喊话' }}</el-button>
        <el-button :disabled="!available" @click="edit('教学评价')"><el-icon><Star /></el-icon>教学评价</el-button>
      </div>
      <div v-if="sound" class="inspection-audio"><span>监听音量（演示）</span><el-slider v-model="volume" aria-label="监听演示音量" /><small>{{ volume }}% · 未播放真实声音</small></div>
      <p class="inspection-hint">{{ demoMode ? '本页为前端交互演示；截图导出示意 SVG，录制仅记录时长，控制、消息与喊话均不会下发。' : '实时媒体与巡视控制尚未接入；此处不生成巡视数据。' }}<span v-if="remote"> 点击主画面可模拟鼠标定位。</span><span v-if="talk"> 正在演示喊话，不访问麦克风。</span></p>
      <div class="inspection-recent"><h3>本教室最近记录 <small>本次页面会话</small></h3><div v-for="row in roomRecords" :key="row.id"><span>{{ row.type }}</span><p>{{ row.content }}</p><time>{{ new Date(row.at).toLocaleTimeString('zh-CN', { hour12: false }) }}</time></div><p v-if="!roomRecords.length" class="inspection-hint">暂无记录，可添加巡视备注或教学评价。</p></div>
    </template>
    <template #footer><el-button v-if="!demoMode" @click="emit('inspect-device', room); close()">查看设备详情</el-button><el-button @click="close">结束巡视</el-button></template>
  </el-dialog>
  <el-dialog :model-value="Boolean(editor)" :title="editor === '基础指令' ? '模拟关机' : editor" width="520px" class="patrol-form-dialog" append-to-body @close="editor = ''">
    <p class="inspection-hint">仅保存本次演示交互，不会发送到设备。</p>
    <template v-if="editor === '基础指令'"><p>确认对 {{ room?.name }} 进行关机交互演示？</p></template>
    <el-form v-else label-position="top" @submit.prevent="submit">
      <el-form-item v-if="editor === '发布消息'" label="显示方式"><el-radio-group v-model="messageMode"><el-radio-button value="置顶消息">置顶消息</el-radio-button><el-radio-button value="跑马灯">跑马灯</el-radio-button></el-radio-group></el-form-item>
      <el-form-item v-if="editor === '教学评价'" label="教学评分"><el-rate v-model="score" :allow-half="false" aria-label="教学评分" /></el-form-item>
      <el-form-item :label="editor === '发布消息' ? '消息内容' : '记录内容'"><el-input v-model="content" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="请输入内容" /></el-form-item>
    </el-form>
    <template #footer><el-button @click="editor = ''">取消</el-button><el-button type="primary" :disabled="!available || (editor !== '基础指令' && !content.trim())" @click="editor === '基础指令' ? shutdown() : submit()">{{ editor === '基础指令' ? '确认模拟关机' : '保存演示记录' }}</el-button></template>
  </el-dialog>
</template>
