<script setup>
import { computed, inject, onActivated, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Calendar, Sunny, Tickets } from '@element-plus/icons-vue'
import PageMetrics from '../PageMetrics.vue'
import { clone, uid, dayString, validateCalendar, calendarDay } from '../../utils/smart-workspace.js'
import { normalize } from '../../utils/campus.js'
const ctx=inject('smart-console'),state=ctx.state,open=ref(false),form=reactive({}),weekStart=ref(dayString()),query=ref('')
const names={HOLIDAY:'放假休息',MAKEUP:'调休补课',EXAM:'考试安排',CUSTOM:'临时作息'}
const rows=computed(()=>state.calendar.filter(r=>`${r.name} ${r.date}`.includes(query.value)).toSorted((a,b)=>a.date.localeCompare(b.date)))
const preview=computed(()=>{if(!weekStart.value)return [];return Array.from({length:7},(_,i)=>{const d=new Date(`${weekStart.value}T00:00:00Z`);d.setUTCDate(d.getUTCDate()+i);return calendarDay(state.calendar,d.toISOString().slice(0,10))})})
function edit(row,date){Object.assign(form,row?clone(row):{id:'',name:'',date:date||dayString(),type:'HOLIDAY',sourceDay:1,start:'08:00',end:'17:00',note:''});open.value=true}
const busy = ref(false)
const error = ref('')
const endpoint = '/api/v1/ops/calendar'
function fromServer(value) {
  const row = normalize(value)
  return { ...row, sourceDay: row.sourceDay ?? 1, start: row.startTime ?? '08:00', end: row.endTime ?? '17:00' }
}
async function refresh() {
  if (ctx.demoMode || busy.value) return
  busy.value = true
  try { state.calendar = (await ctx.api(endpoint)).map(fromServer); error.value = '' }
  catch (reason) { error.value = reason.message }
  finally { busy.value = false }
}
onActivated(refresh)

