<script setup>
defineProps({ demoMode:Boolean })
</script>
<template><div class="information-notice"><span class="patrol-demo-dot"/><span>{{ demoMode ? '交互演示 · 数据为样例，操作仅保留在本次会话；刷新后重置，未下发设备或启动后台任务。' : '页面预览 · 此模块尚未接入服务端，登录环境中不生成演示业务记录。' }}</span></div></template>
