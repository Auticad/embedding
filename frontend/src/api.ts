export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

function xsrf(): string {
  const m = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]+)/)
  return m ? decodeURIComponent(m[1]) : ''
}

async function errorOf(res: Response): Promise<ApiError> {
  let message = `Errore ${res.status}`
  try {
    const body = await res.json()
    if (body && typeof body.message === 'string') message = body.message
  } catch {
    /* corpo non JSON */
  }
  return new ApiError(res.status, message)
}

function headers(method: string, json: boolean): Record<string, string> {
  const h: Record<string, string> = {}
  if (json) h['Content-Type'] = 'application/json'
  if (method !== 'GET') h['X-XSRF-TOKEN'] = xsrf()
  return h
}

export async function api<T>(path: string, init: { method?: string; body?: unknown; form?: FormData } = {}): Promise<T> {
  const method = init.method ?? (init.body || init.form ? 'POST' : 'GET')
  const res = await fetch(path, {
    method,
    credentials: 'same-origin',
    headers: headers(method, init.body !== undefined),
    body: init.form ?? (init.body !== undefined ? JSON.stringify(init.body) : undefined),
  })
  if (!res.ok) {
    if (res.status === 401) window.dispatchEvent(new Event('auth:expired'))
    throw await errorOf(res)
  }
  if (res.status === 204 || res.status === 202) {
    const text = await res.text()
    return (text ? JSON.parse(text) : undefined) as T
  }
  return (await res.json()) as T
}

/** Il primo GET fa emettere al server il cookie XSRF-TOKEN, necessario per le richieste di scrittura. */
export async function primeCsrf(): Promise<void> {
  await fetch('/api/auth/me', { credentials: 'same-origin' }).catch(() => undefined)
}

export async function login(username: string, password: string): Promise<void> {
  await primeCsrf()
  const res = await fetch('/api/auth/login', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded', 'X-XSRF-TOKEN': xsrf() },
    body: new URLSearchParams({ username, password }),
  })
  if (!res.ok) {
    if (res.status === 429) throw new ApiError(429, 'Troppi tentativi: riprova tra qualche minuto')
    throw new ApiError(res.status, 'Credenziali non valide')
  }
}

export async function logout(): Promise<void> {
  await fetch('/api/auth/logout', { method: 'POST', credentials: 'same-origin', headers: { 'X-XSRF-TOKEN': xsrf() } })
}

export interface SseEvent {
  event: string
  data: string
}

/**
 * Lettura di uno stream SSE con fetch. EventSource non e' usabile per la chat (richiede POST) e non permette
 * di controllare gli header; con la sessione a cookie fetch funziona per entrambi i casi.
 */
export async function* sse(path: string, init: { method?: string; body?: unknown; signal?: AbortSignal } = {}): AsyncGenerator<SseEvent> {
  const method = init.method ?? (init.body !== undefined ? 'POST' : 'GET')
  const res = await fetch(path, {
    method,
    credentials: 'same-origin',
    headers: { ...headers(method, init.body !== undefined), Accept: 'text/event-stream' },
    body: init.body !== undefined ? JSON.stringify(init.body) : undefined,
    signal: init.signal,
  })
  if (!res.ok) {
    if (res.status === 401) window.dispatchEvent(new Event('auth:expired'))
    throw await errorOf(res)
  }
  if (!res.body) return
  const reader = res.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let event = 'message'
  let data: string[] = []
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let nl: number
    while ((nl = buffer.indexOf('\n')) >= 0) {
      const line = buffer.slice(0, nl).replace(/\r$/, '')
      buffer = buffer.slice(nl + 1)
      if (line === '') {
        if (data.length) yield { event, data: data.join('\n') }
        event = 'message'
        data = []
      } else if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        data.push(line.slice(5).replace(/^ /, ''))
      }
    }
  }
  if (data.length) yield { event, data: data.join('\n') }
}

export function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}
