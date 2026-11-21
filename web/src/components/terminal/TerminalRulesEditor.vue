<script setup>
import { cleanKinds } from '../../utils/terminal-workspace.js'
defineProps({ value:Object, kind:String, disabled:Boolean })
</script>
<template><div class="terminal-rule-editor">
<template v-if="kind==='applications'">
  <div class="information-form-grid"><el-form-item label="软件限制"><el-switch v-model="value.softwareEnabled" :disabled="disabled"/></el-form-item><el-form-item label="弹窗拦截（Windows）"><el-switch v-model="value.popupEnabled" :disabled="disabled"/></el-form-item></div>
  <el-form-item label="软件模式"><el-radio-group v-model="value.mode" :disabled="disabled"><el-radio value="deny">黑名单 · 命中限制</el-radio><el-radio value="allow">白名单 · 仅允许名单</el-radio></el-radio-group></el-form-item>
  <h3>软件进程规则 <small>支持 * 和 ?；不可只填通配符</small></h3>
  <div v-for="(r,i) in value.software" :key="i" class="terminal-rule-row"><el-input v-model="r.process" placeholder="game.exe" :aria-label="`软件进程 ${i+1}`" :disabled="disabled"/><el-input v-model="r.note" placeholder="规则说明" :disabled="disabled" maxlength="120"/><el-button link type="danger" :disabled="disabled" @click="value.software.splice(i,1)">删除</el-button></div>
  <el-button size="small" :disabled="disabled || value.software.length>=100" @click="value.software.push({process:'',note:''})">添加软件规则</el-button>
  <h3>教学白名单 <small>系统保护与教学放行优先于限制</small></h3>
  <div v-for="(_,i) in value.teaching" :key="i" class="terminal-rule-row"><el-input v-model="value.teaching[i]" :aria-label="`教学进程 ${i+1}`" placeholder="seewo.exe" :disabled="disabled"/><el-button link type="danger" :disabled="disabled" @click="value.teaching.splice(i,1)">删除</el-button></div><el-button size="small" :disabled="disabled || value.teaching.length>=100" @click="value.teaching.push('')">添加教学进程</el-button>
  <h3>窗口规则 <small>已填写条件须同时命中</small></h3>
  <div v-for="(r,i) in value.windows" :key="i" class="terminal-window-rule"><div class="terminal-rule-row"><el-input v-model="r.process" placeholder="进程名（可选）" :disabled="disabled"/><el-input v-model="r.title" placeholder="窗口标题，如 *推广*" :disabled="disabled" maxlength="128"/></div><div class="terminal-rule-row"><el-input v-model="r.className" placeholder="窗口类名（可选）" :disabled="disabled" maxlength="128"/><el-select v-model="r.action" :disabled="disabled" aria-label="窗口动作"><el-option value="close" label="关闭窗口"/><el-option value="hide" label="隐藏窗口"/></el-select><el-button link type="danger" :disabled="disabled" @click="value.windows.splice(i,1)">删除</el-button></div></div><el-button size="small" :disabled="disabled || value.windows.length>=100" @click="value.windows.push({process:'',title:'',className:'',action:'close',note:''})">添加窗口规则</el-button>
  <p class="information-footnote">Linux 软件进程匹配区分大小写；Windows 不区分。Linux 弹窗拦截待适配。</p>
</template>
<template v-else-if="kind==='websites'">
  <el-form-item label="过滤模式"><el-radio-group v-model="value.mode" :disabled="disabled"><el-radio value="deny">黑名单</el-radio><el-radio value="allow">白名单</el-radio></el-radio-group></el-form-item>
  <template v-for="[key,title] in [['domains','过滤域名'],['teachingDomains','教学放行域名']]" :key="key"><h3>{{ title }}</h3><div v-for="(r,i) in value[key]" :key="i" class="terminal-rule-row"><el-input v-model="r.domain" placeholder="example.com（不含协议或路径）" :aria-label="`${title} ${i+1}`" :disabled="disabled"/><el-checkbox v-model="r.subdomains" :disabled="disabled">含子域名</el-checkbox><el-button link type="danger" :disabled="disabled" @click="value[key].splice(i,1)">删除</el-button></div><el-button size="small" :disabled="disabled || value[key].length>=100" @click="value[key].push({domain:'',subdomains:true,note:''})">添加{{ title }}</el-button></template>
  <p class="information-footnote">教学域名优先放行。按完整域名边界匹配，不匹配网址路径；真实网络过滤组件待接入。</p>
