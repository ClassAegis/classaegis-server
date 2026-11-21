<script setup>
import { Connection, Cpu, Promotion, Setting } from '@element-plus/icons-vue'
defineProps({ demoMode: Boolean, demoSites: Array, blockedDemoSites: Array })
const emit = defineEmits(['settings', 'toggle-site'])
</script>

<template>
<section class="insight-panel website-panel">
            <div class="insight-heading"><div><h2>访问网站 Top10</h2><p>按浏览量汇总的常见访问入口</p></div><button class="icon-action" title="网址分类设置" aria-label="网址分类设置" @click="emit('settings')"><Setting /></button></div>
            <div v-if="demoMode" class="website-table-wrap"><table class="website-table"><thead><tr><th>分类</th><th>入口页面</th><th>浏览量 (PV)</th><th>占比</th><th>环比</th><th>访问设备数</th><th>操作</th></tr></thead><tbody><tr v-for="site in demoSites" :key="site.name"><td><span class="site-category">{{ site.category }}</span></td><td><strong>{{ site.name }}</strong><small>{{ site.url }}</small></td><td class="numeric-cell">{{ site.views }}</td><td class="numeric-cell">{{ site.share }}</td><td class="numeric-cell" :class="site.change.startsWith('+') ? 'change-up' : 'change-down'">{{ site.change }} {{ site.change.startsWith('+') ? '↑' : '↓' }}</td><td class="numeric-cell">{{ site.devices }}</td><td><button class="site-block-action" :class="{ blocked: blockedDemoSites.includes(site.name) }" :aria-label="`${blockedDemoSites.includes(site.name) ? '解除禁访' : '禁访'} ${site.name}（演示）`" :disabled="!demoMode" @click="emit('toggle-site', site.name)">{{ blockedDemoSites.includes(site.name) ? '解除禁访' : '禁访' }}</button></td></tr></tbody></table></div>
            <div v-else class="analytics-empty"><Connection /><strong>网站访问分析尚未接入</strong><span>目前没有采集访问网址和浏览量数据。</span></div>
            <div v-if="demoMode" class="insight-recommendation"><span class="recommendation-mark"><Cpu /></span><p>游戏类网址访问量较高，建议核对教学时段策略并评估是否需要限制访问。</p><button @click="emit('settings')">设置 <el-icon><Promotion /></el-icon></button></div>
          </section>
</template>
