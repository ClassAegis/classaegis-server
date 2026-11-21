import { createRequire } from 'node:module'
import { mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'
const require = createRequire(import.meta.url)
const { chromium } = require(process.env.CAMPUS_PLAYWRIGHT || 'playwright')
const root = fileURLToPath(new URL('../', import.meta.url)), artifacts = `${root}/docs/screenshots`
await mkdir(artifacts, { recursive: true })
const browser = await chromium.launch({ executablePath: process.env.CAMPUS_BROWSER_PATH || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const checks = [], errors = [], requests = []
page.on('pageerror', error => errors.push(error.message))
page.on('request', request => { if (request.url().includes('/api/')) requests.push(request.method()) })
const base = process.env.CAMPUS_BASE_URL || 'http://127.0.0.1:1423'
const button = name => page.getByRole('button', { name, exact: true })
const dialog = () => page.getByRole('dialog').last()
async function check(name, run) { await run(); checks.push({ name, pass: true }); console.log(`PASS ${name}`) }
async function choice(name, text) { await page.getByRole('combobox', { name, exact: true }).locator('xpath=ancestor::div[contains(@class,"el-select__wrapper")]').click(); await page.getByRole('option', { name: text, exact: true }).click() }
async function close() { await page.waitForTimeout(350); await dialog().getByRole('button', { name: 'Close this dialog', exact: true }).click({ force: true }); await page.waitForTimeout(350) }
async function shot(name) { await page.screenshot({ path: `${artifacts}/${name}.png`, fullPage: true, animations: 'disabled' }) }
try {
  await page.goto(`${base}/?demo=1#patrol`)
  await page.locator('.patrol-tile').first().waitFor()
  await check('五个巡视页签，默认九画面且计划不混入列表', async () => {
    assert.equal(await page.locator('.patrol-tabs button').count(), 5)
    assert.equal(await page.locator('.patrol-tile').count(), 9)
    assert.equal(await page.locator('.patrol-plans').isVisible(), false)
  })
  await shot('patrol-v2-desktop')
  await check('并发二十画面、清晰度标签和分页', async () => {
    await choice('并发画面数', '20 画面'); assert.equal(await page.locator('.patrol-tile').count(), 20)
    await choice('巡视清晰度', '1080p'); await page.getByText('1080p · 示意画面，不改变真实码流', { exact: true }).waitFor()
    await page.getByRole('button', { name: 'Go to next page' }).click(); assert.equal(await page.locator('.patrol-tile').count(), 4)
    await choice('并发画面数', '9 画面')
  })
  await check('分组、搜索与空结果', async () => {
    await page.getByRole('complementary', { name: '教室分组' }).getByRole('button', { name: '二年级' }).click()
    await page.getByRole('textbox', { name: '搜索教室或设备' }).fill('CLASS-024'); assert.equal(await page.locator('.patrol-tile').count(), 1)
    await page.getByRole('textbox', { name: '搜索教室或设备' }).fill('不存在'); await page.getByText('没有匹配的教室或设备', { exact: true }).waitFor()
    await page.getByRole('textbox', { name: '搜索教室或设备' }).fill(''); await page.getByRole('complementary', { name: '教室分组' }).getByRole('button', { name: '全部教室' }).click()
  })
  await check('轮巡自动翻页并可停止', async () => {
    await button('轮巡').click(); await page.getByRole('button', { name: '巡视一年级 10 班', exact: true }).waitFor({ timeout: 15000 }); await button('停止轮巡').click()
    await page.getByRole('button', { name: 'Go to previous page' }).click()
  })
  await check('教室多视角切换与监听模拟', async () => {
    await button('巡视一年级 1 班').click(); await dialog().getByRole('button', { name: '前置摄像头', exact: true }).click()
    assert.equal(await dialog().getByRole('button', { name: '前置摄像头', exact: true }).getAttribute('aria-pressed'), 'true')
    await dialog().getByRole('button', { name: '切换监听声音' }).click(); await page.getByText('监听音量（演示）', { exact: true }).waitFor()
  })
  await shot('patrol-v2-room')
  await check('备注、跑马灯消息和教学评价进入记录', async () => {
    for (const [action, text] of [['巡视备注', '浏览器验证：课堂讨论积极'], ['发布消息', '请保持安静'], ['教学评价', '浏览器验证：教学目标清晰']]) {
      await button(action).click(); await dialog().getByPlaceholder('请输入内容').fill(text)
      if (action === '发布消息') await page.getByRole('radio', { name: '跑马灯', exact: true }).locator('..').click()
      await button('保存演示记录').click(); await page.locator('.inspection-recent').getByText(text, { exact: true }).waitFor()
    }
  })
  await check('截图下载为标明示意的SVG', async () => {
    const download = page.waitForEvent('download'); await button('巡视截图').click(); assert.match((await download).suggestedFilename(), /classaegis-demo.*svg/)
    await page.locator('.inspection-recent').getByText('巡视截图', { exact: true }).waitFor()
  })
  await check('录制、喊话、锁屏与鼠标模拟', async () => {
    await button('巡视录制').click(); await button('结束录制').click()
    await button('远程喊话').click(); await button('结束喊话').click()
    await button('锁屏').click(); await page.locator('.inspection-picture').getByText('已模拟锁屏', { exact: true }).waitFor(); await button('模拟解锁').click()
    await button('远程控制').click(); await page.locator('.inspection-picture').click({ position: { x: 100, y: 100 } }); assert.equal(await page.locator('.inspection-pointer').count(), 1)
    await button('结束巡视').click()
  })
  await check('离线教室操作禁止', async () => { await button('巡视一年级 4 班').click(); assert.equal(await button('巡视截图').isDisabled(), true); assert.equal(await button('发布消息').isDisabled(), true); await button('结束巡视').click() })
  await check('记录筛选、详情和批量导出', async () => {
    await page.locator('.patrol-tabs').getByRole('button', { name: /巡视记录/ }).click()
    await page.getByRole('textbox', { name: '搜索巡视记录' }).fill('浏览器验证：教学目标清晰')
    assert.equal(await page.locator('.patrol-records .el-table__body tr').count(), 1)
    await button('详情').click(); await page.getByRole('dialog').getByText('4 / 5', { exact: true }).waitFor(); await close()
    await page.locator('.patrol-records .el-table__body .el-checkbox').first().click()
    const download = page.waitForEvent('download'); await page.getByRole('button', { name: /导出所选/ }).click(); assert.match((await download).suggestedFilename(), /records.json/)
    await page.getByRole('textbox', { name: '搜索巡视记录' }).fill('')
  })
  await shot('patrol-v2-records')
  await check('巡视日志包含进入、操作与结束轨迹', async () => { await button('巡视日志').click(); await page.getByRole('textbox', { name: '搜索巡视记录' }).fill('进入教室巡视演示'); await page.getByText('进入教室巡视演示', { exact: true }).first().waitFor() })
  await check('点播科目、授课人和下节课联动', async () => {
    await button('点播巡视').click(); await choice('点播科目', '语文'); await choice('点播授课人', '陈老师'); assert.equal(await page.locator('.patrol-tile').count(), 6)
    await page.getByRole('radio', { name: '下节课', exact: true }).locator('..').click()
    assert.equal(await page.locator('.patrol-tile-caption').first().innerText().then(t => t.includes('语文 · 陈老师')), true)
  })
  await shot('patrol-v2-lesson')
  await check('水印编辑、预览和应用', async () => {
    await page.locator('.patrol-heading-tools').getByRole('button', { name: '巡视设置', exact: true }).click()
    await page.getByRole('textbox', { name: '自定义水印文本', exact: true }).fill('校内专用测试水印')
    await page.locator('.patrol-setting-preview .patrol-scene').getByText(/校内专用测试水印/).first().waitFor(); await button('应用水印').click()
    await page.locator('.side-nav').getByRole('button', { name: '设备巡视', exact: true }).click()
    await page.locator('.patrol-tile .patrol-scene:not(.is-offline)').first().getByText(/校内专用测试水印/).first().waitFor()
  })
  await check('摄像头表单校验与教室关联', async () => {
    await button('关联网络摄像头').click(); await button('添加摄像头').click(); await button('保存演示配置').click(); await page.getByText('请填写摄像头名称、地址并关联教室', { exact: true }).waitFor()
    await dialog().getByRole('textbox', { name: '摄像头名称', exact: true }).fill('验证摄像头'); await dialog().getByRole('textbox', { name: '摄像头主机', exact: true }).fill('192.0.2.30')
    await choice('关联摄像头教室', '一年级 2 班'); await button('保存演示配置').click(); await page.getByText('验证摄像头', { exact: true }).waitFor()
    await page.locator('.side-nav').getByRole('button', { name: '设备巡视', exact: true }).click()
  })
  await check('巡视计划校验、创建、编辑、启停与切页保留', async () => {
    await button('自动巡视计划').click(); await button('新建巡视计划').click(); await button('保存演示计划').click(); await page.getByText('请输入计划名称', { exact: true }).waitFor()
    await dialog().getByPlaceholder('例如：课堂常态巡视').fill('浏览器验证计划'); await choice('计划巡视教室', '一年级 1 班'); await dialog().getByRole('heading').click(); await button('保存演示计划').click()
    const row = page.locator('.patrol-plans .el-table__body tr').filter({ hasText: '浏览器验证计划' }); await row.waitFor(); await row.getByRole('button', { name: '编辑', exact: true }).click()
    await dialog().getByPlaceholder('例如：课堂常态巡视').fill('编辑后的计划'); await button('保存演示计划').click()
    await page.getByRole('switch', { name: '启停编辑后的计划', exact: true }).locator('..').click(); await page.getByText('已模拟启用', { exact: true }).waitFor()
    await button('点播巡视').click(); await button('自动巡视计划').click(); await page.getByText('编辑后的计划', { exact: true }).waitFor()
  })
  await shot('patrol-v2-plans')
  for (const width of [390, 1024, 1440]) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 1000 })
    for (const [key, name] of [['live', '设备巡视'], ['lesson', '点播巡视'], ['records', '巡视记录'], ['logs', '巡视日志'], ['plans', '自动巡视计划']]) {
      await page.goto(`${base}/?demo=1#patrol`); await page.reload(); await page.locator('.patrol-tabs').getByRole('button', { name: key === 'records' ? /巡视记录/ : name, exact: key !== 'records' }).click()
      await check(`${width}px ${name} 无页面横向溢出`, async () => assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true))
      if (width === 390 && key === 'live') await shot('patrol-v2-mobile')
    }
    await page.locator('.patrol-tabs').getByRole('button', { name: '设备巡视', exact: true }).click(); await button('巡视一年级 1 班').click()
    await check(`${width}px 教室弹窗与视角操作不超出屏幕`, async () => { const b = await dialog().boundingBox(); assert.ok(b.x >= 0 && b.x + b.width <= width); assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true) })
    if (width === 390) await shot('patrol-v2-mobile-room')
    await button('结束巡视').click()
  }
  await check('演示没有请求业务API', async () => assert.deepEqual(requests, []))
  await check('浏览器没有JavaScript异常', async () => assert.deepEqual(errors, []))
  await writeFile(`${root}/docs/patrol-ui-browser-results.json`, JSON.stringify({ date: new Date().toISOString(), browser: 'actual Edge headless', checks, errors, limits: ['仅前端交互演示；未验证真实媒体、设备控制或计划调度'] }, null, 2))
} catch (error) { await shot('patrol-v2-failure'); throw error }
finally { await browser.close() }
