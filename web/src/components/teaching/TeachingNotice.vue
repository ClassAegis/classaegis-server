<script setup>
defineProps({ demoMode: Boolean, text: { type: String, default: '设置与记录在本次演示会话内跨页保留，刷新或退出登录后重置。' } })
</script>
<template><div class="teaching-notice"><span class="patrol-demo-dot" /><span>{{ demoMode ? `交互演示 · ${text}` : '此功能的服务端尚未接入，当前仅提供页面预览。' }}</span></div></template>
