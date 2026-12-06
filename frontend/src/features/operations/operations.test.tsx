// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'

const page = (items: unknown[]) => Response.json({ items, page: 0, size: 15, total: items.length })
function setup(path: string, role: string, handler: (path: string, init?: RequestInit) => Response) {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const gym = { id: 1, slug: 'norte', role, timeZone: 'America/Bogota' }
  const request = vi.fn<typeof fetch>(async (input, init) => {
    const url = String(input)
    if (url.endsWith('/auth/gym')) return Response.json(gym)
    if (url.endsWith('/auth/gyms')) return Response.json([gym])
    if (url.endsWith('/auth/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'test-only' })
    return handler(url, init)
  })
  vi.stubGlobal('fetch', request)
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={[path]}><App /></MemoryRouter>
  </QueryClientProvider>)
  return request
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('renders the member payment history without access to manual registration', async () => {
  const calls = setup('/app/g/norte/pagos', 'MEMBER', () => page([{ id: 4, member: 'Eva', subscriptionId: 2,
    amount: 840.25, method: 'TRANSFER', receivedOn: '2026-12-05', status: 'RECEIVED' }]))
  expect(await screen.findByRole('button', { name: 'Comprobante' })).toBeTruthy()
  expect(screen.getByText(/2026-12-05.*Transferencia bancaria/)).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Registrar pago' })).toBeNull()
  expect(calls.mock.calls.some(([url]) => String(url).startsWith('/api/v1/payments/summary'))).toBe(false)
})

it('redeems a code with CSRF and the confirmed gym while keeping the member history personal', async () => {
  const code = 'x'.repeat(43)
  const calls = setup('/app/g/norte/asistencia', 'MEMBER', (url) =>
    url.endsWith('/attendance/redeem') ? Response.json({ id: 9 }) : page([]))
  fireEvent.change(await screen.findByLabelText('Código de ingreso'), { target: { value: code } })
  fireEvent.click(screen.getByRole('button', { name: 'Registrar mi ingreso' }))
  await screen.findByText('Ingreso registrado.')
  const request = calls.mock.calls.find(([url]) => String(url).endsWith('/attendance/redeem'))
  expect(new Headers(request?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
  expect(new Headers(request?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('test-only')
  expect(JSON.parse(String(request?.[1]?.body))).toEqual({ token: code })
  expect(calls.mock.calls.every(([url]) => !String(url).includes('clientId='))).toBe(true)
})

it.each(['pagos', 'asistencia'])('denies a trainer direct access to %s without a data request', async route => {
  const calls = setup('/app/g/norte/' + route, 'TRAINER', () => new Response(null, { status: 500 }))
  await screen.findByRole('alert')
  expect(calls.mock.calls.every(([url]) => String(url).includes('/auth/'))).toBe(true)
})
