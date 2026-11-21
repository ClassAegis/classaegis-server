<script setup>
import { computed, inject, reactive, ref } from 'vue'
import { Upload } from '@element-plus/icons-vue'
import { clone, requireValue, timeMinutes } from '../../utils/smart-workspace.js'
import { bytesLabel } from '../operations/useOperations.js'

const ctx = inject('smart-console')
const state = ctx.state
const settings = reactive(clone(state.cacheSettings))
const input = ref(null)
const busy = ref(false)
const total = computed(() => state.cache.reduce((sum, row) => sum + row.size, 0))
function save() {
  ctx.act(() => {
    requireValue(Number.isInteger(settings.quotaMB) && settings.quotaMB >= 16 && settings.quotaMB <= 65536 && settings.quotaMB * 1048576 >= total.value, '配额必须覆盖已有缓存，范围 16—65536 MiB')
    requireValue(Number.isFinite(settings.maxMbps) && settings.maxMbps >= 1 && settings.maxMbps <= 10000 && Number.isInteger(settings.concurrency) && settings.concurrency >= 1 && settings.concurrency <= 32, '请检查带宽上限及并发数')
    requireValue(Number.isFinite(timeMinutes(settings.start)) && Number.isFinite(timeMinutes(settings.end)) && settings.start !== settings.end, '下载时段无效')
    Object.assign(state.cacheSettings, clone(settings))
  })
}
async function inspect(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !ctx.editable || busy.value) return
  if (!file.size || file.size > 32 * 1048576) {
    ctx.act(() => { throw new Error('请选择不超过 32 MiB 的非空样本') })
    return
  }
  busy.value = true
  try {
    const digest = await crypto.subtle.digest('SHA-256', await file.arrayBuffer())
    const hash = Array.from(new Uint8Array(digest), n => n.toString(16).padStart(2, '0')).join('')
    ctx.act(() => {
      const existing = state.cache.find(row => row.hash === hash)
      if (existing) {
        if (!existing.names.includes(file.name)) existing.names.push(file.name)
        existing.hits++
        return
      }
      requireValue(total.value + file.size <= state.cacheSettings.quotaMB * 1048576, '样本超过缓存配额')
      state.cache.push({ hash, size: file.size, names: [file.name], hits: 0 })
    }, '已登记样本摘要')
  } catch {
    ctx.act(() => { throw new Error('无法计算文件摘要，请检查文件和浏览器安全上下文') })
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="smart-stack">
    <section class="fx-panel">
      <div class="fx-section-title"><div><h3>传输设置</h3><p>校园时区 Asia/Shanghai，下载窗口支持跨午夜。</p></div></div>
      <el-form label-position="top" :disabled="!ctx.editable" @submit.prevent>
        <div class="fx-form-grid">
          <el-form-item label="缓存配额（MiB）"><el-input-number v-model="settings.quotaMB" :min="16" :max="65536"/></el-form-item>
          <el-form-item label="总带宽上限（Mbps）"><el-input-number v-model="settings.maxMbps" :min="1" :max="10000"/></el-form-item>
          <el-form-item label="并发下载数"><el-input-number v-model="settings.concurrency" :min="1" :max="32"/></el-form-item>
          <el-form-item label="断点续传"><el-switch v-model="settings.resume"/></el-form-item>
          <el-form-item label="下载开始"><el-time-select v-model="settings.start" start="00:00" end="23:30" step="00:30"/></el-form-item>
          <el-form-item label="下载结束"><el-time-select v-model="settings.end" start="00:00" end="23:30" step="00:30"/></el-form-item>
        </div>
        <el-button type="primary" @click="save">保存演示设置</el-button>
      </el-form>
    </section>
    <section class="fx-panel">
      <div class="fx-section-title">
        <div><h3>内容去重预览</h3><p>{{ state.cache.length }} 份不同内容 · {{ bytesLabel(total) }} · 文件仅在本机计算摘要</p></div>
        <el-button :icon="Upload" :loading="busy" :disabled="!ctx.editable" @click="input.click()">选择样本文件</el-button>
        <input ref="input" type="file" hidden @change="inspect"/>
      </div>
      <el-table :data="state.cache" empty-text="暂无样本文件">
        <el-table-column label="文件名称" min-width="180"><template #default="{row}">{{ row.names.join('、') }}</template></el-table-column>
        <el-table-column label="SHA-256" prop="hash" min-width="210" show-overflow-tooltip/>
        <el-table-column label="大小" width="110"><template #default="{row}">{{ bytesLabel(row.size) }}</template></el-table-column>
        <el-table-column label="重复次数" prop="hits" width="100"/>
        <el-table-column label="操作" width="95"><template #default="{row}"><el-button link :disabled="!ctx.editable" @click="ctx.act(() => state.cache.splice(state.cache.indexOf(row), 1))">移除样本</el-button></template></el-table-column>
      </el-table>
    </section>
  </div>
</template>
