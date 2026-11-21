<script setup>
import { inject, onActivated, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { bytesLabel } from '../operations/useOperations.js'
import SmartTargets from './SmartTargets.vue'
const ctx=inject('smart-console'), data=ref({items:[],settings:{}}), input=ref(null), loading=ref(false), settings=reactive({})
const selected=ref(null), targets=ref([]), distributing=ref(false), result=ref('')
function selectTargets(row) {
  selected.value=row
  targets.value=[]
}
async function distribute() {
  if (distributing.value || !targets.value.length) return
  distributing.value=true
  try {
    const task=await ctx.api('/api/v1/ops/resource-cache/files/'+selected.value.hash+'/distribute',
      {method:'POST',body:JSON.stringify({deviceIds:targets.value})})
    result.value=task.taskId
    selected.value=null
    ElMessage.success('已创建分发任务')
  } catch(error) { ElMessage.error(error.message) }
  finally { distributing.value=false }
}
async function refresh() {
  loading.value=true
  try {
    data.value=await ctx.api('/api/v1/ops/resource-cache?limit=100')
    const { revision, quota_mb, max_mbps, concurrency, resume, start_time, end_time }=data.value.settings
    Object.assign(settings,{revision,quotaMB:quota_mb,maxMbps:max_mbps,concurrency,resume,start:start_time,end:end_time})
  } catch(e) { ElMessage.error(e.message) }
  finally { loading.value=false }
}
async function save(){try{await ctx.api('/api/v1/ops/resource-cache/settings',{method:'PUT',body:JSON.stringify({...settings,revision:settings.revision||0})});ElMessage.success('缓存设置已保存');await refresh()}catch(e){ElMessage.error(e.message)}}
async function upload(e){const file=e.target.files?.[0];e.target.value='';if(!file)return;if(!file.size || file.size>32*1048576)return ElMessage.warning('文件大小须为 1 字节至 32 MiB');try{await ctx.api('/api/v1/ops/resource-cache/files?name='+encodeURIComponent(file.name),{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:file});ElMessage.success('文件已写入缓存');await refresh()}catch(err){ElMessage.error(err.message)}}
async function download(row) {
  try {
    const response=await ctx.api('/api/v1/ops/resource-cache/files/'+row.hash,{rawResponse:true})
    const url=URL.createObjectURL(await response.blob())
    const link=document.createElement('a')
    link.href=url
    link.download=row.names[0]
    link.click()
    setTimeout(()=>URL.revokeObjectURL(url),1000)
  } catch(error) { ElMessage.error(error.message) }
}
async function remove(hash){try{await ctx.api('/api/v1/ops/resource-cache/files/'+hash,{method:'DELETE'});await refresh()}catch(e){ElMessage.error(e.message)}}
onActivated(refresh)
</script>
<template>
  <div class="smart-stack">
    <section class="fx-panel">
      <div class="fx-section-title"><div><h3>传输设置</h3><p>下载时段按校园时间计算，起止相同表示全天。</p></div></div>
      <el-form :disabled="!ctx.editable || loading" label-position="top" @submit.prevent>
        <div class="fx-form-grid">
          <el-form-item label="缓存配额（MiB）"><el-input-number v-model="settings.quotaMB" :min="16" :max="65536"/></el-form-item>
          <el-form-item label="总带宽上限（Mbps）"><el-input-number v-model="settings.maxMbps" :min="1" :max="10000"/></el-form-item>
          <el-form-item label="并发下载数"><el-input-number v-model="settings.concurrency" :min="1" :max="32"/></el-form-item>
          <el-form-item label="断点续传"><el-switch v-model="settings.resume"/></el-form-item>
          <el-form-item label="下载开始"><el-time-select v-model="settings.start" start="00:00" end="23:59" step="00:01" :clearable="false"/></el-form-item>
          <el-form-item label="下载结束"><el-time-select v-model="settings.end" start="00:00" end="23:59" step="00:01" :clearable="false"/></el-form-item>
        </div>
        <el-button type="primary" @click="save">保存设置</el-button>
      </el-form>
    </section>
    <section class="fx-panel">
      <div class="fx-section-title">
        <div><h3>缓存文件</h3><p>{{data.total || 0}} 份文件 · {{bytesLabel(data.usedBytes || 0)}}</p></div>
        <el-button type="primary" :disabled="!ctx.editable" @click="input.click()">上传文件</el-button>
        <input ref="input" type="file" hidden @change="upload"/>
      </div>
      <el-table v-loading="loading" :data="data.items">
        <el-table-column label="文件名"><template #default="{row}">{{row.names.join('、')}}</template></el-table-column>
        <el-table-column prop="hash" label="SHA-256" show-overflow-tooltip/>
        <el-table-column label="大小" width="100"><template #default="{row}">{{bytesLabel(row.byte_size)}}</template></el-table-column>
        <el-table-column prop="hits" label="重复次数" width="100"/>
        <el-table-column label="操作" width="180"><template #default="{row}">
          <el-button link type="primary" @click="download(row)">下载</el-button>
          <el-button link type="primary" :disabled="!ctx.editable" @click="selectTargets(row)">分发</el-button>
          <el-button link :disabled="!ctx.editable" @click="remove(row.hash)">移除</el-button>
        </template></el-table-column>
      </el-table>
    </section>
    <el-alert v-if="result" :title="'最近分发任务 '+result" type="success">
      <el-button link type="primary" @click="ctx.navigate('commands')">查看指令记录</el-button>
    </el-alert>
    <el-dialog :model-value="!!selected" title="分发到终端" @close="selected=null" :show-close="!distributing"
      :close-on-click-modal="!distributing" :close-on-press-escape="!distributing">
      <el-form label-position="top"><el-form-item :label="selected?.names[0]">
        <SmartTargets v-model="targets" :disabled="distributing"/>
      </el-form-item></el-form>
      <template #footer>
        <el-button :disabled="distributing" @click="selected=null">关闭</el-button>
        <el-button type="primary" :loading="distributing" :disabled="!targets.length" @click="distribute">开始分发</el-button>
      </template>
    </el-dialog>
  </div>
</template>
