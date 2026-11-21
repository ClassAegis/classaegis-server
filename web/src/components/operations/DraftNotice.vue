<script setup>
defineProps({ demoMode: Boolean })
</script>
<template>
  <el-alert :title="demoMode ? '交互演示 · 设置仅保留在本次会话，刷新后重置；模拟进度与结果不会下发到设备。' : '设置草稿 · 当前仅保存在浏览器内存，刷新或退出后重置；上传、下发与客户端执行尚未接入。'" type="info" :closable="false" />
</template>
