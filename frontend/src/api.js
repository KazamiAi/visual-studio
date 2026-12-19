export async function api(path, { method = 'GET', body, signal } = {}) {
  const headers = { 'X-Starport': 'studio' }
  if (body && !(body instanceof FormData)) headers['Content-Type'] = 'application/json'
  const response = await fetch('/api' + path, {
    method, headers, signal,
    body: body instanceof FormData ? body : body == null ? undefined : JSON.stringify(body),
  })
  if (!response.ok) {
    let detail
    try { detail = (await response.json()).detail } catch { /* non-JSON gateway response */ }
    throw new Error(detail || '请求失败（' + response.status + '）。')
  }
  if (response.headers.get('content-type')?.includes('audio/wav')) return response.blob()
  return response.headers.get('content-type')?.includes('json') ? response.json() : response.text()
}

export function send(path, body, method = 'POST') { return api(path, { method, body }) }

export function upload(path, file, name = file.name) {
  const data = new FormData()
  data.append('file', file, name)
  return send(path, data)
}

export function assetUrl(id) {
  return id ? '/api/assets/' + encodeURIComponent(id) : ''
}