</template>
<template v-else-if="kind==='cleanup'">
  <el-form-item label="处理方式"><el-radio-group v-model="value.action" :disabled="disabled"><el-radio value="clean">安全清理</el-radio><el-radio value="migrate">大文件迁移</el-radio></el-radio-group></el-form-item>
  <h3>扫描目录 <small>本地绝对路径；禁止系统与课佑业务目录</small></h3><div v-for="(_,i) in value.roots" :key="i" class="terminal-rule-row"><el-input v-model="value.roots[i]" :aria-label="`扫描目录 ${i+1}`" :disabled="disabled"/><el-button link type="danger" :disabled="disabled" @click="value.roots.splice(i,1)">删除</el-button></div><el-button size="small" :disabled="disabled || value.roots.length>=10" @click="value.roots.push('')">添加目录</el-button>
  <el-form-item label="文件类别"><el-checkbox-group v-model="value.categories" :disabled="disabled"><el-checkbox v-for="(label,key) in cleanKinds" :key="key" :value="key">{{ label }}</el-checkbox></el-checkbox-group></el-form-item>
  <div class="information-form-grid"><el-form-item label="至少多少天未更新"><el-input-number v-model="value.olderDays" :min="1" :max="3650" :disabled="disabled"/></el-form-item><el-form-item label="最小大小（MiB）"><el-input-number v-model="value.minMiB" :min="1" :max="102400" :disabled="disabled"/></el-form-item></div>
  <el-form-item v-if="value.action==='migrate'" label="迁移目标目录"><el-input v-model="value.destination" :disabled="disabled"/></el-form-item>
  <p class="information-footnote">演示根目录：Windows 为 C:/ClassAegisDemo，Linux 为 /var/lib/classaegis-demo。迁移示例目标盘每设备可用 2 GiB，空间不足整批拒绝。只修改内存中的虚拟文件。</p>
</template>
<template v-else-if="kind==='restore'">
  <el-form-item label="计划接入方案"><el-select v-model="value.provider" :disabled="disabled"><el-option label="尚未选择" value="none"/><el-option label="Windows UWF（需兼容系统）" value="uwf"/><el-option label="第三方还原方案" value="third-party"/><el-option label="Linux Overlay（待验证）" value="overlay"/></el-select></el-form-item>
  <h3>受保护卷</h3><div v-for="(_,i) in value.protectedVolumes" :key="i" class="terminal-rule-row"><el-input v-model="value.protectedVolumes[i]" placeholder="Windows C: / Linux /home" :disabled="disabled"/><el-button link type="danger" :disabled="disabled" @click="value.protectedVolumes.splice(i,1)">删除</el-button></div><el-button size="small" :disabled="disabled || value.protectedVolumes.length>=10" @click="value.protectedVolumes.push('')">添加保护卷</el-button>
  <h3>排除目录</h3><div v-for="(_,i) in value.excludedPaths" :key="i" class="terminal-rule-row"><el-input v-model="value.excludedPaths[i]" :disabled="disabled"/><el-button link type="danger" :disabled="disabled" @click="value.excludedPaths.splice(i,1)">删除</el-button></div><el-button size="small" :disabled="disabled || value.excludedPaths.length>=20" @click="value.excludedPaths.push('')">添加排除目录</el-button>
  <el-form-item label="恢复方式"><el-radio-group v-model="value.recovery" :disabled="disabled"><el-radio value="reboot">重启恢复</el-radio><el-radio value="manual">维护时手动恢复</el-radio></el-radio-group></el-form-item>
  <div class="information-form-grid"><el-form-item label="维护开始"><el-time-select v-model="value.maintenanceStart" start="00:00" end="23:55" step="00:05" :disabled="disabled"/></el-form-item><el-form-item label="维护结束"><el-time-select v-model="value.maintenanceEnd" start="00:00" end="23:55" step="00:05" :disabled="disabled"/></el-form-item></div>
  <el-form-item label="升级穿透草稿"><el-switch v-model="value.upgradePassThrough" :disabled="disabled"/></el-form-item><el-alert title="方案尚未接入：仅保存配置草稿、预检查；不会启用磁盘保护或重启设备。" type="info" :closable="false"/>
</template>
</div></template>
