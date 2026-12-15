type Method = 'GET' | 'POST' | 'PUT' | 'DELETE'

interface RequestOptions {
  method?: Method
  body?: unknown
  signal?: AbortSignal
}

interface CsrfToken {
  headerName: string
  token: string
}

export class ApiError extends Error {
  constructor(readonly status: number, readonly problem?: { detail?: string; code?: string }) {
    super(problem?.detail ?? `HTTP ${status}`)
    this.name = 'ApiError'
  }
}

let csrf: CsrfToken | undefined
let csrfGeneration = 0

export function resetCsrf() {
  csrf = undefined
  csrfGeneration += 1
}

async function fetchResponse(path: string, init: RequestInit) {
  const response = await fetch(`/api/v1${path}`, { ...init, credentials: 'same-origin', cache: 'no-store' })
  if (!response.ok) {
    const problem = response.headers.get('content-type')?.includes('json')
      ? await response.json().catch(() => undefined)
      : undefined
    throw new ApiError(response.status, problem)
  }
  return response
}

async function csrfToken() {
  if (csrf) return csrf
  const generation = csrfGeneration
  const response = await fetchResponse('/auth/csrf', { headers: { Accept: 'application/json' } })
  const token: CsrfToken = await response.json()
  if (generation !== csrfGeneration) throw new DOMException('Session changed', 'AbortError')
  csrf = token
  return token
}

async function request<T>(path: string, options: RequestOptions, tenant?: string): Promise<T> {
  const { method = 'GET', body, signal } = options
  const headers = new Headers({ Accept: 'application/json' })
  if (tenant !== undefined) headers.set('X-Fortiva-Tenant', tenant)
  if (method !== 'GET') {
    const token = await csrfToken()
    headers.set(token.headerName, token.token)
  }
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  const response = await fetchResponse(path, { method, headers, signal, body: JSON.stringify(body) })
  return response.status === 204 || response.headers.get('content-length') === '0' || ([201, 202].includes(response.status) && !response.headers.get('content-type'))
    ? undefined as T
    : response.json()
}

type AuthPath = '/auth/login' | '/auth/logout' | '/auth/gyms' | '/auth/gym'
  | '/auth/platform-mfa'
  | '/auth/password/forgot' | '/auth/password/reset' | '/auth/invitations/accept'
type TenantPath =
  | '/workout-sessions' | `/workout-sessions/${string}`
  | '/auth/invitations' | '/personal-workouts' | `/personal-workouts/${string}`
  | `/clients?${string}`
  | `/trainers?${string}`
  | `/classes?${string}`
  | `/subscriptions?${string}`
  | `/plans?${string}`
  | `/workouts?${string}`
  | `/nutrition?${string}`
  | `/${'payments' | 'attendance'}?${string}`
  | `/${'payments' | 'attendance'}/${string}`
  | '/payments' | '/attendance'
  | `/${'clients' | 'trainers' | 'classes' | 'plans' | 'subscriptions' | 'workouts' | 'nutrition' | 'progress' | 'reports'}`
  | `/${'clients' | 'trainers' | 'classes' | 'plans' | 'subscriptions' | 'workouts' | 'nutrition' | 'progress' | 'reports'}/${string}`

export function globalRequest<T>(path: AuthPath, options: RequestOptions = {}) {
  return request<T>(path, options)
}

export function platformRequest<T>(path: `/${string}`, options: RequestOptions = {}) {
  return request<T>(`/platform${path}`, options)
}

export function tenantRequest<T>(tenant: string, path: TenantPath, options: RequestOptions = {}) {
  if (!tenant.trim()) throw new Error('Se requiere un gimnasio confirmado')
  return request<T>(path, options, tenant)
}

export async function tenantCsv(tenant: string, path: `/reports/export?${string}`, signal: AbortSignal) {
  return tenantFile(tenant, path, 'text/csv', signal)
}

export async function tenantFile(tenant: string, path: TenantPath, format: 'text/csv' | 'text/plain', signal: AbortSignal) {
  if (!tenant.trim()) throw new Error('Se requiere un gimnasio confirmado')
  const response = await fetchResponse(path, { signal, headers: { Accept: format, 'X-Fortiva-Tenant': tenant } })
  if (!response.headers.get('content-type')?.startsWith(format)) throw new Error('Formato de archivo inesperado')
  return response.blob()
}
