<script setup>
import { computed, markRaw, onBeforeUnmount, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Upload } from '@element-plus/icons-vue'
import { assetKinds, assetInUse, validateAsset } from '../../utils/information-workspace.js'
import InformationAssetPreview from './InformationAssetPreview.vue'
const props=defineProps({ workspace:Object, writable:Boolean })
const query=ref(''), kind=ref(''), input=ref(null), busy=ref(false), preview=ref(null), websiteOpen=ref(false), website=ref({ name:'',url:'' }), error=ref('')
const rows=computed(()=>props.workspace.assets.filter(a=>(!kind.value || a.kind===kind.value) && a.name.toLowerCase().includes(query.value.trim().toLowerCase())))
const localBytes=computed(()=>props.workspace.assets.reduce((n,a)=>n+a.size,0))
let disposed=false
onBeforeUnmount(()=>{disposed=true})
function inspectMedia(file,url) {
  return new Promise((resolve,reject)=>{
    const type=file.type.split('/')[0], media=document.createElement(type==='image'?'img':type)
    const cleanup=()=>{ clearTimeout(timer); media.onload=null; media.onloadedmetadata=null; media.onerror=null; if(type!=='image'){media.removeAttribute('src');media.load()} }
    const finish=(error)=>{const duration=Number.isFinite(media.duration)?Math.ceil(media.duration):0; cleanup(); error?reject(error):resolve(duration)}
    const timer=setTimeout(()=>finish(new Error(`媒体解码超时：${file.name}`)),10000)
    media.onload=()=>finish(); media.onloadedmetadata=()=>finish(); media.onerror=()=>finish(new Error(`浏览器无法解码：${file.name}`)); if(type!=='image')media.preload='metadata'; media.src=url
  })
}
async function readFiles(event) {
  const files=Array.from(event.target.files || []); event.target.value=''
  if(!props.writable || busy.value || !files.length)return
  busy.value=true; const staged=[]
  try{
    if(files.length>10 || props.workspace.assets.length+files.length>100)throw new Error('每批最多 10 个文件，会话内最多 100 项素材')
    const allowed=['image/png','image/jpeg','image/webp','image/gif','audio/mpeg','audio/wav','audio/x-wav','audio/ogg','audio/mp4','video/mp4','video/webm']
    if(files.some(f=>!allowed.includes(f.type) || !f.size || f.size>30*1024**2))throw new Error('支持 PNG/JPG/WebP/GIF、MP3/WAV/OGG/M4A、MP4/WebM，单文件上限 30 MiB')
    if(localBytes.value+files.reduce((n,f)=>n+f.size,0)>120*1024**2)throw new Error('会话素材总量不能超过 120 MiB')
    for(const file of files){
      const asset={ id:crypto.randomUUID(), name:file.name.slice(0,80),kind:file.type.split('/')[0],file:markRaw(file),url:URL.createObjectURL(file),size:file.size,origin:'local' }
      staged.push(asset); asset.duration=await inspectMedia(file,asset.url)
      if(disposed)throw new Error('页面已关闭，已取消本批素材载入')
    }
    props.workspace.assets.push(...staged); ElMessage.success(`已载入 ${staged.length} 项本地素材，未上传`)
  }catch(e){ staged.forEach(a=>URL.revokeObjectURL(a.url)); ElMessage.error(e.message) }finally{busy.value=false}
}
function saveWebsite(){
  if(!props.writable)return
  const value={ id:crypto.randomUUID(),name:website.value.name.trim(),url:website.value.url.trim(),kind:'url',size:0,origin:'url' }
  error.value=validateAsset(value); if(error.value)return
  if(props.workspace.assets.length>=100){error.value='素材数量已达上限';return}
  props.workspace.assets.push(value); websiteOpen.value=false; ElMessage.success('网址已加入本次会话素材库')
}
async function remove(row){
  if(!props.writable)return
  if(assetInUse(props.workspace,row.id))return ElMessage.warning('此素材已被设置、发布记录或直播记录引用，请保留以便追溯')
  try{await ElMessageBox.confirm(`移除素材“${row.name}”？本地原文件不受影响。`,'移除素材',{confirmButtonText:'移除',cancelButtonText:'取消'});if(row.origin==='local')URL.revokeObjectURL(row.url);props.workspace.assets=props.workspace.assets.filter(a=>a.id!==row.id);if(preview.value?.id===row.id)preview.value=null}catch{/* 用户取消 */}
}
</script>
<template><section class="information-panel"><div class="information-toolbar"><el-input v-model="query" clearable placeholder="搜索素材名称" aria-label="搜索素材"/><el-select v-model="kind" clearable placeholder="全部类型" aria-label="素材类型"><el-option v-for="(name,key) in assetKinds" :key="key" :value="key" :label="name"/></el-select><span class="information-grow"/><small>{{ (localBytes/1024**2).toFixed(1) }} / 120 MiB</small><el-button :disabled="!writable" @click="website={name:'',url:''};error='';websiteOpen=true" :icon="Plus">添加网址</el-button><el-button type="primary" :disabled="!writable" :loading="busy" :icon="Upload" @click="input?.click()">载入本地素材</el-button><input ref="input" hidden type="file" multiple accept=".png,.jpg,.jpeg,.webp,.gif,.mp3,.wav,.ogg,.m4a,.mp4,.webm" aria-label="载入信息发布素材" @change="readFiles"/></div><div class="information-table"><el-table :data="rows" empty-text="暂无素材，可载入图片、音频或视频"><el-table-column label="素材" min-width="245"><template #default="{row}"><div class="information-asset-cell"><img v-if="row.kind==='image'" :src="row.url" alt=""/><span v-else class="information-asset-type">{{ assetKinds[row.kind] }}</span><div><strong>{{ row.name }}</strong><small class="information-secondary">{{ row.origin==='builtin'?'内置本地样例':row.origin==='local'?'浏览器内存 · 未上传':'网址' }}{{ row.duration ? ` · ${row.duration} 秒`:'' }}</small></div></div></template></el-table-column><el-table-column label="类型" width="90"><template #default="{row}">{{ assetKinds[row.kind] }}</template></el-table-column><el-table-column label="引用" width="100"><template #default="{row}">{{ assetInUse(workspace,row.id)?'已引用':'未引用' }}</template></el-table-column><el-table-column label="操作" width="160"><template #default="{row}"><el-button link type="primary" @click="preview=row">预览</el-button><el-button link :disabled="!writable" @click="remove(row)">移除</el-button></template></el-table-column></el-table></div><p class="information-footnote inset">节目单、壁纸和直播共用此素材库。音视频可在浏览器真实播放；内置提示音由脚本合成，需手动点击播放。</p></section><el-dialog :model-value="!!preview" :title="preview?.name || '素材预览'" width="780px" class="information-dialog" destroy-on-close @close="preview=null"><InformationAssetPreview :asset="preview"/></el-dialog><el-dialog v-model="websiteOpen" title="添加网址素材" width="500px" class="information-dialog" destroy-on-close><el-form label-position="top"><el-form-item label="素材名称"><el-input v-model="website.name" maxlength="80"/></el-form-item><el-form-item label="HTTP / HTTPS 地址"><el-input v-model="website.url" placeholder="https://example.com"/></el-form-item></el-form><el-alert v-if="error" :title="error" type="error" :closable="false"/><template #footer><el-button @click="websiteOpen=false">取消</el-button><el-button type="primary" :disabled="!writable" @click="saveWebsite">加入素材库</el-button></template></el-dialog></template>
