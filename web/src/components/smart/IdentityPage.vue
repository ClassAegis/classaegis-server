<script setup>
import { inject, reactive, ref } from 'vue'
import { CircleCheck, DocumentChecked } from '@element-plus/icons-vue'
import { clone, validateIdentity } from '../../utils/smart-workspace.js'

const ctx = inject('smart-console')
const form = reactive(clone(ctx.state.identity))
const validated = ref('')
function validate(save) {
  ctx.act(() => {
    const settings = validateIdentity(form)
    if (save) {
      Object.assign(ctx.state.identity, settings)
      ctx.state.identitySaved = Date.now()
    }
    validated.value = JSON.stringify(settings)
  }, save ? '身份源演示草稿已保存' : '格式校验通过')
}
</script>

<template>
  <div class="smart-split">
    <section class="fx-panel">
      <div class="fx-section-title"><h3>身份源配置</h3><el-tag type="info">待连接</el-tag></div>
      <el-form label-position="top" :disabled="!ctx.editable" @submit.prevent>
        <el-form-item label="协议"><el-radio-group v-model="form.protocol"><el-radio-button value="OIDC">OpenID Connect</el-radio-button><el-radio-button value="LDAP">LDAP</el-radio-button></el-radio-group></el-form-item>
        <el-form-item label="身份源名称"><el-input v-model="form.name" maxlength="80"/></el-form-item>
        <template v-if="form.protocol === 'OIDC'">
          <el-form-item label="Issuer"><el-input v-model.trim="form.issuer" placeholder="https://id.example.edu" maxlength="500"/></el-form-item>
          <el-form-item label="Client ID"><el-input v-model.trim="form.clientId" maxlength="200"/></el-form-item>
          <el-form-item label="回调地址"><el-input v-model.trim="form.redirectUri" placeholder="https://console.example.edu/oauth/callback" maxlength="500"/></el-form-item>
        </template>
        <template v-else>
          <el-form-item label="LDAPS 地址"><el-input v-model.trim="form.server" placeholder="ldaps://directory.example.edu:636" maxlength="500"/></el-form-item>
          <el-form-item label="目录根（Base DN）"><el-input v-model.trim="form.baseDn" placeholder="dc=example,dc=edu" maxlength="500"/></el-form-item>
          <div class="fx-form-grid">
            <el-form-item label="用户名属性"><el-input v-model.trim="form.userField" maxlength="80"/></el-form-item>
            <el-form-item label="组属性"><el-input v-model.trim="form.groupField" maxlength="80"/></el-form-item>
          </div>
        </template>
        <div class="smart-actions"><el-button :icon="CircleCheck" @click="validate(false)">校验格式</el-button><el-button type="primary" :icon="DocumentChecked" @click="validate(true)">保存演示草稿</el-button></div>
      </el-form>
    </section>
    <section class="fx-panel">
      <div class="fx-section-title"><h3>角色与回退</h3></div>
      <el-form label-position="top" :disabled="!ctx.editable">
        <el-form-item label="默认角色"><el-select v-model="form.role"><el-option label="只读审计" value="AUDITOR"/><el-option label="运维" value="OPERATOR"/></el-select></el-form-item>
      </el-form>
      <dl class="smart-facts">
        <div><dt>本地管理员</dt><dd>保留应急登录</dd></div>
        <div><dt>格式校验</dt><dd>{{ validated === JSON.stringify(form) ? '已通过' : '待校验' }}</dd></div>
        <div><dt>草稿</dt><dd>{{ ctx.state.identitySaved ? '当前会话已保存' : '未保存' }}</dd></div>
        <div><dt>角色同步与账号停用</dt><dd>待服务端接入</dd></div>
      </dl>
    </section>
  </div>
</template>
