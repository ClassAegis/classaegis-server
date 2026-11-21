<script setup>
defineProps({ record:Object })
</script>
<template><template v-if="record"><div class="information-detail-intro"><strong>{{ record.name }}</strong><span>{{ new Date(record.at || record.startedAt).toLocaleString('zh-CN') }} · 前端模拟</span><small>按当前在线状态手动模拟；未实际等待计划时段、播放节目或改变终端策略。</small></div><el-table :data="record.targets" size="small"><el-table-column prop="name" label="接收设备" min-width="160"/><el-table-column label="模拟结果" min-width="150"><template #default="{row}"><el-tag size="small" effect="plain" :type="row.state.includes('跳过') || row.state.includes('不支持') ? 'warning':'info'">{{ row.state }}</el-tag></template></el-table-column></el-table></template></template>
