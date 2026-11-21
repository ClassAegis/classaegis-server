<script setup>
import { computed, ref } from 'vue'
const props=defineProps({ modelValue:{ type:Array,default:()=>[] }, rooms:Array, disabled:Boolean })
const emit=defineEmits(['update:modelValue'])
const query=ref(''), group=ref('')
const groups=computed(()=>[...new Set(props.rooms.map(r=>r.groupId).filter(Boolean))])
const filtered=computed(()=>props.rooms.filter(r=>(!group.value || r.groupId===group.value) && `${r.name} ${r.sn}`.toLowerCase().includes(query.value.trim().toLowerCase())))
function visibleSelect(select) {
  if(props.disabled) return
  const ids=new Set(props.modelValue)
  for(const room of filtered.value) { if(select && ids.size<100) ids.add(room.id); else if(!select) ids.delete(room.id) }
  emit('update:modelValue',[...ids])
}
</script>
<template><section class="information-targets"><div class="information-target-tools"><el-input v-model="query" placeholder="搜索教室 / SN" clearable aria-label="搜索接收设备"/><el-select v-model="group" placeholder="全部分组" clearable aria-label="接收设备分组"><el-option v-for="g in groups" :key="g" :value="g" :label="g==='building-1'?'一号教学楼':g==='building-2'?'二号教学楼':g"/></el-select></div><div class="information-target-actions"><span>已选 {{ modelValue.length }} / {{ rooms.length }} 台</span><div><el-button link :disabled="disabled" @click="visibleSelect(true)">选中筛选结果</el-button><el-button link :disabled="disabled" @click="visibleSelect(false)">清除筛选结果</el-button></div></div><el-checkbox-group :model-value="modelValue" :disabled="disabled" @update:model-value="emit('update:modelValue',$event)"><el-checkbox v-for="room in filtered" :key="room.id" :value="room.id"><span>{{ room.name || room.sn }}</span><small v-if="room.platform">{{ room.platform === 'linux' ? 'Linux' : room.platform === 'windows' ? 'Windows' : room.platform }}</small><small :class="{ offline:!room.online }">{{ room.online?'在线':'离线' }}</small></el-checkbox></el-checkbox-group><p v-if="!filtered.length" class="information-muted">没有匹配设备</p></section></template>
