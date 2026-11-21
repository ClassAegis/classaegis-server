// 仅在隔离的 *_test 数据库运行；设备回执由测试请求模拟，不操作真实桌面。
import { createRequire } from 'node:module'
import { readFile, writeFile, mkdir } from 'node:fs/promises'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'
const require = createRequire(import.meta.url)
const { chromium, request: requests } = require(process.env.CAMPUS_PLAYWRIGHT || 'playwright')
const baseURL = process.env.CAMPUS_LIVE_URL || 'http://127.0.0.1:18091'
const database = process.env.CAMPUS_TEST_DATABASE
if (!database || !/^[A-Za-z0-9_]+test$/.test(database)) throw new Error('CAMPUS_TEST_DATABASE 必须指定以 test 结尾的隔离测试库')
const password = (await readFile(process.env.CAMPUS_ADMIN_PASSWORD_FILE, 'utf8')).trim()
const adminName = process.env.CAMPUS_ADMIN_USERNAME || 'console-test'
const api = await requests.newContext({ baseURL })
async function json(path, method = 'GET', data, token) {
  const response = await api.fetch(`/api/v1${path}`, { method, ...(data ? { data } : {}), headers: token ? { Authorization: `Bearer ${token}` } : {} })
  assert.equal(response.ok(), true, `${method} ${path}: HTTP ${response.status()}`)
  return response.json()
}
const admin = await json('/auth/login', 'POST', { username: adminName, password })
const fixture = [], suffix = crypto.randomUUID().slice(0, 8)
for (const index of [1, 2]) {
  const sn = `CONSOLE-${suffix}-${index}`
  const code = await json('/admin/activation-codes', 'POST', { validMinutes: 10 }, admin.accessToken)
  const credential = await json('/devices/activate', 'POST', { schoolCode: 'demo', sn, activationCode: code.activationCode, protocolVersion: '0.1', agentVersion: '0.1.0' })
  const [device] = await json(`/devices?q=${sn}`, 'GET', null, admin.accessToken)
  assert.match(device.id, /^[a-f0-9-]{36}$/)
  execFileSync(process.env.CAMPUS_MYSQL_BIN, ['--host=127.0.0.1', '--port=13316', '--user=root', `--database=${database}`, '-e', `UPDATE device SET capabilities='["SEND_MESSAGE","DIAGNOSTICS_COLLECT"]' WHERE id='${device.id}'`], { stdio: 'pipe' })
  fixture.push({ ...device, ...credential })
}
const browser = await chromium.launch({ channel: process.env.CAMPUS_BROWSER || 'msedge', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const checks = [], errors = [], adminRequests = []
page.on('pageerror', error => errors.push(error.message))
page.on('request', request => { if (request.url().includes('/api/v1/admin/')) adminRequests.push(request.url()) })
const root = fileURLToPath(new URL('../', import.meta.url))
const button = name => page.getByRole('button', { name, exact: true })
async function check(name, run) { await run(); checks.push({ name, pass: true }); console.log(`PASS ${name}`) }
async function selectDevice(device) {
  await page.getByPlaceholder('搜索设备名称或 SN').fill(device.sn)
  await page.getByRole('dialog').getByRole('button', { name: '搜索', exact: true }).click()
  await page.getByRole('checkbox', { name: `选择${device.sn}`, exact: true }).locator('..').click()
}
async function login(username, pass, view = 'notifications') {
  await page.goto(`${baseURL}/#${view}`)
  await page.getByPlaceholder('输入管理员账号').fill(username)
  await page.getByPlaceholder('输入密码', { exact: true }).fill(pass)
  await button('进入管理台').click()
  await page.getByRole('heading', { name: view === 'notifications' ? '通知中心' : '设备配置', exact: true }).waitFor()
}
async function logout() {
  await page.locator('.user-menu').click(); await page.getByText('退出登录', { exact: true }).click()
  await page.getByPlaceholder('输入管理员账号').waitFor()
}
try {
  await check('实际 JAR 静态页面登录与 API 鉴权', () => login(adminName, password))
  const templateName = `离校检查-${suffix}`
  await check('创建通知模板并持久化', async () => {
    await page.getByRole('tab', { name: '通知模板' }).click(); await button('新建模板').click()
    await page.getByLabel('模板名称', { exact: true }).fill(templateName)
    await page.getByLabel('通知标题', { exact: true }).fill(`设备检查-${suffix}`)
    await page.getByLabel('通知正文', { exact: true }).fill('请检查教室设备。<script>文本应原样显示</script>')
    await button('保存模板').click(); await page.getByText(templateName, { exact: true }).waitFor()
    assert.ok((await json('/notification-templates', 'GET', null, admin.accessToken)).some(t => t.name === templateName))
  })
  let createdNotice, originalRequest, repeatedRequest
  await check('通知响应丢失后跨刷新恢复原请求，不重复建任务', async () => {
    await page.locator('.campus-template').filter({ hasText: templateName }).getByRole('button', { name: '使用模板', exact: true }).click()
    await selectDevice(fixture[0])
    let dropped = false
    await page.route('**/api/v1/notifications', async route => {
      if (route.request().method() !== 'POST') return route.continue()
      if (!dropped) {
        originalRequest = route.request().postData(); const response = await route.fetch(); assert.equal(response.ok(), true)
        createdNotice = await response.json(); dropped = true; return route.abort('failed')
      }
      repeatedRequest = route.request().postData(); return route.continue()
    })
    await button('发送到 1 台设备').click(); await button('按原请求重试').waitFor()
    await page.reload(); await button('恢复待确认请求').click(); await button('按原请求重试').click()
    await page.getByRole('dialog').getByRole('heading', { name: `设备检查-${suffix}`, exact: true }).waitFor()
    assert.equal(originalRequest, repeatedRequest)
    const notices = await json('/notifications?limit=100', 'GET', null, admin.accessToken)
    assert.equal(notices.filter(n => n.title === `设备检查-${suffix}`).length, 1)
    await page.unroute('**/api/v1/notifications')
  })
  await check('设备事件写入后，页面显示人工确认并转义正文', async () => {
    await json(`/device-channel/${fixture[0].sn}/notification-events`, 'POST', { events: [{ eventId: crypto.randomUUID(), msgId: createdNotice.deliveries[0].msg_id, state: 'ACKNOWLEDGED', ts: Date.now() }] }, fixture[0].mqttToken)
    await button('更新回执').click(); await page.getByRole('dialog').getByText('人工确认', { exact: true }).first().waitFor()
    assert.ok((await page.locator('.campus-message-body').textContent()).includes('<script>'))
    assert.equal(await page.locator('.campus-message-body script').count(), 0)
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
  })
  await check('批量配置经服务端预览后提交', async () => {
    await button('设备配置').click(); await button('批量配置').click(); await selectDevice(fixture[0]); await selectDevice(fixture[1])
    await page.getByRole('checkbox', { name: '设置音量', exact: true }).locator('..').click()
    await page.getByRole('spinbutton', { name: '目标音量' }).fill('37')
    await button('生成变更预览').click(); await page.getByText('v0 → v1', { exact: true }).first().waitFor()
    await button('确认提交配置').click(); await page.getByText('期望配置已保存', { exact: true }).waitFor(); await button('完成').click()
    for (const device of fixture) { const config = await json(`/device-configurations/${device.id}`, 'GET', null, admin.accessToken); assert.equal(config.revision, 1); assert.equal(config.desired.audio.volume, 37) }
  })
  await check('设备实际状态上报与配置对账显示', async () => {
    await json(`/device-channel/${fixture[0].sn}/configuration/sync`, 'POST', { appliedRevision: 1, observed: { audio: { volume: 37 } }, ts: Date.now() }, fixture[0].mqttToken)
    await page.locator('.campus-page').getByRole('button', { name: '刷新', exact: true }).click()
    const row = page.locator('.campus-page .el-table__row').filter({ hasText: fixture[0].sn })
    await row.getByText('已对齐', { exact: true }).waitFor(); await row.getByRole('button', { name: '查看对账' }).click()
    await page.getByRole('heading', { name: '音频实测对账' }).waitFor()
    assert.match(await page.getByRole('dialog').innerText(), /37%/)
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
  })
  await check('预览后版本冲突返回编辑，整批不被误提交', async () => {
    await button('批量配置').click(); await selectDevice(fixture[0]); await selectDevice(fixture[1])
    await page.getByRole('checkbox', { name: '设置音量', exact: true }).locator('..').click()
    await page.getByRole('spinbutton', { name: '目标音量' }).fill('55'); await button('生成变更预览').click()
    await page.getByText('v1 → v2', { exact: true }).first().waitFor()
    const another = await json('/device-configurations/preview', 'POST', { deviceIds: [fixture[0].id], patch: { audio: { volume: 66 } } }, admin.accessToken)
    await json(`/device-configurations/previews/${another.previewId}/apply`, 'POST', null, admin.accessToken)
    await button('确认提交配置').click(); await page.getByText('设备版本已变化或预览已过期，本批未提交。请重新生成预览。', { exact: true }).waitFor()
    const unchanged = await json(`/device-configurations/${fixture[1].id}`, 'GET', null, admin.accessToken)
    assert.equal(unchanged.revision, 1); assert.equal(unchanged.desired.audio.volume, 37)
    await page.getByRole('dialog').getByRole('button', { name: '关闭', exact: true }).click()
  })
  let diagnosticRequest
  await check('真实诊断请求刷新后仍可查询', async () => {
    await button('诊断中心').click(); await button('采集诊断').click(); await selectDevice(fixture[0])
    const response = page.waitForResponse(r => r.url().endsWith(`/diagnostics/devices/${fixture[0].id}/requests`) && r.request().method() === 'POST')
    await button('确认采集').click(); diagnosticRequest = await (await response).json(); await button('完成').click()
    await page.reload(); await page.getByRole('tab', { name: /采集记录/ }).click()
    await page.locator('.campus-page .el-table__row').filter({ hasText: fixture[0].sn }).waitFor()
  })
  const reportId = crypto.randomUUID()
  await check('模拟设备上传诊断后页面展示脱敏报告', async () => {
    await json(`/device-channel/${fixture[0].sn}/diagnostic-reports`, 'POST', { reportId, requestId: diagnosticRequest.requestId, summary: `控制台联调-${suffix}`, report: 'Core: connected\nAuthorization: Bearer ui-private-token\npassword=ui-private-password' }, fixture[0].mqttToken)
    await page.locator('.campus-page').getByRole('button', { name: '刷新', exact: true }).click()
    await page.locator('.campus-page .el-table__row').filter({ hasText: fixture[0].sn }).getByRole('button', { name: '查看报告', exact: true }).click()
    await page.locator('.campus-report').waitFor()
    const text = await page.locator('.campus-report').textContent(); assert.ok(!text.includes('ui-private-token') && !text.includes('ui-private-password'))
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
  })
  for (const [role, canWrite] of [['AUDITOR', false], ['OPERATOR', true]]) {
    await check(`${role} 页面权限与管理 API 隔离`, async () => {
      const username = `ui-${role.toLowerCase()}-${suffix}`
      await json('/admin/users', 'POST', { username, password, role }, admin.accessToken)
      await logout(); adminRequests.length = 0; await login(username, password)
      assert.equal(await button('新建通知').isDisabled(), !canWrite)
      await button('设备配置').click(); assert.equal(await button('批量配置').isDisabled(), !canWrite)
      await button('诊断中心').click(); assert.equal(await button('采集诊断').isDisabled(), !canWrite)
      assert.equal(adminRequests.length, 0)
    })
  }
  await check('真实页面无 JavaScript 运行异常', async () => assert.deepEqual(errors, []))
  await writeFile(`${root}/docs/campus-ui-live-results.json`, JSON.stringify({ date: new Date().toISOString(), environment: 'Actual packaged Java SP + MySQL 8.4 + Edge headless; isolated campus_console_test', checks, errors, limitations: ['设备能力通过隔离测试库设置，设备回执和诊断上传为测试请求模拟；未连接真实桌面或 EMQX'] }, null, 2))
} catch (error) { await mkdir(`${root}/docs/screenshots`, { recursive: true }); await page.screenshot({ path: `${root}/docs/screenshots/campus-live-failure.png`, fullPage: true, animations: 'disabled' }); throw error }
finally { await browser.close(); await api.dispose() }
