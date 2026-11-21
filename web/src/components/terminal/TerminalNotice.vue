<script setup>
defineProps({ demoMode:Boolean })
</script>
<template><div class="information-notice"><span class="patrol-demo-dot"/><span v-if="demoMode">交互演示 · 设置与操作记录仅保留在当前会话，刷新即重置。平台与设备能力为样例，不执行真实终端操作。</span><span v-else>页面预览 · 终端策略接口尚待接入，当前不可保存或下发设置。</span></div></template>
