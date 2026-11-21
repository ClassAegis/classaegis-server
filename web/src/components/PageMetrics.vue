<script setup>
defineProps({ items: { type: Array, required: true }, label: { type: String, default: '页面摘要' } })
</script>

<template>
  <section class="page-metrics" :aria-label="label">
    <article v-for="item in items" :key="item.label" class="page-metric" :class="`metric-${item.tone || 'blue'}`">
      <div class="page-metric-top"><span>{{ item.label }}</span><el-icon class="page-metric-icon" aria-hidden="true"><component :is="item.icon" /></el-icon></div>
      <div class="page-metric-value"><strong>{{ item.value ?? '—' }}</strong><small>{{ item.unit }}</small></div>
      <p>{{ item.note }}</p>
    </article>
  </section>
</template>
