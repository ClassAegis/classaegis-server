<script setup>
import { computed, inject, ref } from 'vue'
import FeatureTargets from './FeatureTargets.vue'
import FeatureAssetPicker from './FeatureAssetPicker.vue'
import { featureNames, featureFields, featureDefaults, categoryNames, levelNames, policyPayload, copyFeature } from '../../utils/feature-extensions.js'
const props = defineProps({ policy: Object, feature: { type: String, default: 'desktop' } })
const emit = defineEmits(['saved', 'cancel'])
const ctx = inject('feature-console'), form = ref(props.policy ? copyFeature(props.policy) : { name: '', feature: props.feature, enabled: false, deviceIds: [], config: featureDefaults(props.feature) }), error = ref('')
const fields = computed(() => featureFields[form.value.feature])
const lines = ref({})
function resetLines() { lines.value = Object.fromEntries(fields.value.filter(f=>f[2]==='lines').map(f=>[f[0],form.value.config[f[0]].join('\n')])) }
resetLines()
function switchFeature(feature) { form.value.config = featureDefaults(feature); resetLines() }
async function save() {
  error.value = ''
  for (const [key,value] of Object.entries(lines.value)) form.value.config[key] = value.split(/\r?\n/).map(s=>s.trim()).filter(Boolean)
  try { const body = policyPayload(form.value); const result = await ctx.mutate(() => ctx.request(`/policies${form.value.id ? `/${form.value.id}` : ''}`, form.value.id ? 'PUT' : 'POST', body), '策略已保存，终端生效需另行下发'); if (result) emit('saved', result) }
  catch(e) { error.value = e.message }
}
</script>
<template>
  <el-form label-position="top" class="fx-policy-form" @submit.prevent="save">
    <el-alert v-if="error" :title="error" type="error" :closable="false"/>
    <div class="fx-form-grid"><el-form-item label="策略名称" required><el-input v-model="form.name" maxlength="100"/></el-form-item><el-form-item label="策略类型"><el-select v-model="form.feature" :disabled="Boolean(form.id)" @change="switchFeature"><el-option v-for="(name,key) in featureNames" :key="key" :value="key" :label="name"/></el-select></el-form-item></div>
    <el-form-item label="启用策略"><el-switch v-model="form.enabled"/><span class="fx-inline-note">保存后手动下发；关闭后也需下发停用版本。</span></el-form-item>
    <div class="fx-form-grid"><el-form-item v-for="field in fields" :key="field[0]" :label="field[1]" :class="{'fx-full':['lines','asset'].includes(field[2])}">
      <el-switch v-if="field[2]==='switch'" v-model="form.config[field[0]]"/>
      <el-input-number v-else-if="field[2]==='number'" v-model="form.config[field[0]]" :min="field[3]" :max="field[4]" :precision="0"/>
      <el-time-picker v-else-if="field[2]==='time'" v-model="form.config[field[0]]" format="HH:mm" value-format="HH:mm" :clearable="false"/>
      <el-date-picker v-else-if="field[2]==='date'" :model-value="form.config[field[0]] || null" type="datetime" value-format="x" placeholder="选择结束时间" @update:model-value="v=>form.config[field[0]]=v ? Number(v):0"/>
      <el-input v-else-if="field[2]==='lines'" v-model="lines[field[0]]" type="textarea" :rows="3" maxlength="12000"/>
      <el-select v-else-if="field[2]==='protocol'" v-model="form.config[field[0]]"><el-option v-for="s in ['TCP','UDP','TLS','RTSP']" :key="s" :value="s" :label="s"/></el-select>
      <FeatureAssetPicker v-else-if="field[0]==='lockWallpaperId'" v-model="form.config.lockWallpaperId" kind="LOCK_WALLPAPER"/>
      <el-input v-else v-model="form.config[field[0]]" :maxlength="field[3] || 128"/>
    </el-form-item></div>
    <template v-if="form.feature==='risk'"><el-form-item label="识别分类"><el-checkbox-group v-model="form.config.categories"><el-checkbox v-for="(label,key) in categoryNames" :key="key" :value="key">{{ label }}</el-checkbox></el-checkbox-group></el-form-item><div class="fx-risk-level" v-for="(name,level) in levelNames" :key="level"><strong>{{ name }}</strong><el-form-item label="接收人"><el-select v-model="form.config.recipients[level]" multiple filterable placeholder="选择接收通知的校内账号"><el-option v-for="u in ctx.recipients.value" :key="u.id" :value="u.id" :label="u.displayName || u.username"/></el-select></el-form-item><el-form-item label="终端响应"><el-checkbox-group v-model="form.config.responses[level]"><el-checkbox value="NOTIFY">文字提醒</el-checkbox><el-checkbox value="TTS">语音提醒</el-checkbox><el-checkbox value="LOCK">锁屏</el-checkbox></el-checkbox-group></el-form-item></div><p class="fx-muted">分级响应由具备对应能力的客户端执行；服务端接收风险摘要后生成校内定向通知。</p></template>
    <el-form-item v-if="form.feature==='popup'" label="截图过滤模板"><FeatureAssetPicker v-model="form.config.screenshotTemplateIds" kind="WINDOW_TEMPLATE" multiple/></el-form-item>
    <p v-if="form.feature==='usb'" class="fx-muted">仅针对配置型号且支持传感检测的一体机，普通 PC 不自动适用。</p>
    <el-form-item label="目标设备" required><FeatureTargets v-model="form.deviceIds" :disabled="form.queuedRevision>0"/></el-form-item><p v-if="form.queuedRevision>0" class="fx-muted">此策略已下发，目标范围已固定。更换设备请先停用并下发，再创建新策略。</p>
    <div class="fx-dialog-actions"><el-button @click="emit('cancel')">取消</el-button><el-button type="primary" native-type="submit" :loading="ctx.busy.value" :disabled="!ctx.canWrite">保存策略</el-button></div>
  </el-form>
</template>
