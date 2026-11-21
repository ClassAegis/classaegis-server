import { createRequire } from 'node:module'
import { mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'
const require = createRequire(import.meta.url)
const { chromium } = require(process.env.CAMPUS_PLAYWRIGHT || 'playwright')
const root = fileURLToPath(new URL('../', import.meta.url))
const base = process.env.CAMPUS_BASE_URL || 'http://127.0.0.1:1423'
const browser = await chromium.launch({ executablePath: process.env.CAMPUS_BROWSER_PATH || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
page.setDefaultTimeout(10000)
const checks = [], errors = [], requests = []
page.on('pageerror', error => errors.push(error.message))
page.on('request', request => { if (request.url().includes('/api/')) requests.push(request.method() + ' ' + request.url()) })
const button = name => page.getByRole('button', { name, exact: true })
const tabs = () => page.locator('.patrol-settings-tabs')
const nav = () => page.locator('.side-nav')
async function check(name, run) { await run(); checks.push({ name, pass: true }); console.log('PASS ' + name) }
async function choice(label, value) {
  await page.getByRole('combobox', { name: label, exact: true }).click()
  await page.getByRole('option', { name: value, exact: true }).click()
}
await mkdir(`${root}/docs/screenshots`, { recursive: true })
try {
  await page.goto(`${base}/?demo=1#patrol-settings`)
  await page.locator('.patrol-settings-page').waitFor()
  await check('水印即时预览、应用与导航后保留', async () => {
    await page.getByRole('textbox', { name: '自定义水印文本', exact: true }).fill('自动验证水印')
    await page.locator('.patrol-setting-preview svg').getByText(/自动验证水印/).first().waitFor()
    await button('应用水印').click()
    await nav().getByRole('button', { name: '设备巡视', exact: true }).click()
    await page.locator('.patrol-tile svg').getByText(/自动验证水印/).first().waitFor()
    await page.locator('.patrol-heading-tools').getByRole('button', { name: '巡视设置', exact: true }).click()
    assert.equal(await page.getByRole('textbox', { name: '自定义水印文本', exact: true }).inputValue(), '自动验证水印')
  })
  await page.screenshot({ path: `${root}/docs/screenshots/patrol-settings-watermark.png`, fullPage: true })
  await tabs().getByRole('button', { name: /网络摄像头/ }).click()
  await check('必填、无效主机校验与新增配置', async () => {
    await button('添加摄像头').click(); await button('保存演示配置').click()
    await page.getByText('请填写摄像头名称、地址并关联教室', { exact: true }).waitFor()
    await page.getByRole('textbox', { name: '摄像头名称', exact: true }).fill('自动验证摄像头')
    await choice('关联摄像头教室', '一年级 3 班')
    await page.getByRole('textbox', { name: '摄像头主机', exact: true }).fill('999.1.2.3')
    await button('保存演示配置').click(); await page.getByText('请输入有效的 IPv4 地址', { exact: true }).waitFor()
    await page.getByRole('textbox', { name: '摄像头主机', exact: true }).fill('192.0.2.31')
    await button('保存演示配置').click(); await page.getByText('自动验证摄像头', { exact: true }).waitFor()
  })
  await check('模拟检测状态与搜索筛选', async () => {
    const row = page.locator('.patrol-camera-table .el-table__body tr').filter({ hasText: '自动验证摄像头' })
    await row.getByRole('button', { name: '模拟检测', exact: true }).click()
    await row.getByText('模拟可访问', { exact: true }).waitFor()
    await page.getByRole('textbox', { name: '搜索摄像头', exact: true }).fill('192.0.2.31')
    assert.equal(await page.locator('.patrol-camera-table .el-table__body tr').count(), 1)
    await page.getByRole('textbox', { name: '搜索摄像头', exact: true }).fill('')
  })
  await check('模板下载、有错整批禁用、有效文件确认导入', async () => {
    const downloadPromise = page.waitForEvent('download'); await button('下载模板').click()
    assert.equal((await downloadPromise).suggestedFilename(), 'classaegis-camera-template.csv')
    await page.locator('input[type="file"]').setInputFiles(`${root}/tests/fixtures/cameras-invalid.csv`)
    await page.getByText(/第 2 行：端口/).waitFor()
    assert.equal(await button('确认导入').isDisabled(), true)
    await page.getByRole('dialog').getByRole('button', { name: '取消', exact: true }).click()
    await page.locator('input[type="file"]').setInputFiles(`${root}/tests/fixtures/cameras-valid.csv`)
    await page.getByRole('dialog').getByText('导入演示,前置', { exact: true }).waitFor()
    await button('确认导入').click(); await page.locator('.patrol-camera-table').getByText('导入演示,前置', { exact: true }).waitFor()
  })
  await check('边缘与录制策略保存、恢复及容量联动', async () => {
    await tabs().getByRole('button', { name: '边缘服务', exact: true }).click()
    await page.getByRole('switch', { name: '边缘双备份', exact: true }).check()
    await button('保存边缘策略').click(); await page.getByText('模拟双备份', { exact: true }).waitFor()
    await tabs().getByRole('button', { name: '录制策略', exact: true }).click()
    await page.getByRole('spinbutton', { name: '巡视录制保留天数', exact: true }).fill('30')
    await button('保存录制策略').click()
    await tabs().getByRole('button', { name: '画面水印', exact: true }).click()
    await tabs().getByRole('button', { name: '录制策略', exact: true }).click()
    assert.equal(await page.getByRole('spinbutton', { name: '巡视录制保留天数', exact: true }).inputValue(), '30')
  })
  for (const width of [1440, 1024, 390]) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 1000 })
    for (const label of ['画面水印', '网络摄像头', '边缘服务', '录制策略']) {
      await tabs().getByRole('button', { name: label === '网络摄像头' ? /网络摄像头/ : label, exact: label !== '网络摄像头' }).click()
      await check(`${width}px ${label} 没有页面横向溢出`, async () => assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true))
      if (width === 390 || label === '网络摄像头') await page.screenshot({ path: `${root}/docs/screenshots/patrol-settings-${width}-${label}.png`, fullPage: true })
    }
    await tabs().getByRole('button', { name: /网络摄像头/ }).click(); await button('添加摄像头').click()
    await check(`${width}px 摄像头弹窗在屏幕内`, async () => {
      const box = await page.getByRole('dialog').boundingBox()
      assert.ok(box.x >= 0 && box.x + box.width <= width)
    })
    await page.getByRole('dialog').getByRole('button', { name: '取消', exact: true }).click()
  }
  await check('演示没有业务 API 请求或 JavaScript 异常', async () => { assert.deepEqual(requests, []); assert.deepEqual(errors, []) })
  await writeFile(`${root}/docs/patrol-settings-ui-browser-results.json`, JSON.stringify({ date: new Date().toISOString(), checks, errors, requests }, null, 2))
} catch (error) {
  await page.screenshot({ path: `${root}/docs/screenshots/patrol-settings-failure.png`, fullPage: true })
  throw error
} finally { await browser.close() }
