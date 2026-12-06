// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'

const gym = { id: 9, name: 'Gimnasio de prueba', slug: 'prueba', zone: 'America/Bogota', status: 'ACTIVE' }
const page = (items: unknown[]) => Response.json({ items, page: 0, size: 15, total: items.length })
function mount(allowed: boolean) {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  let suspended = false
  const mock = vi.fn<typeof fetch>(async (input, init) => {
    const url = String(input)
    if (url.endsWith('/auth/gyms')) return Response.json([])
    if (url.endsWith('/auth/platform-mfa')) return Response.json({ administrator: allowed, configured: allowed, verified: allowed })
    if (url.endsWith('/auth/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'local-test' })
    if (!allowed) return new Response(null, { status: 403 })
    if (url.endsWith('/dashboard')) return Response.json({ registered: 9, active: 7, suspended: 2, linkedUsers: 18 })
    if (url.includes('/gyms?')) return page([gym])
    if (url.endsWith('/gyms/9')) return Response.json({ ...gym, status: suspended ? 'SUSPENDED' : 'ACTIVE' })
    if (url.includes('/memberships?')) return page([])
    if (url.endsWith('/gyms/9/status') && init?.method === 'PUT') {
      suspended = true
      return Response.json({ ...gym, status: 'SUSPENDED' })
    }
    if (url.includes('/audit?')) return page([{ id: 4, actorId: 3, gymId: 9, action: 'GYM_STATUS',
      before: 'ACTIVE', after: 'SUSPENDED', createdUtc: '2026-12-06T13:00:00' }])
    return new Response(null, { status: 404 })
  })
  vi.stubGlobal('fetch', mock)
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={['/app/plataforma']}><App /></MemoryRouter>
  </QueryClientProvider>)
  return mock
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('blocks accounts without a platform role before loading administrative data', async () => {
  const calls = mount(false)
  await screen.findByText(/no tiene acceso a la administración global/)
  expect(calls.mock.calls.map(([url]) => String(url)).filter(url => url.includes('/platform/'))).toEqual([])
})

it('requires confirmation, sends CSRF without a tenant header and displays the audit log', async () => {
  const calls = mount(true)
  expect(within(await screen.findByLabelText('Indicadores globales')).getByText('18')).toBeTruthy()
  fireEvent.click(await screen.findByRole('button', { name: 'Gestionar' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Suspender gimnasio' }))
  expect(calls.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(false)
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByRole('button', { name: 'Activar gimnasio' })
  const result = calls.mock.calls.find(([, init]) => init?.method === 'PUT')
  expect(new Headers(result?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('local-test')
  expect(new Headers(result?.[1]?.headers).has('X-Fortiva-Tenant')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Auditoría' }))
  await screen.findByText('Estado del gimnasio')
})
