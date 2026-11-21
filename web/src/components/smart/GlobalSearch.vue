<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Search, Star, StarFilled, ArrowRight } from '@element-plus/icons-vue'
import { searchEntries } from '../../utils/smart-workspace.js'

const props = defineProps({ items: Array, activeView: String, findRecords: Function })
const emit = defineEmits(['select'])
const open = ref(false), query = ref(''), category = ref(''), records = ref([])
const recent = ref([]), favorites = ref([])
const loading = ref(false), incomplete = ref(false)
const input = ref(null)
const common = ['devices', 'work-orders', 'school-calendar', 'commands']
const routes = computed(() => props.items.map(item => ({
  id: item.id, view: item.id, title: item.label, category: '页面',
  description: item.description, keywords: item.keywords,
})))
const allowed = computed(() => new Set(routes.value.map(item => item.id)))
const sections = computed(() => {
  if (query.value.trim()) {
    const found = searchEntries([...routes.value, ...records.value], query.value)
    return [{ title: '搜索结果', rows: found.filter(row => !category.value || row.category === category.value) }]
  }
  const byIds = ids => ids.map(id => routes.value.find(item => item.id === id)).filter(Boolean)
  return [
    { title: '收藏', rows: byIds(favorites.value) },
    { title: '最近访问', rows: byIds(recent.value) },
    { title: '常用入口', rows: byIds(common) },
  ].filter(section => section.rows.length)
})
watch(() => props.activeView, id => {
  if (allowed.value.has(id)) recent.value = [id, ...recent.value.filter(value => value !== id)].slice(0, 6)
}, { immediate: true })
watch([query, open], ([value, visible], _, cleanup) => {
  records.value = []
  loading.value = false
  incomplete.value = false
  category.value = ''
  if (!visible || !value.trim()) return
  const request = new AbortController()
  loading.value = true
  const timer = setTimeout(async () => {
    try {
      const response = await props.findRecords(value.trim(), request.signal)
      if (!request.signal.aborted) {
        records.value = response.rows.filter(row => allowed.value.has(row.view))
        incomplete.value = response.incomplete
      }
    } catch {
      if (!request.signal.aborted) incomplete.value = true
    } finally {
      if (!request.signal.aborted) loading.value = false
    }
  }, 240)
  cleanup(() => { clearTimeout(timer); request.abort() })
})
function toggleFavorite(id) {
  favorites.value = favorites.value.includes(id) ? favorites.value.filter(value => value !== id) : [...favorites.value, id]
}
function select(row) {
  if (!row || !allowed.value.has(row.view)) return
  open.value = false
  emit('select', row)
}
function shortcut(event) {
  if ((event.ctrlKey || event.metaKey) && !event.altKey && !event.isComposing && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    open.value = !open.value
  }
}
onMounted(() => window.addEventListener('keydown', shortcut))
onBeforeUnmount(() => window.removeEventListener('keydown', shortcut))
</script>

<template>
  <button type="button" class="smart-search-trigger" aria-label="全局搜索" aria-keyshortcuts="Control+K Meta+K" @click="open=true">
    <el-icon><Search/></el-icon><span>全局搜索</span>
  </button>
  <el-dialog v-model="open" title="全局搜索" width="640px" class="fx-dialog smart-search-dialog" @opened="input?.focus()" @closed="query=''">
    <el-input ref="input" v-model="query" :prefix-icon="Search" maxlength="100" clearable placeholder="搜索设备、教室、教师、任务或页面" aria-label="搜索内容" @keyup.enter="select(sections[0]?.rows[0])"/>
    <div v-if="query.trim()" class="smart-search-filters">
      <el-radio-group v-model="category" size="small"><el-radio-button v-for="item in ['', '页面', '设备', '教室', '教师', '任务', '工单']" :key="item" :value="item">{{ item || '全部' }}</el-radio-button></el-radio-group>
    </div>
    <div class="smart-search-results">
      <div v-for="section in sections" :key="section.title" class="smart-search-section">
        <h3>{{ section.title }}</h3>
        <div v-for="row in section.rows" :key="row.id" class="smart-search-row">
          <button type="button" class="smart-search-result" @click="select(row)"><span><strong>{{ row.title }}</strong><small v-if="row.description">{{ row.description }}</small></span><small class="smart-search-type">{{ row.category }}</small><el-icon><ArrowRight/></el-icon></button>
          <button v-if="row.category==='页面'" type="button" class="smart-search-star" :aria-label="favorites.includes(row.id) ? '取消收藏 '+row.title : '收藏 '+row.title" :aria-pressed="favorites.includes(row.id)" @click="toggleFavorite(row.id)"><el-icon><StarFilled v-if="favorites.includes(row.id)"/><Star v-else/></el-icon></button>
        </div>
      </div>
      <p v-if="loading" class="fx-muted" role="status">正在查询业务记录…</p>
      <p v-else-if="query.trim() && !sections[0]?.rows.length" class="fx-muted" role="status">没有找到匹配项</p>
      <p v-if="incomplete" class="fx-muted" role="status">部分业务记录暂时无法查询</p>
    </div>
  </el-dialog>
</template>
