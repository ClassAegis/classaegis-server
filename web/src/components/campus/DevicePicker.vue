<script setup>
import { computed, onMounted, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { campusGet } from './useCampus.js'
import { supports } from '../../utils/campus.js'
const props = defineProps({ api: Function, demoMode: Boolean, modelValue: { type: Array, default: () => [] }, capability: String, max: { type: Number, default: 100 }, disabled: Boolean, hint: { type: String, default: '离线设备仍可选择；通知有效期内上线才会接收。' } })
const emit = defineEmits(['update:modelValue'])
const rows = ref([]), query = ref(''), offset = ref(0), loading = ref(false), error = ref('')
const ids = computed(() => new Set(props.modelValue.map(row => row.id)))
let generation = 0
async function load(reset = false) {
  if (reset) offset.value = 0
  const current = ++generation
  loading.value = true
  try {
    const result = await campusGet(props, `/devices?${new URLSearchParams({ offset: String(offset.value), limit: '20', q: query.value.trim() })}`)
    if (current === generation) { rows.value = result || []; error.value = '' }
  } catch (reason) { if (current === generation) error.value = reason.message }
  finally { if (current === generation) loading.value = false }
}
function toggle(row, checked) {
  if (props.disabled) return
  const others = props.modelValue.filter(item => item.id !== row.id)
  emit('update:modelValue', checked ? props.max === 1 ? [row] : [...others, row] : others)
}
onMounted(load)
</script>

<template>
  <div class="campus-device-picker">
    <div class="campus-picker-search"><el-input v-model="query" clearable placeholder="搜索设备名称或 SN" aria-label="搜索目标设备" :disabled="disabled" @keyup.enter="load(true)" @clear="load(true)"><template #prefix><el-icon><Search /></el-icon></template></el-input><el-button :loading="loading" :disabled="disabled" @click="load(true)">搜索</el-button></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-table v-loading="loading" :data="rows" max-height="240" size="small" empty-text="没有匹配的设备">
      <el-table-column width="44"><template #default="{ row }"><el-checkbox :model-value="ids.has(row.id)" :aria-label="`选择${row.name || row.sn}`" :disabled="disabled || !supports(row, capability) || (!ids.has(row.id) && max > 1 && modelValue.length >= max)" @change="value => toggle(row, value)" /></template></el-table-column>
      <el-table-column label="设备" min-width="170"><template #default="{ row }"><div class="campus-cell"><strong>{{ row.name || row.sn }}</strong><small>{{ row.sn }}</small></div></template></el-table-column>
      <el-table-column label="状态" width="88"><template #default="{ row }"><span class="campus-connection"><i :class="{ online: row.online }"></i>{{ row.online ? '在线' : '离线' }}</span></template></el-table-column>
      <el-table-column v-if="capability" label="支持情况" width="115"><template #default="{ row }"><span :class="!supports(row, capability) ? 'campus-warning' : 'campus-muted'">{{ supports(row, capability) ? '支持' : '未声明能力' }}</span></template></el-table-column>
    </el-table>
    <div class="campus-pagination"><span>已选 {{ modelValue.length }} / {{ max }} 台</span><div><el-button size="small" :disabled="loading || disabled || offset === 0" @click="offset -= 20; load()">上一页</el-button><span>{{ offset / 20 + 1 }}</span><el-button size="small" :disabled="loading || disabled || rows.length < 20" @click="offset += 20; load()">下一页</el-button></div></div>
    <div v-if="modelValue.length" class="campus-selected"><el-tag v-for="row in modelValue" :key="row.id" :closable="!disabled" @close="toggle(row, false)">{{ row.name || row.sn || row.id }}</el-tag><el-button v-if="!disabled" link @click="emit('update:modelValue', [])">清空</el-button></div>
    <p class="campus-hint">{{ hint }}{{ capability ? '未声明所需能力的设备不可选择。' : '' }}</p>
  </div>
</template>
