<script setup>
import { inject, onActivated, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { configDiff } from '../../utils/smart-workspace.js'
import { parseObject } from '../../utils/campus.js'
const ctx=inject('smart-console'), policies=ref([]), selected=ref(null), history=ref([]), conflicts=ref([]), loading=ref(false), reason=ref(''), diff=ref(null)
let selection=0
async function refresh(){loading.value=true;try{const data=await ctx.api('/api/v1/ops/extensions/policies?limit=100');policies.value=data.items||[];if(selected.value)await detail(selected.value)}catch(e){ElMessage.error(e.message)}finally{loading.value=false}}
async function detail(row) {
  const request=++selection
  selected.value=row
  history.value=[]
  conflicts.value=[]
  diff.value=null
  try {
    const path='/api/v1/ops/extensions/policies/'+row.id
    const [versions,matches]=await Promise.all([ctx.api(path+'/history?limit=100'),ctx.api(path+'/conflicts')])
    if(request!==selection)return
    selected.value=versions.current
    history.value=versions.items
    conflicts.value=matches
  } catch(error) { if(request===selection) ElMessage.error(error.message) }
}
function compare(row) {
  const snapshot=version=>({name:version.name,enabled:version.enabled,deviceIds:parseObject(version.device_ids),...parseObject(version.config)})
  diff.value=configDiff(snapshot(row),snapshot(selected.value))
}
async function restore(row){if(!reason.value.trim())return ElMessage.warning('请填写恢复原因');try{await ctx.api('/api/v1/ops/extensions/policies/'+selected.value.id+'/restore',{method:'POST',body:JSON.stringify({revision:selected.value.revision,sourceRevision:row.revision,note:reason.value})});reason.value='';ElMessage.success('已创建恢复版本');await refresh()}catch(e){ElMessage.error(e.message)}}
onActivated(refresh)
</script>
<template><div class="smart-stack"><section class="fx-panel"><h3>策略冲突与版本恢复</h3><el-table v-loading="loading" :data="policies" @row-click="detail"><el-table-column prop="name" label="策略"/><el-table-column prop="feature" label="类型"/><el-table-column prop="revision" label="当前版本"/></el-table></section><section v-if="selected" class="fx-panel"><el-alert v-if="conflicts.length" title="存在目标设备策略冲突，请处理后再发布" type="warning"/><el-table v-if="conflicts.length" :data="conflicts"><el-table-column prop="name" label="冲突策略"/><el-table-column label="共同目标"><template #default="{row}">{{row.deviceIds.length}} 台</template></el-table-column></el-table><el-input v-model="reason" maxlength="200" placeholder="恢复原因" class="fx-input-inline"/><el-table :data="history"><el-table-column label="版本"><template #default="{row}">v{{row.revision}}</template></el-table-column><el-table-column prop="updated_by" label="修改人"/><el-table-column prop="note" label="说明"/><el-table-column label="操作"><template #default="{row}"><el-button link @click="compare(row)">与当前比较</el-button><el-button link :disabled="row.revision===selected.revision||!ctx.editable" @click="restore(row)">恢复为新版本</el-button></template></el-table-column></el-table><el-table v-if="diff" :data="diff" empty-text="配置相同"><el-table-column prop="key" label="字段"/><el-table-column label="历史值"><template #default="{row}">{{JSON.stringify(row.before)}}</template></el-table-column><el-table-column label="当前值"><template #default="{row}">{{JSON.stringify(row.after)}}</template></el-table-column></el-table></section></div></template>
