export function parseTimestamp(value) {
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value
  if (typeof value === 'number' || (typeof value === 'string' && /^\d+(\.\d+)?$/.test(value.trim()))) {
    const numeric = Number(value)
    const milliseconds = numeric > 0 && numeric < 1e12 ? numeric * 1000 : numeric
    const date = new Date(milliseconds)
    return Number.isNaN(date.getTime()) ? null : date
  }
  if (typeof value !== 'string' || !value.trim()) return null
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? null : date
}

export function formatTimestamp(value, emptyText = '暂无') {
  if (value === null || value === undefined || value === '') return emptyText
  const date = parseTimestamp(value)
  return date ? date.toLocaleString('zh-CN', { hour12: false }) : String(value)
}

export function formatRelativeTime(value) {
  if (value === null || value === undefined || value === '') return '暂无心跳'
  const date = parseTimestamp(value)
  if (!date) return '时间未知'
  const seconds = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000))
  if (seconds < 60) return `${seconds} 秒前`
  if (seconds < 3600) return `${Math.floor(seconds / 60)} 分钟前`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} 小时前`
  return `${Math.floor(seconds / 86400)} 天前`
}
