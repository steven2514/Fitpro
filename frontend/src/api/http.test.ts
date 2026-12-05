import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { activeGym, login } from './auth'
import { ApiError, globalRequest, resetCsrf, tenantRequest } from './http'

const fetchMock = vi.fn<typeof fetch>()
const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), {
  status, headers: { 'Content-Type': 'application/json' },
})
const token = (value: string) => json({ headerName: 'X-CSRF-TOKEN', token: value })

beforeEach(() => {
  resetCsrf()
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})
afterEach(() => vi.unstubAllGlobals())

describe('client contract', () => {
  it('sends cookies and the expected gym for a scoped read', async () => {
    fetchMock.mockResolvedValueOnce(json({ clases: 2 }))
    await expect(tenantRequest('norte', '/reports/dashboard')).resolves.toEqual({ clases: 2 })
    const call = fetchMock.mock.calls[0]
    expect(call?.[0]).toBe('/api/v1/reports/dashboard')
    expect(call?.[1]?.credentials).toBe('same-origin')
    expect(new Headers(call?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
    expect(() => tenantRequest('', '/reports/dashboard')).toThrow()
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('refreshes CSRF after login and keeps global selection unscoped', async () => {
    fetchMock.mockResolvedValueOnce(token('antes')).mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(token('después')).mockResolvedValueOnce(json({ slug: 'norte' }))
    await login('persona@example.test', 'clave-ficticia')
    await globalRequest('/auth/gym', { method: 'POST', body: { slug: 'norte' } })
    const headers = fetchMock.mock.calls.map(([, init]) => new Headers(init?.headers))
    expect(headers[1]?.get('X-CSRF-TOKEN')).toBe('antes')
    expect(headers[3]?.get('X-CSRF-TOKEN')).toBe('después')
    expect(headers[3]?.get('X-Fortiva-Tenant')).toBeNull()
  })

  it('surfaces a write conflict and reconciles without resending the write', async () => {
    fetchMock.mockResolvedValueOnce(token('prueba'))
      .mockResolvedValueOnce(json({ detail: 'El gimnasio activo ha cambiado' }, 409))
      .mockResolvedValueOnce(json({ slug: 'sur' }))
    await expect(tenantRequest('norte', '/classes', { method: 'POST', body: { nombre: 'Clase ficticia' } }))
      .rejects.toMatchObject({ status: 409, name: 'ApiError' } satisfies Partial<ApiError>)
    await expect(activeGym()).resolves.toEqual({ slug: 'sur' })
    expect(fetchMock.mock.calls.map(([path]) => path)).toEqual([
      '/api/v1/auth/csrf', '/api/v1/classes', '/api/v1/auth/gym',
    ])
  })
})
