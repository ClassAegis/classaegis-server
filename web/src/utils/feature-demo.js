import { copyFeature, featureDefaults } from './feature-extensions.js'
export function createFeatureDemo() {
  const id = i => `10000000-0000-4000-8000-${String(i).padStart(12,'0')}`
  const devices = [0,1,2].map(i => ({id:id(i+1),name:`一年级 ${i+1} 班`,sn:`DEMO-EXT-${i+1}`,online:i!==2,capabilities:i===1?[]:['extensions.software.inventory.v1','extensions.software.uninstall.v1','extensions.software.disable.v1','extensions.os.activate.v1','extensions.network.probe.v1','extensions.popup.pick.v1',...['desktop','exit','popup','software','risk','eyecare','usb'].map(f=>`extensions.policy.${f}.v1`)]}))
  return { devices, assets:[], policies:[], jobs:[], inventory:[{deviceId:id(1),name:devices[0].name,sn:devices[0].sn,generationAt:Date.now()-60000,platform:'Windows',osVersion:'Windows 11 · 示例',licenseStatus:'UNKNOWN',apps:[{appId:'demo.teaching',name:'示例教学应用',version:'1.0',publisher:'演示素材',running:true,compliant:true},{appId:'demo.game',name:'示例非教学应用',version:'2.1',publisher:'演示素材',running:false,compliant:false}]}],
    teachers:[],grants:[],rooms:[{id:id(11),name:'一年级 1 班'},{id:id(12),name:'一年级 2 班'}],users:[{id:'demo-user',username:'demo-admin',displayName:'演示管理员',role:'ADMIN'}],reports:[],exits:[],alerts:[],profile:{user:{id:'demo-user',username:'demo-admin',displayName:'演示管理员',role:'ADMIN'},revision:0,preferences:{riskNotifications:true,minLevel:'LOW',quietStart:'22:00',quietEnd:'07:00',timezone:'Asia/Shanghai'},grants:[],unread:0},clearRevision:'demo-0' }
}
export function createFeatureDemoApi(state) {
  const page=(rows,u)=>({items:copyFeature(rows.slice(Number(u.searchParams.get('offset')||0),Number(u.searchParams.get('offset')||0)+Number(u.searchParams.get('limit')||20))),total:rows.length})
  return async function request(path,method='GET',body) {
    const u=new URL(`https://demo.invalid${path}`),p=u.pathname,parts=p.split('/').filter(Boolean)
    if(p==='/catalog')return {policyFeatures:{},delivery:'SIGNED_COMMAND'}
    if(p==='/recipients')return copyFeature(state.users)
    if(p==='/assets' && method==='GET')return page(state.assets.filter(a=>a.kind===u.searchParams.get('kind')).map(({base64,...a})=>a),u)
    if(p==='/assets' && method==='POST'){const bytes=Uint8Array.from(atob(body.base64),c=>c.charCodeAt(0)),sha256=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),v=>v.toString(16).padStart(2,'0')).join('');const row={id:body.requestId,kind:body.kind,name:body.name,mime:body.mime,base64:body.base64,byteSize:bytes.length,sha256,createdAt:Date.now()};state.assets.push(row);return copyFeature(row)}
    if(parts[0]==='assets' && parts[2]==='preview'){const asset=state.assets.find(a=>a.id===parts[1]);if(!asset)throw new Error('素材不存在');return {mime:asset.mime,base64:asset.base64}}
    if(parts[0]==='assets' && method==='DELETE'){const id=parts[1];if(state.policies.some(p=>p.config.lockWallpaperId===id || p.config.screenshotTemplateIds?.includes(id)) || state.reports.some(r=>r.body.evidenceRef===id))throw new Error('素材已被引用，不能删除');state.assets=state.assets.filter(a=>a.id!==id);return {deleted:true}}
    if(p==='/policies' && method==='GET')return page(state.policies.filter(r=>!u.searchParams.get('feature') || r.feature===u.searchParams.get('feature')),u)
    if(parts[0]==='policies' && ['POST','PUT'].includes(method) && parts[2]!=='apply') {
      const previous=state.policies.find(r=>r.id===parts[1]);if(previous && previous.revision!==body.revision)throw new Error('演示版本已变更，请刷新')
      const row={...copyFeature(body),id:previous?.id || crypto.randomUUID(),revision:(previous?.revision||0)+1,queuedRevision:previous?.queuedRevision||0,updatedAt:Date.now()};const i=state.policies.findIndex(r=>r.id===row.id);if(i>=0)state.policies.splice(i,1,row);else state.policies.unshift(row);return copyFeature(row)
    }
    if(p==='/jobs')return page(state.jobs,u)
    if(p==='/inventory')return page(state.inventory,u)
    if(p==='/analytics')return {items:[],total:0}
    if(p==='/reports')return page(state.reports.filter(r=>r.kind===u.searchParams.get('kind')),u)
    if(p==='/exit-requests')return page(state.exits,u)
    if(parts[0]==='exit-requests' && parts[2]==='decision'){const r=state.exits.find(r=>r.id===parts[1]);if(!r)throw new Error('请求不存在');r.state=body.decision;return copyFeature(r)}
    if(p==='/actions' || parts[2]==='apply') {
      const policy=parts[2]==='apply'?state.policies.find(r=>r.id===parts[1]):null
      const action=policy?'POLICY_APPLY':body.action,ids=policy?.deviceIds || body.deviceIds
      if(!ids?.length)throw new Error('请选择目标设备')
      const capability=action==='POLICY_APPLY'?`extensions.policy.${policy.feature}.v1`:({SOFTWARE_INVENTORY:'extensions.software.inventory.v1',SOFTWARE_UNINSTALL:'extensions.software.uninstall.v1',SOFTWARE_DISABLE:'extensions.software.disable.v1',OS_ACTIVATE:'extensions.os.activate.v1',NETWORK_PROBE:'extensions.network.probe.v1',POPUP_PICK_WINDOW:'extensions.popup.pick.v1'}[action])
      if(ids.some(id=>!state.devices.find(d=>d.id===id)?.capabilities.includes(capability)))throw new Error('所选示例设备未声明支持该操作')
      const taskId=crypto.randomUUID();for(const id of ids){const d=state.devices.find(d=>d.id===id);state.jobs.unshift({id:crypto.randomUUID(),action,taskId,deviceId:id,name:d.name,sn:d.sn,status:'PENDING',createdAt:Date.now()})}if(policy)policy.queuedRevision=policy.revision;return {taskId}
    }
    if(parts[0]==='risks' && parts[2]==='review'){const r=state.reports.find(r=>r.id===parts[1]);if(!r || r.decision)throw new Error('事件不存在或已复核');Object.assign(r,body,{reviewedBy:'演示管理员',reviewedAt:Date.now()});return copyFeature(r)}
    if(p==='/teachers' && method==='GET')return copyFeature({teachers:state.teachers,grants:state.grants,rooms:state.rooms,users:state.users,clearRevision:state.clearRevision})
    if(parts[0]==='teachers') {
      const sync=teacher=>{state.grants=state.grants.filter(g=>!(g.teacherId===teacher.id && g.source==='SYNC'));if(teacher.syncEnabled){const rooms=[...new Set(teacher.appointments.flatMap(a=>a.roomIds))];if(rooms.length)state.grants.push({id:crypto.randomUUID(),teacherId:teacher.id,roomIds:rooms,actions:['view'],source:'SYNC',expiresAt:4102444800000,revision:1})}}
      if(parts[1]==='sync'){state.teachers.forEach(sync);state.clearRevision=crypto.randomUUID();return {}}
      const old=state.teachers.find(t=>t.id===parts[1]),row={...copyFeature(body),id:old?.id || crypto.randomUUID(),revision:(old?.revision||0)+1};if(old)state.teachers.splice(state.teachers.indexOf(old),1,row);else state.teachers.push(row);sync(row);state.clearRevision=crypto.randomUUID();return copyFeature(row)
    }
    if(parts[0]==='grants') {
      if(parts[1]==='clear'){const old=state.grants.length;state.grants=state.grants.filter(g=>g.source==='SYNC' || (body.source!=='ALL_MANUAL' && g.source!==body.source));state.clearRevision=crypto.randomUUID();return {deleted:old-state.grants.length}}
      if(method==='DELETE'){state.grants=state.grants.filter(g=>g.id!==parts[1]);state.clearRevision=crypto.randomUUID();return {}}
      const row={...copyFeature(body),id:parts[1] || crypto.randomUUID(),revision:1,source:'MANUAL'};state.grants.push(row);state.clearRevision=crypto.randomUUID();return copyFeature(row)
    }
    if(p==='/me'){if(method==='PUT'){Object.assign(state.profile,{revision:state.profile.revision+1,preferences:copyFeature(body.preferences)});state.profile.user.displayName=body.displayName}return copyFeature(state.profile)}
    if(p==='/me/alerts')return page(state.alerts,u)
    if(parts[0]==='me' && parts[1]==='alerts' && parts[3]==='read'){const r=state.alerts.find(r=>r.id===parts[2]);if(r)r.readAt=Date.now();return {read:true}}
    throw new Error('此演示入口尚无对应数据')
  }
}
