import { computed, onActivated, onDeactivated, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { normalize } from '../../utils/campus.js'

export function useOperations(props, load) {
  const loading = ref(false), busy = ref(false), error = ref(''), updatedAt = ref(null)
  const writable = computed(() => props.canWrite && (!props.demoMode || Boolean(props.demoRequest)))
  let timer, active = true
  async function request(path, method = 'GET', body) {
    if (props.demoMode) {
      if (props.demoRequest) return props.demoRequest(path, method, body)
      throw new Error('此入口展示页面结构；请登录校内服务使用真实数据')
    }
    return normalize(await props.api(`/api/v1/ops${path}`, { method, ...(body === undefined ? {} : { body: JSON.stringify(body) }) }))
  }
  async function refresh() {
    if (!active || loading.value || (props.demoMode && !props.demoRequest)) return
    loading.value = true
    try { await load(); error.value = ''; updatedAt.value = Date.now() }
    catch (e) { error.value = e.message }
    finally { loading.value = false }
  }
  async function mutate(action, success = '已保存') {
    if (!writable.value || busy.value) return false
    busy.value = true
    try { await action(); error.value = ''; ElMessage.success(props.demoMode ? '演示操作已保存，仅限本次会话' : success); await refresh(); return true }
    catch (e) { error.value = e.message; ElMessage.error(e.message); return false }
    finally { busy.value = false }
  }
  onActivated(() => { active = true; refresh(); clearInterval(timer); timer = setInterval(refresh, 30000) })
  onDeactivated(() => { active = false; clearInterval(timer) })
  onBeforeUnmount(() => { active = false; clearInterval(timer) })
  return { request, refresh, mutate, loading, busy, error, updatedAt, writable }
}
export function saveDownload(name, content, type = 'text/csv;charset=utf-8') {
  const url = URL.createObjectURL(new Blob([content], { type })), link = document.createElement('a')
  link.href = url; link.download = name; link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
}
export const csvValue = value => '"' + String(value ?? '').replaceAll('"', '""') + '"'
export const bytesLabel = value => value == null ? '—' : Number(value) >= 1073741824 ? `${(value / 1073741824).toFixed(1)} GB` : Number(value) >= 1048576 ? `${(value / 1048576).toFixed(1)} MB` : Number(value) >= 1024 ? `${(value / 1024).toFixed(1)} KB` : `${Number(value)} B`
export function formatInZone(value, zone = 'Asia/Shanghai') { if (value == null) return '—'; try { return new Date(Number(value)).toLocaleString('zh-CN', { timeZone: zone, hour12: false }) } catch { return '时间无效' } }
export const stateLabel = value => ({ OPEN: '待处理', ACKNOWLEDGED: '已确认', RESOLVED: '已恢复', COMPLETED: '已完成', QUEUED: '排队中', RUNNING: '执行中', FAILED: '失败', CREATED: '已创建指令', SKIPPED: '已跳过', EXPIRED: '已过保留期', AUTO: '自动', MANUAL: '手动' }[value] || value || '—')
