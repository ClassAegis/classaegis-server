import { createRequire } from 'node:module'
import { mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'
const require = createRequire(import.meta.url)
const { chromium } = require(process.env.CAMPUS_PLAYWRIGHT || 'playwright')
const root = fileURLToPath(new URL('../', import.meta.url)), artifacts = `${root}/docs/screenshots`
await mkdir(artifacts, { recursive: true })
const browser = await chromium.launch({ channel: process.env.CAMPUS_BROWSER || 'msedge', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 }, deviceScaleFactor: 1 })
const checks = [], errors = [], requests = []
page.on('pageerror', error => errors.push(error.message))
page.on('request', request => { if (request.url().includes('/api/')) requests.push(request.method()) })
async function check(name, run) { await run(); checks.push({ name, pass: true }); console.log(`PASS ${name}`) }
const button = name => page.getByRole('button', { name, exact: true })
const closeDialog = async () => { const dialog = page.getByRole('dialog'); await dialog.getByRole('button', { name: '关闭', exact: true }).click(); await dialog.waitFor({ state: 'hidden' }) }
try {
  await page.goto(`${process.env.CAMPUS_BASE_URL || 'http://127.0.0.1:1423'}/?demo=1#notifications`)
  await check('通知深链接与示例记录', async () => { await page.getByRole('heading', { name: '通知中心', exact: true }).waitFor(); await page.getByText('离校前请检查教室设备', { exact: true }).waitFor() })
  await page.screenshot({ path: `${artifacts}/campus-notifications.png`, fullPage: true, animations: 'disabled' })
  await check('逐设备回执区分执行成功与人工确认', async () => {
    await button('查看回执').first().click()
    const drawer = page.getByRole('dialog')
    await drawer.getByText('人工确认', { exact: true }).first().waitFor()
    await drawer.getByText('执行成功', { exact: true }).first().waitFor()
    await drawer.getByText('事件历史', { exact: true }).waitFor()
    await drawer.getByRole('button', { name: 'Close this dialog' }).click()
  })
  await check('模板可编辑与复用，演示保存禁用', async () => {
    await page.getByRole('tab', { name: '通知模板' }).click(); await button('编辑').click()
    assert.equal(await button('保存模板').isDisabled(), true)
    await page.getByRole('dialog').getByRole('button', { name: '取消', exact: true }).click()
    await button('使用模板').click()
    assert.equal(await page.getByPlaceholder('例如：离校前请检查教室设备').inputValue(), '离校前请检查教室设备')
    assert.equal(await button('演示模式不可发送').isDisabled(), true)
    await closeDialog()
  })
  await button('设备配置').click()
  await check('配置列表与实测对账', async () => {
    await button('查看对账').nth(1).click(); await page.getByRole('heading', { name: '音频实测对账' }).waitFor()
    assert.match(await page.getByRole('dialog').innerText(), /32%/)
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
  })
  await page.screenshot({ path: `${artifacts}/campus-configurations.png`, fullPage: true, animations: 'disabled' })
  await check('批量选择与空配置校验', async () => {
    await button('批量配置').click()
    await page.getByRole('checkbox', { name: '选择七年级 · 1 班', exact: true }).locator('..').click()
    await page.getByRole('checkbox', { name: '选择八年级 · 1 班', exact: true }).locator('..').click()
    await button('生成变更预览').click(); await page.getByText('请至少勾选一项要修改的配置', { exact: true }).waitFor()
  })
  await check('逐设备差异预览及演示禁止提交', async () => {
    await page.getByRole('checkbox', { name: '设置音量', exact: true }).locator('..').click()
    await page.getByRole('spinbutton', { name: '目标音量' }).fill('55')
    await button('生成变更预览').click()
    await page.getByText('v3 → v4', { exact: true }).first().waitFor()
    assert.equal(await button('演示模式不可提交').isDisabled(), true)
    assert.equal(await page.locator('.campus-diff-new').first().textContent(), '55%')
    await page.screenshot({ path: `${artifacts}/campus-configuration-preview.png`, fullPage: true, animations: 'disabled' })
    await button('返回修改').click(); await page.getByRole('checkbox', { name: '设置音量', exact: true }).locator('..').waitFor(); await closeDialog()
  })
  await button('诊断中心').click()
  await check('诊断报告纯文本搜索与下载', async () => {
    await button('查看报告').click()
    await page.locator('.campus-report').waitFor()
    await page.getByPlaceholder('筛选报告中的文本行').fill('Authorization')
    assert.match(await page.locator('.campus-report').textContent(), /REDACTED/)
    const downloadEvent = page.waitForEvent('download'); await button('下载文本').click()
    assert.match((await downloadEvent).suggestedFilename(), /classaegis-diagnostic/)
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
  })
  await check('持久化采集记录及未上传状态', async () => {
    await page.getByRole('tab', { name: /采集记录/ }).click()
    await page.getByText('报告已收到', { exact: true }).waitFor(); await page.getByText('尚未收到', { exact: true }).waitFor()
  })
  await page.screenshot({ path: `${artifacts}/campus-diagnostics.png`, fullPage: true, animations: 'disabled' })
  await check('诊断能力过滤与只读采集', async () => {
    await button('采集诊断').click()
    assert.equal(await page.getByRole('checkbox', { name: '选择信息技术教室' }).isDisabled(), true)
    assert.equal(await button('演示模式不可采集').isDisabled(), true)
    await closeDialog()
  })
  await check('诊断按设备筛选并清除', async () => {
    await button('按设备筛选').click(); await page.getByRole('checkbox', { name: '选择八年级 · 1 班', exact: true }).locator('..').click(); await button('应用筛选').click()
    await page.getByText('尚未收到', { exact: true }).waitFor()
    assert.equal(await page.getByText('报告已收到', { exact: true }).count(), 0)
  })
  for (const width of [390, 1024, 1440]) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 1000 })
    for (const view of ['notifications', 'configurations', 'diagnostics']) {
      await page.goto(`${process.env.CAMPUS_BASE_URL || 'http://127.0.0.1:1423'}/?demo=1#${view}`)
      await page.reload()
      if (view === 'notifications') await page.getByRole('tab', { name: '通知记录' }).click()
      await page.locator('.campus-page .el-table__body').first().waitFor()
      await check(`${width}px ${view} 无页面横向溢出`, async () => assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true))
    }
    if (width === 390) await page.screenshot({ path: `${artifacts}/campus-mobile.png`, fullPage: true, animations: 'disabled' })
  }
  await page.setViewportSize({ width: 390, height: 844 })
  for (const [view, action] of [['notifications', '新建通知'], ['configurations', '批量配置'], ['diagnostics', '采集诊断']]) {
    await page.goto(`${process.env.CAMPUS_BASE_URL || 'http://127.0.0.1:1423'}/?demo=1#${view}`); await page.reload()
    await button(action).click(); await page.getByRole('dialog').waitFor()
    await check(`390px ${action} 表单不超出屏幕`, async () => {
      const bounds = await page.getByRole('dialog').boundingBox(); assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= 390)
    })
    await closeDialog()
  }
  await check('演示模式没有发起业务 API 请求', async () => assert.equal(requests.length, 0))
  await check('页面无 JavaScript 运行异常', async () => assert.deepEqual(errors, []))
  await writeFile(`${root}/docs/campus-ui-browser-results.json`, JSON.stringify({ date: new Date().toISOString(), mode: 'demo; actual Edge headless browser', checks, errors, limitations: ['只读演示；真实服务端写入验证单独记录'] }, null, 2))
} catch (error) { await page.screenshot({ path: `${artifacts}/campus-failure.png`, fullPage: true, animations: 'disabled' }); throw error }
finally { await browser.close() }
