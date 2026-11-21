<script setup>
defineProps({ offset: Number, count: Number, loading: Boolean, limit: { type: Number, default: 20 } })
defineEmits(['change'])
</script>
<template>
  <div class="campus-pagination"><span>第 {{ offset / limit + 1 }} 页 · 本页 {{ count }} 条</span><div><el-button :disabled="loading || offset === 0" @click="$emit('change', offset - limit)">上一页</el-button><el-button :disabled="loading || count < limit" @click="$emit('change', offset + limit)">下一页</el-button></div></div>
</template>
