export const cameraCsvHeader = ['名称', '关联教室', '主机', '端口', 'RTSP地址']
export const cameraCsvTemplate = '\ufeff' + cameraCsvHeader.join(',') + '\r\n一年级 1 班 · 前置,一年级 1 班,192.0.2.21,554,rtsp://192.0.2.21/live\r\n'

export function createPatrolSettings(demoMode = false) {
  return {
    watermark: { text: '课堂画面仅供校内管理使用', identity: true, timestamp: true, ip: false, plan: false, color: '#475e73' },
    cameras: demoMode ? [
      { id: 'cam-1', name: '一年级 1 班 · 前置', roomId: 'preview-0', host: '192.0.2.21', port: 554, stream: 'rtsp://192.0.2.21/live', state: 'pending', checkedAt: null },
      { id: 'cam-2', name: '一年级 2 班 · 后置', roomId: 'preview-1', host: '192.0.2.22', port: 554, stream: 'rtsp://192.0.2.22/live', state: 'pending', checkedAt: null },
    ] : [],
    edge: { connected: demoMode, localStorage: demoMode, backup: false, retention: 30, maxQuality: '1080p', audio: false },
    recording: { source: '巡视画面', retention: 7, autoDelete: true },
  }
}

export function cameraKey(camera) {
  return `${camera.host.trim().toLowerCase()}:${Number(camera.port)}|${camera.stream.trim()}`
}

export function validateCamera(camera, rooms, existing = []) {
  if (camera.credentialRef && !/^[A-Za-z0-9_.-]{1,64}$/.test(camera.credentialRef)) return '凭据引用只能包含 1—64 位字母、数字、下划线、点或短横线'
  if (camera.angle && !['front', 'back', 'screen'].includes(camera.angle)) return '摄像头视角无效'
  if (!camera.name?.trim() || !camera.roomId || !camera.host?.trim()) return '请填写摄像头名称、地址并关联教室'
  if (camera.name.trim().length > 60) return '摄像头名称不能超过 60 个字符'
  if (!rooms.some(room => room.id === camera.roomId)) return '关联教室不存在'
  const host = camera.host.trim()
  const validHost = host.length <= 253 && host.split('.').every(label => /^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$/.test(label))
  const validIpv6 = host.includes(':') && (() => { try { return Boolean(new URL(`http://[${host}]/`).hostname) } catch { return false } })()
  if (!validHost && !validIpv6) return '请输入有效的 IP 地址或主机名'
  if (/^[\d.]+$/.test(host) && (host.split('.').length !== 4 || host.split('.').some(part => !/^\d{1,3}$/.test(part) || Number(part) > 255))) return '请输入有效的 IPv4 地址'
  if (!Number.isInteger(Number(camera.port)) || Number(camera.port) < 1 || Number(camera.port) > 65535) return '端口应为 1—65535 之间的整数'
  if (camera.stream?.trim()) {
    try {
      const url = new URL(camera.stream.trim())
      if (!['rtsp:', 'rtsps:'].includes(url.protocol) || !url.hostname) return '流地址应为有效的 rtsp:// 或 rtsps:// 地址'
      if (url.username || url.password) return '演示配置不保存流地址中的账号密码，请移除地址内的凭据'
    } catch { return '流地址应为有效的 rtsp:// 或 rtsps:// 地址' }
  }
  if (existing.some(item => (!camera.id || item.id !== camera.id) && cameraKey(item) === cameraKey(camera))) return '相同主机、端口和流地址的摄像头已存在'
  return ''
}

// CSV supports quoted commas, doubled quotes, BOM and CRLF. Line numbers refer to physical lines.
export function readCsv(source) {
  const rows = []
  let cells = [], cell = '', quoted = false, closed = false, line = 1, startLine = 1
  const finishCell = () => { cells.push(cell.trim()); cell = ''; closed = false }
  const finishRow = () => { finishCell(); if (cells.some(Boolean)) rows.push({ cells, line: startLine }); cells = []; startLine = line + 1 }
  const text = source.replace(/^\ufeff/, '')
  for (let index = 0; index < text.length; index++) {
    const char = text[index]
    if (quoted) {
      if (char === '"') {
        if (text[index + 1] === '"') { cell += '"'; index++ }
        else { quoted = false; closed = true }
      } else { cell += char; if (char === '\n') line++ }
    } else if (char === '"' && !cell && !closed) quoted = true
    else if (char === ',') finishCell()
    else if (char === '\n' || char === '\r') {
      if (char === '\r' && text[index + 1] === '\n') index++
      finishRow(); line++
    } else if (char === '"' || (closed && !/\s/.test(char))) throw new Error(`第 ${line} 行：引号格式错误`)
    else if (!closed) cell += char
  }
  if (quoted) throw new Error(`第 ${startLine} 行：引号未闭合`)
  if (cell || cells.length || closed) finishRow()
  return rows
}

export function parseCameraCsv(source, rooms, existing = []) {
  if (new TextEncoder().encode(source).byteLength > 1024 * 1024) return { rows: [], errors: ['CSV 文件不能超过 1 MB'] }
  let records
  try { records = readCsv(source) } catch (error) { return { rows: [], errors: [error.message] } }
  if (!records.length || records[0].cells.length !== cameraCsvHeader.length || !cameraCsvHeader.every((label, index) => records[0].cells[index] === label)) return { rows: [], errors: ['标题行应为：' + cameraCsvHeader.join(',')] }
  if (records.length < 2) return { rows: [], errors: ['文件至少需要一条摄像头记录'] }
  if (records.length > 501) return { rows: [], errors: ['每次最多导入 500 条记录'] }
  const rows = [], errors = []
  for (const record of records.slice(1)) {
    const [name, roomName, host, port, stream] = record.cells
    const matches = rooms.filter(room => (room.name || room.sn) === roomName)
    const camera = { name, roomId: matches.length === 1 ? matches[0].id : '', host, port: Number(port), stream }
    const error = record.cells.length !== 5 ? '应包含五列，请检查逗号与引号'
      : matches.length !== 1 ? '教室不存在或有重名，请核对教室名称'
        : validateCamera(camera, rooms, [...existing, ...rows])
    if (error) errors.push(`第 ${record.line} 行：${error}`)
    else rows.push(camera)
  }
  return { rows, errors }
}
