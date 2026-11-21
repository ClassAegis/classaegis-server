import { onActivated, onDeactivated, onBeforeUnmount, ref } from 'vue'
import { normalize } from '../../utils/campus.js'
import { demoGet } from './fixtures.js'

export function campusGet(props, path) {
  return props.demoMode ? Promise.resolve(demoGet(path)) : props.api(`/api/v1${path}`).then(normalize)
}
// KeepAlive 页面离开后停止轮询，重新进入再读取事实；失败时保留旧数据并显示错误。
export function useCampusLoader(load) {
  const loading = ref(false), error = ref(''), updatedAt = ref(null)
  let timer, disposed = false
  async function refresh() {
    if (loading.value || disposed) return
    loading.value = true
    try { await load(); error.value = ''; updatedAt.value = Date.now() }
    catch (reason) { error.value = reason.message || '加载失败' }
    finally { loading.value = false }
  }
  onActivated(() => { disposed = false; refresh(); timer = setInterval(refresh, 30000) })
  onDeactivated(() => { disposed = true; clearInterval(timer) })
  onBeforeUnmount(() => { disposed = true; clearInterval(timer) })
  return { loading, error, updatedAt, refresh }
}
