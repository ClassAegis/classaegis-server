<script setup>
import { inject, ref } from 'vue'
import { useCampusLoader } from '../campus/useCampus.js'
import { formatTimestamp } from '../../utils/datetime.js'
import { actionNames, statusNames } from '../../utils/feature-extensions.js'
const ctx=inject('feature-console'), rows=ref([]), total=ref(0), page=ref(1)
const {loading,error,refresh}=useCampusLoader(async()=>{const result=await ctx.request(`/jobs?offset=${(page.value-1)*20}&limit=20`);rows.value=result.items;total.value=result.total})
</script>
<template><section class="fx-panel"><div class="fx-section-title"><div><h3>执行记录</h3><p>创建任务表示已入队，执行结果以设备回执为准。</p></div><el-button :loading="loading" @click="refresh">刷新</el-button></div><el-alert v-if="error" :title="error" type="error" :closable="false"/><el-table :data="rows" empty-text="尚未创建扩展操作任务"><el-table-column label="操作" min-width="150"><template #default="{row}">{{actionNames[row.action] || row.action}}</template></el-table-column><el-table-column label="设备" min-width="140"><template #default="{row}">{{row.name}}<small class="fx-secondary">{{row.sn}}</small></template></el-table-column><el-table-column label="状态" min-width="140"><template #default="{row}"><el-tag :type="row.status==='SUCCESS' ? 'success':row.status==='FAILED' ? 'danger':'info'">{{statusNames[row.status] || row.status}}</el-tag></template></el-table-column><el-table-column label="创建时间" min-width="170"><template #default="{row}">{{formatTimestamp(row.createdAt)}}</template></el-table-column><el-table-column label="失败原因" min-width="150"><template #default="{row}">{{row.error?.code || '—'}}</template></el-table-column></el-table><el-pagination v-model:current-page="page" :page-size="20" :total="total" layout="total, prev, pager, next" @current-change="refresh"/></section></template>
