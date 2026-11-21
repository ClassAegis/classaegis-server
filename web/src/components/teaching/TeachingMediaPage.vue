<script setup>
defineOptions({ inheritAttrs: false })
import { computed, markRaw, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Upload, Search } from '@element-plus/icons-vue'
import TeachingNotice from './TeachingNotice.vue'
import { downloadFile, watermarkText } from '../../utils/patrol.js'
const props = defineProps({ workspace: Object, session: Object, settings: Object, rooms: Array, demoMode: Boolean, canWrite: Boolean })
const writable = computed(() => props.demoMode && props.canWrite)
const query = ref(''), kind = ref(''), roomId = ref(''), origin = ref(''), dates = ref([]), selection = ref([]), detail = ref(null), fileInput = ref(null), importing = ref(false), exporting = ref(false), importRoom = ref(props.rooms[0]?.id || '')
const rows = computed(() => [...props.workspace.mediaFiles, ...props.session.records.filter(r => ['巡视截图', '巡视录制'].includes(r.type)).map(r => ({ ...r, name: `${r.roomName} · ${r.type}`, kind: r.image ? 'image' : 'record', origin: 'patrol', size: r.image ? new Blob([r.image]).size : 0 }))].sort((a,b) => b.at - a.at).filter(r => (!kind.value || r.kind === kind.value) && (!roomId.value || r.roomId === roomId.value) && (!origin.value || r.origin === origin.value) && (!dates.value?.length || (r.at >= new Date(`${dates.value[0]}T00:00:00+08:00`).getTime() && r.at < new Date(`${dates.value[1]}T00:00:00+08:00`).getTime() + 86400000)) && `${r.name} ${r.roomName}`.toLowerCase().includes(query.value.trim().toLowerCase())))
const page = ref(1), paged = computed(() => rows.value.slice((page.value - 1) * 12, page.value * 12))
watch([query, kind, roomId, origin, dates], () => { page.value = 1; selection.value = [] })
watch(rows, () => { page.value = Math.min(page.value, Math.max(1, Math.ceil(rows.value.length / 12))) })
const imageUrl = r => r.url || (r.image ? `data:image/svg+xml;charset=utf-8,${encodeURIComponent(r.image)}` : '')
const size = n => n ? `${(n / 1024 / 1024).toFixed(2)} MB` : '无媒体文件'
async function readFiles(event) {
  const files = Array.from(event.target.files || []); event.target.value = ''; if (!files.length || !writable.value) return
  if (!props.rooms.some(r => r.id === importRoom.value)) return ElMessage.warning('请先选择关联教室')
  importing.value = true
  const staged = []
  try {
    if (files.length > 20) throw new Error('每批最多 20 个文件')
    if (files.some(f => f.size > 20 * 1024 * 1024 || !f.size || !['image/png','image/jpeg','image/webp','video/mp4','video/webm'].includes(f.type))) throw new Error('支持 PNG/JPEG/WebP/MP4/WebM，每个文件 1 B—20 MB')
    if (props.workspace.mediaFiles.reduce((n,f) => n + f.size,0) + files.reduce((n,f) => n + f.size,0) > 100 * 1024 * 1024) throw new Error('本次会话本地文件合计不能超过 100 MB')
    for (const file of files) staged.push({ id: crypto.randomUUID(), name: file.name, file: markRaw(file), url: URL.createObjectURL(file), mime: file.type, size: file.size, kind: file.type.startsWith('video/') ? 'video' : 'image', origin: 'local', roomId: importRoom.value, roomName: props.rooms.find(r => r.id === importRoom.value)?.name, at: Date.now(), watermark: watermarkText(props.settings.watermark, '演示管理员', '本地导入'), content: '用户本地文件，仅浏览器内使用；未上传，未重新编码或压制水印。' })
    props.workspace.mediaFiles.push(...staged); ElMessage.success(`已载入 ${staged.length} 个本地文件，未上传`)
  } catch(e) { staged.forEach(f => URL.revokeObjectURL(f.url)); ElMessage.error(e.message) } finally { importing.value = false }
}
function download(row) {
  if (row.file) { const a = document.createElement('a'); a.href = row.url; a.download = row.name; a.click() }
  else if (row.image) downloadFile(`${row.id}-示意截图.svg`, row.image, 'image/svg+xml')
  else downloadFile(`${row.id}-录制记录.json`, JSON.stringify(manifest(row),null,2))
}
function manifest(r) { return { id:r.id, name:r.name, roomId:r.roomId, roomName:r.roomName, kind:r.kind, origin:r.origin, at:r.at, size:r.size, watermark:r.watermark || '', content:r.content || '', mediaAvailable: !!(r.file || r.image), watermarkApplied: !!r.image, note: r.file ? '原始本地文件，未压制水印' : r.image ? '本地生成的示意 SVG，含画面水印' : '模拟录制记录，不含视频' } }
async function exportZip() {
  if (exporting.value || !selection.value.length) return
  exporting.value = true
  const selected = [...selection.value]
  try {
    const { zipSync, strToU8 } = await import('fflate')
    const entries = { 'manifest.json': strToU8(JSON.stringify({ exportedAt: new Date().toISOString(), sample:true, files:selected.map(manifest) },null,2)) }
    for (const row of selected) {
      const name = `${row.id}-${row.name.replace(/[\\/:*?"<>|\x00-\x1f]/g, '_')}`
      if (row.file) entries[`media/${name}`] = new Uint8Array(await row.file.arrayBuffer())
      else if (row.image) entries[`media/${name}.svg`] = strToU8(row.image)
    }
    downloadFile('classaegis-patrol-media.zip', zipSync(entries, { level: 0 }), 'application/zip')
    ElMessage.success('已打包实际可用文件及记录清单；模拟录制无视频')
  } catch(e) { ElMessage.error(`打包失败：${e.message}`) } finally { exporting.value = false }
}
async function remove(row) {
  if (!writable.value || row.origin !== 'local') return
  try { await ElMessageBox.confirm(`移除本次会话中的“${row.name}”？原文件不受影响。`, '移除本地影像', { confirmButtonText:'移除',cancelButtonText:'取消' }); URL.revokeObjectURL(row.url); props.workspace.mediaFiles = props.workspace.mediaFiles.filter(f => f.id !== row.id); if (detail.value?.id === row.id) detail.value = null } catch { /* 取消 */ }
}
</script>
<template>
  <div class="teaching-page">
    <div class="page-heading"><div><h1>影像资料</h1><p>集中检索巡视截图、录制记录与本地影像，按教室回看与导出。</p></div><el-button type="primary" :loading="exporting" :disabled="!selection.length" @click="exportZip"><el-icon><Download /></el-icon>打包所选 {{ selection.length || '' }}</el-button></div>
    <TeachingNotice :demo-mode="demoMode" text="巡视截图为示意 SVG，模拟录制没有视频。本地文件可以真实播放、下载；仅保存在浏览器内存，未上传、未压制水印。" />
    <section class="teaching-panel">
      <div class="teaching-toolbar"><el-select v-model="importRoom" filterable aria-label="导入影像关联教室" placeholder="关联教室"><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="r.name || r.sn" /></el-select><el-button :disabled="!writable || importing" :loading="importing" @click="fileInput?.click()"><el-icon><Upload /></el-icon>载入本地影像</el-button><input ref="fileInput" hidden type="file" multiple accept=".png,.jpg,.jpeg,.webp,.mp4,.webm" aria-label="本地影像文件" @change="readFiles"/><span class="teaching-grow"/><small>会话用量 {{ size(workspace.mediaFiles.reduce((n,f) => n + f.size,0)) }} / 100 MB</small></div>
      <div class="teaching-toolbar compact"><el-input v-model="query" clearable placeholder="搜索文件或教室" aria-label="搜索影像"><template #prefix><el-icon><Search/></el-icon></template></el-input><el-select v-model="kind" clearable placeholder="全部类型"><el-option label="图片 / 截图" value="image"/><el-option label="本地视频" value="video"/><el-option label="模拟录制记录" value="record"/></el-select><el-select v-model="roomId" clearable filterable placeholder="全部教室"><el-option v-for="r in rooms" :key="r.id" :value="r.id" :label="r.name || r.sn"/></el-select><el-select v-model="origin" clearable placeholder="全部来源"><el-option label="本地导入" value="local"/><el-option label="巡视记录" value="patrol"/></el-select><el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" aria-label="影像日期范围"/></div>
      <div class="teaching-table"><el-table :data="paged" row-key="id" @selection-change="selection = $event"><el-table-column type="selection" width="42"/><el-table-column label="影像资料" min-width="230"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="teaching-secondary">{{ row.origin === 'local' ? '本地文件' : row.image ? '示意截图' : '模拟录制 · 无视频' }} · {{ size(row.size) }}</small></template></el-table-column><el-table-column prop="roomName" label="关联教室" min-width="140"/><el-table-column label="时间" min-width="175"><template #default="{ row }">{{ new Date(row.at).toLocaleString('zh-CN') }}</template></el-table-column><el-table-column label="操作" width="210" fixed="right"><template #default="{ row }"><el-button text type="primary" @click="detail = row">{{ row.kind === 'record' ? '记录详情' : '查看 / 播放' }}</el-button><el-button text @click="download(row)">{{ row.kind === 'record' ? '清单' : '下载' }}</el-button><el-button v-if="row.origin === 'local'" text type="danger" :disabled="!writable" @click="remove(row)">移除</el-button></template></el-table-column><template #empty><el-empty description="暂无影像，可载入本地文件或在巡视中截图" :image-size="56"/></template></el-table></div>
      <div class="teaching-pagination"><small>共 {{ rows.length }} 条 · 日期按校园时间筛选</small><el-pagination :current-page="Math.min(page, Math.max(1,Math.ceil(rows.length/12)))" :page-size="12" :total="rows.length" layout="prev, pager, next" @current-change="page = $event"/></div>
    </section>
  </div>
  <el-dialog :model-value="!!detail" title="影像详情与回放" width="900px" class="teaching-dialog" destroy-on-close @close="detail = null"><template v-if="detail"><video v-if="detail.kind === 'video'" :src="detail.url" class="teaching-media-player" controls preload="metadata" @error="ElMessage.warning('浏览器无法解码此视频，请下载原文件播放')"/><img v-else-if="detail.kind === 'image'" :src="imageUrl(detail)" :alt="detail.name" class="teaching-media-player" @error="ElMessage.warning('图片无法解码，请检查原文件')"/><div v-else class="teaching-empty">此条为模拟录制记录，未生成可回放的视频。</div><h3>{{ detail.name }}</h3><p>{{ detail.content }}</p><p class="teaching-footnote">水印快照：{{ detail.watermark || '此记录未保存水印快照' }}</p><p v-if="detail.origin === 'local'" class="teaching-footnote">原始本地文件预览，水印策略仅附在导出清单中，未修改媒体。</p></template><template #footer><el-button @click="detail = null">关闭</el-button><el-button v-if="detail" type="primary" @click="download(detail)">{{ detail.kind === 'record' ? '下载记录清单' : '下载媒体文件' }}</el-button></template></el-dialog>
</template>
