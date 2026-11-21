<script setup>
import { computed, inject, onMounted, ref } from 'vue'
const props = defineProps({ modelValue: { type: Array, default: () => [] }, capability: String, disabled: Boolean, allowedIds: Array })
const emit = defineEmits(['update:modelValue'])
const ctx = inject('feature-console'), rows = ref([]), query = ref(''), page = ref(1), busy = ref(false), error = ref('')
const selected = computed(() => new Set(props.modelValue))
const supported = row => (!props.capability || row.capabilities?.includes(props.capability)) && (!props.allowedIds || props.allowedIds.includes(row.id))
async function load(reset = false) { if (reset) page.value = 1; busy.value = true; try { rows.value = await ctx.devices(query.value.trim(), (page.value - 1) * 20); error.value = '' } catch(e) { error.value = e.message } finally { busy.value = false } }
function toggle(id, checked) { emit('update:modelValue', checked ? [...props.modelValue, id] : props.modelValue.filter(v => v !== id)) }
onMounted(load)
</script>
<template>
  <div class="fx-targets"><div class="fx-toolbar"><el-input v-model="query" clearable placeholder="搜索设备名称或 SN" aria-label="搜索目标设备" @keyup.enter="load(true)" @clear="load(true)"/><el-button :loading="busy" @click="load(true)">搜索</el-button><small>已选 {{ modelValue.length }} / 100</small></div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <el-table v-loading="busy" :data="rows" max-height="230" size="small" empty-text="没有匹配设备"><el-table-column width="42"><template #default="{row}"><el-checkbox :model-value="selected.has(row.id)" :aria-label="`选择${row.name || row.sn}`" :disabled="disabled || !supported(row) || (!selected.has(row.id) && modelValue.length >= 100)" @change="v=>toggle(row.id,v)"/></template></el-table-column><el-table-column label="设备" min-width="150"><template #default="{row}">{{ row.name }}<small class="fx-secondary">{{ row.sn }}</small></template></el-table-column><el-table-column label="状态" width="80"><template #default="{row}">{{ row.online ? '在线' : '离线' }}</template></el-table-column><el-table-column v-if="capability" label="所需能力" width="110"><template #default="{row}"><el-tag size="small" :type="supported(row) ? 'success':'info'">{{ supported(row) ? '已声明':'未接入' }}</el-tag></template></el-table-column></el-table>
    <div class="fx-toolbar fx-target-footer"><el-button link :disabled="disabled || !modelValue.length" @click="emit('update:modelValue',[])">清空选择</el-button><span class="fx-spacer"/><el-button size="small" :disabled="page===1 || busy" @click="page--;load()">上一页</el-button><span>{{ page }}</span><el-button size="small" :disabled="rows.length<20 || busy" @click="page++;load()">下一页</el-button></div>
    <p v-if="capability" class="fx-muted">仅可选择声明支持此操作的设备。离线设备在任务有效期内上线后可接收。</p>
  </div>
</template>
