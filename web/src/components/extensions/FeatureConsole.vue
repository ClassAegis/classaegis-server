<script setup>
import { computed, defineAsyncComponent, onMounted, provide, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { decodeFeatures,createRequestIdentityStore } from '../../utils/feature-extensions.js'
import { createFeatureDemoApi } from '../../utils/feature-demo.js'
const props=defineProps({api:Function,demoMode:Boolean,canWrite:Boolean,isAdmin:Boolean,section:{type:String,default:'policies'},demoState:Object})
const emit=defineEmits(['section-change','switch-account'])
const sections={policies:['终端策略','保存与下发桌面、锁屏、宣传、弹窗、护眼和硬件提醒设置。'],analytics:['教学统计','从真实采集记录分析教师、学科和设备使用情况。'],software:['软件资产','查看已安装和运行软件，管理受控操作与系统授权。'],risk:['风险与审核','复核画面风险，审核临时退出，查看终端事件。'],network:['网络诊断','配置受限探测目标，查看带宽、抖动、丢包和接入环境。'],access:['教师权限','维护任教职务、同步来源与独立控制授权。'],account:['个人中心','管理当前账号的偏好、授权和定向通知。']}
const views={policies:defineAsyncComponent(()=>import('./FeaturePolicies.vue')),analytics:defineAsyncComponent(()=>import('./FeatureAnalytics.vue')),software:defineAsyncComponent(()=>import('./FeatureSoftware.vue')),risk:defineAsyncComponent(()=>import('./FeatureRisk.vue')),network:defineAsyncComponent(()=>import('./FeatureNetwork.vue')),access:defineAsyncComponent(()=>import('./FeatureAccess.vue')),account:defineAsyncComponent(()=>import('./FeatureAccount.vue'))}
const section=computed(()=>sections[props.section]?props.section:'policies'),busy=ref(false),error=ref(''),revision=ref(0),recipients=ref([])
const demoRequest=props.demoMode?createFeatureDemoApi(props.demoState):null,identities=createRequestIdentityStore()
async function request(path,method='GET',body){return decodeFeatures(props.demoMode?await demoRequest(path,method,body):await props.api(`/api/v1/ops/extensions${path}`,{method,...(body===undefined?{}:{body:JSON.stringify(body)})}))}
async function identified(path,body){const result=await request(path,'POST',identities.body(path,body));identities.done(path,body);return result}
async function mutate(work,message='已保存') { if(busy.value)return false;busy.value=true;try{const result=await work();error.value='';revision.value++;ElMessage.success(props.demoMode?`演示：${message}`:message);return result ?? {ok:true}}catch(e){error.value=e.message;ElMessage.error(e.message);return false}finally{busy.value=false} }
async function devices(q,offset){if(props.demoMode)return props.demoState.devices.filter(d=>`${d.name} ${d.sn}`.includes(q)).slice(offset,offset+20);const result=decodeFeatures(await props.api(`/api/v1/devices?${new URLSearchParams({q,offset,limit:20})}`));return result.map(d=>({...d,capabilities:typeof d.capabilities==='string'?JSON.parse(d.capabilities):d.capabilities||[]}))}
provide('feature-console',{request,identified,mutate,devices,busy,recipients,revision,get canWrite(){return props.canWrite},get isAdmin(){return props.isAdmin},get demoMode(){return props.demoMode},switchAccount:()=>emit('switch-account'),fail:message=>{error.value=message;ElMessage.warning(message)},clearRequests:()=>identities.clear()})
onMounted(async()=>{try{recipients.value=await request('/recipients')}catch(e){error.value=e.message}})
</script>
<template><div class="feature-console"><div class="page-heading"><div><h1>能力与设置</h1><p>{{sections[section][1]}}</p></div><el-tag effect="plain" :type="demoMode?'warning':'success'">{{demoMode?'会话演示 · 刷新重置':'校内服务 · 数据持久化'}}</el-tag></div><nav class="fx-navigation" aria-label="扩展能力模块"><button v-for="(s,key) in sections" :key="key" :class="{active:section===key}" :aria-current="section===key?'page':undefined" @click="emit('section-change',key)">{{s[0]}}</button></nav><el-alert v-if="error" :title="error" type="error" show-icon closable @close="error=''"/><KeepAlive :max="7"><component :is="views[section]" :key="section"/></KeepAlive></div></template>
