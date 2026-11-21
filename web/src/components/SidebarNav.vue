<script setup>
import { computed, ref, watch } from 'vue'
import { ArrowRight, Monitor, Tickets, FolderOpened, Promotion, DataBoard, Lock, SetUp } from '@element-plus/icons-vue'
import { smartPages } from '../utils/smart-workspace.js'

const props = defineProps({ items: { type: Array, required: true }, activeView: { type: String, required: true }, cloudIsolated: { type: Number, default: 0 } })
const emit = defineEmits(['select'])
const definitions = [
  { id: 'patrol', label: '巡视与教学', icon: Monitor, items: ['patrol', 'cameras', 'teaching-control', 'teaching-media', 'lesson-patrol', 'mobile-patrol'] },
  { id: 'teaching', label: '教学与计划', icon: Tickets, items: ['teaching-plans', 'timetables', 'teaching-courses', 'teaching-access', 'patrol-settings'] },
  { id: 'devices', label: '设备运维', icon: FolderOpened, items: ['devices', 'assets', 'schedules', 'files', 'software', 'upgrades', 'energy', 'bells'] },
  { id: 'publishing', label: '信息发布', icon: Promotion, items: ['programs', 'display', 'broadcast', 'notifications'] },
  { id: 'analytics', label: '运行分析', icon: DataBoard, items: ['usage', 'health', 'reports', 'traffic', 'bandwidth'] },
  { id: 'policies', label: '终端策略', icon: Lock, items: ['apps-policy', 'web-policy', 'cleanup', 'restore', 'ai-risk'] },
  { id: 'system', label: '系统管理', icon: SetUp, items: ['storage', 'extensions', 'configurations', 'diagnostics', 'commands', 'groups', 'users', 'cloud', 'audit'] },
]
const overview = computed(() => props.items.find(item => item.id === 'overview'))
const groups = computed(() => definitions.map(group => ({
  ...group,
  items: [...group.items, ...smartPages.filter(page => page.group === group.label).map(page => page.id)]
    .map(id => props.items.find(item => item.id === id)).filter(Boolean),
})).filter(group => group.items.length))
const selectedItem = computed(() => props.activeView.startsWith('extension-') ? 'extensions' : props.activeView)
const selectedGroup = computed(() => groups.value.find(group => group.items.some(item => item.id === selectedItem.value))?.id || '')
const expanded = ref('')
watch(selectedGroup, id => { expanded.value = id }, { immediate: true })
function toggle(id) { expanded.value = expanded.value === id ? '' : id }
</script>

<template>
  <nav class="side-nav grouped-nav" aria-label="管理台导航">
    <button v-if="overview" type="button" class="nav-item nav-overview" :class="{ active: selectedItem === overview.id }" :aria-current="selectedItem === overview.id ? 'page' : undefined" @click="emit('select', overview.id)">
      <el-icon><component :is="overview.icon" /></el-icon><span>{{ overview.label }}</span>
    </button>
    <section v-for="group in groups" :key="group.id" class="nav-section">
      <button :id="`nav-heading-${group.id}`" type="button" class="nav-group-toggle" :class="{ 'has-active': selectedGroup === group.id, expanded: expanded === group.id }" :aria-expanded="expanded === group.id" :aria-controls="`nav-panel-${group.id}`" @click="toggle(group.id)">
        <el-icon><component :is="group.icon" /></el-icon><span>{{ group.label }}</span>
        <i v-if="selectedGroup === group.id && expanded !== group.id" class="nav-active-dot" aria-hidden="true" />
        <el-icon class="nav-group-chevron"><ArrowRight /></el-icon>
      </button>
      <div v-show="expanded === group.id" :id="`nav-panel-${group.id}`" class="nav-group-items" role="group" :aria-labelledby="`nav-heading-${group.id}`">
        <button v-for="item in group.items" :key="item.id" type="button" class="nav-item" :class="{ active: selectedItem === item.id }" :aria-current="selectedItem === item.id ? 'page' : undefined" @click="emit('select', item.id)">
          <span>{{ item.label }}</span><small v-if="item.id === 'cloud' && cloudIsolated">{{ cloudIsolated }}</small>
        </button>
      </div>
    </section>
  </nav>
</template>
