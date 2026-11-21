<script setup>
import { computed, inject } from 'vue'
const props=defineProps({modelValue:Array,disabled:Boolean})
const emit=defineEmits(['update:modelValue'])
const ctx=inject('smart-console')
const selected=computed({get:()=>props.modelValue||[],set:v=>emit('update:modelValue',v)})
</script>
<template><el-select v-model="selected" multiple filterable collapse-tags collapse-tags-tooltip :max-collapse-tags="2" placeholder="选择目标设备" aria-label="目标设备" :disabled="disabled"><el-option v-for="device in ctx.devices" :key="device.id" :label="`${device.name} · ${device.sn}`" :value="device.id"><span>{{ device.name }}</span><small class="smart-option-meta">{{ device.online ? '在线' : '离线' }}</small></el-option></el-select></template>
