import type { FieldError } from './types'

export class ApiError extends Error {
  status: number
  code: string
  fieldErrors: FieldError[]

  constructor(status: number, code: string, message: string, fieldErrors: FieldError[] = []) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
  }
}

let csrfToken = ''
let csrfHeader = 'X-XSRF-TOKEN'
let csrfPromise: Promise<void> | null = null
let unauthorizedHandler: (() => void) | null = null

export function onUnauthorized(handler: () => void) {
  unauthorizedHandler = handler
}

async function loadCsrf(): Promise<void> {
  const response = await fetch('/api/auth/csrf', { credentials: 'include' })
  if (!response.ok) {
    throw new ApiError(response.status, 'CSRF_UNAVAILABLE', '无法获取 CSRF token')
  }
  const data = (await response.json()) as { token: string; headerName: string }
  csrfToken = data.token
  csrfHeader = data.headerName || 'X-XSRF-TOKEN'
}

export async function ensureCsrf(force = false): Promise<void> {
  if (force) {
    csrfToken = ''
    csrfPromise = null
  }
  if (csrfToken) return
  csrfPromise ??= loadCsrf().finally(() => {
    csrfPromise = null
  })
  await csrfPromise
}

interface RequestOptions {
  method?: string
  body?: unknown
  signal?: AbortSignal
}

async function send(path: string, options: RequestOptions): Promise<Response> {
  const method = options.method ?? 'GET'
  const write = !['GET', 'HEAD', 'OPTIONS'].includes(method)
  if (write) await ensureCsrf()

  const headers = new Headers()
  let body: BodyInit | undefined
  if (options.body instanceof FormData) {
    body = options.body
  } else if (options.body !== undefined) {
    headers.set('Content-Type', 'application/json')
    body = JSON.stringify(options.body)
  }
  if (write) headers.set(csrfHeader, csrfToken)

  return fetch('/api' + path, {
    method,
    headers,
    body,
    credentials: 'include',
    signal: options.signal,
  })
}

async function parseError(response: Response): Promise<ApiError> {
  const contentType = response.headers.get('content-type') ?? ''
  if (contentType.includes('json')) {
    const data = (await response.json().catch(() => null)) as
      | { code?: string; detail?: string; title?: string; fieldErrors?: FieldError[] }
      | null
    return new ApiError(
      response.status,
      data?.code ?? `HTTP_${response.status}`,
      data?.detail ?? data?.title ?? `请求失败 (${response.status})`,
      data?.fieldErrors ?? [],
    )
  }
  return new ApiError(response.status, `HTTP_${response.status}`, `请求失败 (${response.status})`)
}

async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(path, options)
  if (response.status === 204) return undefined as T
  if (!response.ok) {
    const error = await parseError(response)
    if (response.status === 401) {
      csrfToken = ''
      unauthorizedHandler?.()
    }
    throw error
  }
  const contentType = response.headers.get('content-type') ?? ''
  return (contentType.includes('json') ? await response.json() : await response.text()) as T
}

export const http = {
  get<T>(path: string): Promise<T> {
    return request<T>(path)
  },
  post<T>(path: string, body?: unknown): Promise<T> {
    return request<T>(path, { method: 'POST', body })
  },
  put<T>(path: string, body?: unknown): Promise<T> {
    return request<T>(path, { method: 'PUT', body })
  },
  delete<T>(path: string): Promise<T> {
    return request<T>(path, { method: 'DELETE' })
  },
  upload<T>(path: string, form: FormData, signal?: AbortSignal): Promise<T> {
    return request<T>(path, { method: 'POST', body: form, signal })
  },
}

export function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === '') continue
    search.set(key, String(value))
  }
  const text = search.toString()
  return text ? `?${text}` : ''
}
