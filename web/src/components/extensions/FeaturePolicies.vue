<script setup>
import { inject, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import { Monitor, Lock, Filter, Box, Warning, View, Connection, DataLine, Plus, Refresh, Setting } from '@element-plus/icons-vue'
import { useCampusLoader } from '../campus/useCampus.js'
import { featureNames } from '../../utils/feature-extensions.js'
import { formatTimestamp } from '../../utils/datetime.js'
import FeaturePolicyEditor from './FeaturePolicyEditor.vue'
import FeatureJobs from './FeatureJobs.vue'

const ctx = inject('feature-console')
const rows = ref([]), total = ref(0), page = ref(1), feature = ref(''), dialog = ref(false), editing = ref(null)
const categories = [
  { key: 'desktop', icon: Monitor, note: '桌面助手 · 下课锁屏' },
  { key: 'exit', icon: Lock, note: '身份验证 · 临时退出' },
  { key: 'popup', icon: Filter, note: '窗口规则 · 教学白名单' },
  { key: 'software', icon: Box, note: '自动更新 · 维护时段' },
  { key: 'risk', icon: Warning, note: '分级提醒 · 定向通知' },
  { key: 'eyecare', icon: View, note: '使用间隔 · 休息时长' },
  { key: 'usb', icon: Connection, note: '拔出提醒 · 适用型号' },
  { key: 'network', icon: DataLine, note: '接入目标 · 带宽上限' },
]
const { loading, error, refresh } = useCampusLoader(async () => {
  // 分类可连续切换；当前请求结束后补读最新选择，避免把旧分类结果显示到新选项下。
  while (true) {
    const selectedFeature = feature.value, selectedPage = page.value
    try {
      const result = await ctx.request(`/policies?feature=${selectedFeature}&offset=${(selectedPage - 1) * 20}&limit=20`)
      if (selectedFeature !== feature.value || selectedPage !== page.value) continue
      rows.value = result.items; total.value = result.total
      return
    } catch (reason) {
      if (selectedFeature !== feature.value || selectedPage !== page.value) continue
      throw reason
    }
  }
})
function selectFeature(value) { feature.value = value; page.value = 1; refresh() }
function edit(row = null) { editing.value = row; dialog.value = true }
async function apply(row) {
  try {
    await ElMessageBox.confirm(`向 ${row.deviceIds.length} 台设备下发“${row.name}”的第 ${row.revision} 版${row.enabled ? '' : '停用'}设置？`, '确认下发', { confirmButtonText: '下发', cancelButtonText: '取消' })
    await ctx.mutate(() => ctx.identified(`/policies/${row.id}/apply`, { revision: row.revision }), '已创建签名指令，请查看执行记录')
    await refresh()
  } catch { /* 取消 */ }
}
</script>

<template>
  <div class="fx-stack">
    <section aria-label="策略类型筛选">
      <div class="policy-categories-heading"><div><h2>策略分类</h2><p>选择类型，查看对应设置。</p></div><button class="policy-reset" :aria-pressed="!feature" @click="selectFeature('')">全部策略</button></div>
      <div class="policy-categories"><button v-for="item in categories" :key="item.key" class="policy-category" :aria-pressed="feature === item.key" @click="selectFeature(feature === item.key ? '' : item.key)"><el-icon aria-hidden="true"><component :is="item.icon" /></el-icon><span><strong>{{ featureNames[item.key] }}</strong><small>{{ item.note }}</small></span></button></div>
    </section>
    <section class="fx-panel policy-list">
      <div class="fx-section-title"><div><h3>终端扩展策略</h3><p>先保存设置，再选择下发；只有设备回执才能确认执行结果。</p></div><el-button type="primary" :icon="Plus" :disabled="!ctx.canWrite" @click="edit()">新建策略</el-button></div>
      <div class="fx-toolbar"><span class="policy-filter-summary" role="status">{{ feature ? featureNames[feature] : '全部类型' }} <span aria-hidden="true">·</span> {{ loading ? '正在加载…' : `共 ${total} 条策略` }}</span><span class="fx-spacer" /><el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button></div>
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <el-table v-loading="loading" :data="rows">
        <template #empty><div class="policy-empty"><el-icon aria-hidden="true"><Setting /></el-icon><strong>{{ error ? '策略暂时无法加载' : feature ? `暂无${featureNames[feature]}策略` : '还没有终端策略' }}</strong><p>{{ error ? '请刷新后重试。' : '配置规则与目标设备，保存后可手动下发。' }}</p><el-button v-if="!error" :icon="Plus" :disabled="!ctx.canWrite" @click="edit()">创建{{ feature ? '此类' : '第一条' }}策略</el-button></div></template>
        <el-table-column label="策略名称" min-width="170"><template #default="{ row }"><strong>{{ row.name }}</strong><small class="fx-secondary">{{ featureNames[row.feature] }}</small></template></el-table-column>
        <el-table-column label="目标" width="90"><template #default="{ row }">{{ row.deviceIds.length }} 台</template></el-table-column>
        <el-table-column label="版本与下发" min-width="160"><template #default="{ row }">第 {{ row.revision }} 版<small class="fx-secondary">{{ row.queuedRevision === row.revision ? '当前版本已创建指令' : '有待下发设置' }}</small></template></el-table-column>
        <el-table-column label="启用" width="85"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template></el-table-column>
        <el-table-column label="更新时间" min-width="170"><template #default="{ row }">{{ formatTimestamp(row.updatedAt) }}</template></el-table-column>
        <el-table-column label="操作" width="150" fixed="right"><template #default="{ row }"><el-button link type="primary" :disabled="!ctx.canWrite" @click="edit(row)">编辑</el-button><el-button link type="primary" :disabled="!ctx.canWrite || ctx.busy.value || row.feature === 'network'" @click="apply(row)">下发</el-button></template></el-table-column>
      </el-table>
      <el-pagination v-model:current-page="page" :page-size="20" :total="total" layout="total, prev, pager, next" @current-change="refresh" />
    </section>
    <FeatureJobs :key="ctx.revision.value" />
    <el-dialog v-model="dialog" :title="editing ? '编辑策略' : '新建策略'" width="720px" class="fx-dialog" destroy-on-close><FeaturePolicyEditor :policy="editing" :feature="feature || 'desktop'" @cancel="dialog = false" @saved="dialog = false; refresh()" /></el-dialog>
  </div>
</template>