async function change(action, message) {
  if (!ctx.editable || busy.value) return
  if (ctx.demoMode) return ctx.act(action)
  busy.value = true
  try { await action(); error.value = ''; ElMessage.success(message) }
  catch (reason) { error.value = reason.message; ElMessage.error(reason.message) }
  finally { busy.value = false }
}
function save() {
  return change(async () => {
    const row = validateCalendar(form, state.calendar)
    const saved = ctx.demoMode ? { ...row, id: row.id || uid() } : fromServer(await ctx.api(row.id ? endpoint + '/' + row.id : endpoint, {
      method: row.id ? 'PUT' : 'POST',
      body: JSON.stringify(row),
    }))
    const index = state.calendar.findIndex(item => item.id === saved.id)
    if (index < 0) state.calendar.push(saved)
    else state.calendar.splice(index, 1, saved)
    open.value = false
  }, '安排已保存')
}
function remove(row) {
  return change(async () => {
    if (!ctx.demoMode) await ctx.api(endpoint + '/' + row.id + '?' + new URLSearchParams({ revision: row.revision }), { method: 'DELETE' })
    state.calendar = state.calendar.filter(item => item.id !== row.id)
  }, '安排已删除')
}
</script>
<template><div class="smart-stack" v-loading="busy"><el-alert v-if="error" type="error" :title="error" :closable="false"><el-button link @click="refresh">重新加载</el-button></el-alert><PageMetrics label="校历摘要" :items="[{label:'特别安排',value:state.calendar.length,unit:'项',note:'同一天仅保留一份安排',icon:Calendar},{label:'休息日安排',value:state.calendar.filter(r=>r.type==='HOLIDAY').length,unit:'项',note:'自动化和自检预览会跳过',icon:Sunny,tone:'green'},{label:'补课与临时作息',value:state.calendar.filter(r=>r.type!=='HOLIDAY').length,unit:'项',note:'放假及调休影响点播查课',icon:Tickets,tone:'violet'}]"/>
<section class="fx-panel"><div class="fx-section-title"><div><h3>七日安排预览</h3><p>点击日期添加安排；正常教学默认周一至周五。</p></div><el-date-picker v-model="weekStart" value-format="YYYY-MM-DD" :clearable="false" aria-label="七日预览起始日期"/></div><div class="smart-week"><button v-for="d in preview" :key="d.date" class="smart-day" :class="{rest:!d.teaching,special:d.override}" :disabled="!ctx.editable" @click="edit(d.override,d.date)"><span>周{{'一二三四五六日'[d.weekday-1]}}</span><strong>{{d.date.slice(5)}}</strong><el-tag size="small" :type="!d.teaching?'info':d.override?'warning':'success'">{{d.override?names[d.override.type]:d.teaching?'正常教学':'周末休息'}}</el-tag><small>{{d.override?.name||'常规校历'}}</small><small v-if="d.override?.type==='MAKEUP'">按周{{'一二三四五六日'[d.effectiveDay-1]}}课表</small></button></div></section>
<section class="fx-panel"><div class="fx-section-title"><div><h3>校历例外安排</h3><p>放假日跳过点播查课，调休按指定星期查课。考试和临时作息仅登记时段。</p></div><el-button :icon="Plus" type="primary" :disabled="!ctx.editable" @click="edit()">新增安排</el-button></div><div class="fx-toolbar"><el-input v-model="query" placeholder="搜索名称或日期" clearable/></div><el-table :data="rows" empty-text="暂无特别安排"><el-table-column prop="date" label="日期" width="125"/><el-table-column prop="name" label="名称" min-width="150"/><el-table-column label="类型" width="120"><template #default="{row}"><el-tag :type="row.type==='HOLIDAY'?'info':'primary'">{{names[row.type]}}</el-tag></template></el-table-column><el-table-column label="课程或时段" min-width="160"><template #default="{row}">{{row.type==='MAKEUP'?`按周${'一二三四五六日'[row.sourceDay-1]}课表`:row.type==='HOLIDAY'?'全天休息':`${row.start}—${row.end}`}}</template></el-table-column><el-table-column prop="note" label="备注" min-width="150"/><el-table-column label="操作" width="120"><template #default="{row}"><el-button link type="primary" :disabled="!ctx.editable" @click="edit(row)">编辑</el-button><el-button link :disabled="!ctx.editable" @click="remove(row)">删除</el-button></template></el-table-column></el-table></section>
<el-dialog v-model="open" :title="form.id?'编辑安排':'新增校历安排'" width="580px" class="fx-dialog"><el-form label-position="top"><el-form-item label="安排名称"><el-input v-model="form.name" maxlength="80"/></el-form-item><div class="fx-form-grid"><el-form-item label="日期"><el-date-picker v-model="form.date" value-format="YYYY-MM-DD" :clearable="false"/></el-form-item><el-form-item label="安排类型"><el-select v-model="form.type"><el-option v-for="(name,key) in names" :key="key" :label="name" :value="key"/></el-select></el-form-item></div><el-form-item v-if="form.type==='MAKEUP'" label="补哪一天的课"><el-select v-model="form.sourceDay"><el-option v-for="(d,i) in ['一','二','三','四','五','六','日']" :key="d" :label="`星期${d}`" :value="i+1"/></el-select></el-form-item><div v-if="['EXAM','CUSTOM'].includes(form.type)" class="fx-form-grid"><el-form-item label="开始时间"><el-time-select v-model="form.start" start="06:00" end="23:00" step="00:10"/></el-form-item><el-form-item label="结束时间"><el-time-select v-model="form.end" start="06:00" end="23:00" step="00:10"/></el-form-item></div><el-form-item label="备注"><el-input v-model="form.note" type="textarea" :rows="3" maxlength="400"/></el-form-item></el-form><template #footer><el-button @click="open=false">取消</el-button><el-button type="primary" :disabled="!ctx.editable" @click="save">保存安排</el-button></template></el-dialog></div></template>
