<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
const props = defineProps({ modelValue: Boolean, demoMode: Boolean, canWrite: Boolean, rooms: Array })
const emit = defineEmits(['update:modelValue'])
const writable = computed(() => props.demoMode && props.canWrite)
const cameras = ref(props.demoMode ? [{ id: 'cam-example', name: '一年级 1 班 · 前置', roomId: 'preview-0', host: '192.0.2.21', port: 554, stream: '', username: '' }] : [])
const open = ref(false), error = ref(''), form = reactive({ id: '', name: '', roomId: '', host: '', port: 554, stream: '', username: '', password: '' })
function edit(camera) { Object.assign(form, { id: '', name: '', roomId: '', host: '', port: 554, stream: '', username: '', password: '' }, camera || {}); error.value = ''; open.value = true }
function save() {
  if (!writable.value) return
  if (!form.name.trim() || !form.roomId || !form.host.trim()) { error.value = '请填写名称、设备 IP 或主机名，并关联教室'; return }
  if (!/^[a-zA-Z0-9.:-]+$/.test(form.host) || !Number.isInteger(form.port) || form.port < 1 || form.port > 65535) { error.value = '请输入有效主机名与端口（1—65535）'; return }
  if (form.stream && !/^rtsps?:\/\//i.test(form.stream)) { error.value = '流地址应以 rtsp:// 或 rtsps:// 开头'; return }
  const value = { ...form, id: form.id || crypto.randomUUID() }; delete value.password
  const index = cameras.value.findIndex(camera => camera.id === value.id)
  if (index >= 0) cameras.value[index] = value; else cameras.value.push(value)
  form.password = ''; open.value = false; ElMessage.success('已保存演示配置；未连接或检测摄像头')
}
</script>
<template>
  <el-dialog :model-value="modelValue" title="关联网络摄像头" width="850px" class="patrol-camera-dialog" @close="emit('update:modelValue', false)"><p class="inspection-hint">维护摄像头名称、地址与教室关联；配置仅保留在本次页面会话，不连接网络摄像头。</p><el-button type="primary" :disabled="!writable" @click="edit()">添加摄像头</el-button><div class="patrol-table-scroll"><el-table :data="cameras"><el-table-column prop="name" label="摄像头名称" min-width="180" /><el-table-column label="关联教室" min-width="130"><template #default="{ row }">{{ rooms.find(room => room.id === row.roomId)?.name || '未关联' }}</template></el-table-column><el-table-column label="地址" min-width="155"><template #default="{ row }">{{ row.host }}:{{ row.port }}</template></el-table-column><el-table-column label="状态" width="115"><template #default><el-tag type="info">演示 · 未检测</el-tag></template></el-table-column><el-table-column label="操作" width="130"><template #default="{ row }"><el-button text type="primary" :disabled="!writable" @click="edit(row)">编辑</el-button><el-button text type="danger" :disabled="!writable" @click="cameras = cameras.filter(item => item.id !== row.id)">移除</el-button></template></el-table-column></el-table></div></el-dialog>
  <el-dialog v-model="open" :title="form.id ? '编辑摄像头' : '添加摄像头'" width="540px" append-to-body class="patrol-form-dialog" @closed="form.password = ''"><el-form label-position="top" @submit.prevent="save"><el-form-item label="名称" required><el-input v-model="form.name" maxlength="60" placeholder="例如：一年级 1 班 · 前置" /></el-form-item><el-form-item label="关联教室" required><el-select v-model="form.roomId" placeholder="选择教室" aria-label="关联摄像头教室"><el-option v-for="room in rooms" :key="room.id" :label="room.name || room.sn" :value="room.id" /></el-select></el-form-item><div class="patrol-camera-address"><el-form-item label="设备 IP 或主机名" required><el-input v-model="form.host" placeholder="192.0.2.21" /></el-form-item><el-form-item label="端口" required><el-input-number v-model="form.port" :min="1" :max="65535" controls-position="right" /></el-form-item></div><el-form-item label="RTSP 流地址（可选）"><el-input v-model="form.stream" placeholder="rtsp://192.0.2.21/live" /></el-form-item><div class="patrol-camera-address"><el-form-item label="用户名（可选）"><el-input v-model="form.username" autocomplete="off" /></el-form-item><el-form-item label="密码（不保存）"><el-input v-model="form.password" type="password" autocomplete="new-password" /></el-form-item></div><el-alert v-if="error" :title="error" type="error" :closable="false" /></el-form><template #footer><el-button @click="open = false">取消</el-button><el-button type="primary" :disabled="!writable" @click="save">保存演示配置</el-button></template></el-dialog>
</template>
