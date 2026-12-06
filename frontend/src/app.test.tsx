// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from './app'
import { resetCsrf } from './api/http'

afterEach(() => {
  cleanup()
  resetCsrf()
  vi.unstubAllGlobals()
})

it('shows the branded form and reaches the gym picker after login', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const fetchMock = vi.fn<typeof fetch>()
    .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prueba' }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json([{ id: 1, slug: 'gimnasio-norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }]))
  vi.stubGlobal('fetch', fetchMock)
  render(<QueryClientProvider client={new QueryClient()}>
    <MemoryRouter initialEntries={['/app/acceso']}><App /></MemoryRouter>
  </QueryClientProvider>)

  expect(screen.getByRole('img', { name: 'RITUNEX' })).toBeTruthy()
  fireEvent.change(screen.getByLabelText('Correo electrónico'), { target: { value: 'demo@example.test' } })
  fireEvent.change(screen.getByLabelText('Contraseña'), { target: { value: 'clave-ficticia' } })
  fireEvent.click(screen.getByRole('button', { name: 'Entrar' }))
  expect(await screen.findByRole('button', { name: /gimnasio-norte/ })).toBeTruthy()
})

it('rechecks the active gym and hides the scoped view on a context conflict', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const north = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
  const south = { ...north, id: 2, slug: 'sur' }
  let checks = 0
  const fetchMock = vi.fn<typeof fetch>(async (path) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north, south])
    if (path === '/api/v1/auth/gym') return Response.json(++checks === 1 ? north : south)
    return Response.json({ detail: 'El gimnasio activo ha cambiado' }, { status: 409 })
  })
  vi.stubGlobal('fetch', fetchMock)
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={['/app/g/norte']}><App /></MemoryRouter>
  </QueryClientProvider>)

  expect(await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })).toBeTruthy()
  expect(checks).toBe(2)
  const reports = fetchMock.mock.calls.filter(([path]) => path === '/api/v1/reports/dashboard')
  expect(reports).toHaveLength(1)
  expect(new Headers(reports[0]?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
  expect(screen.queryByText('Socios activos')).toBeNull()
})


it('does not render cached management metrics for a member', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const member = { id: 1, slug: 'norte', role: 'MEMBER', timeZone: 'America/Bogota' }
  const fetchMock = vi.fn<typeof fetch>(async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([member])
    if (path === '/api/v1/auth/gym') return Response.json(member)
    if (path === '/api/v1/clients/me/dashboard') return Response.json({ nombre: 'Ada', suscripcion: null, proximas: [] })
    return Response.json({ items: [], page: 0, size: 10, total: 0 })
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient()
  client.setQueryData(['gym', 'norte', 'dashboard'], {
    sociosActivos: 123, entrenadoresActivos: 45, clases: 6,
  })
  render(<QueryClientProvider client={client}>
    <MemoryRouter initialEntries={['/app/g/norte']}><App /></MemoryRouter>
  </QueryClientProvider>)

  expect(await screen.findByRole('heading', { name: 'Hola, Ada' })).toBeTruthy()
  expect(screen.queryByText('Socios activos')).toBeNull()
  expect(fetchMock.mock.calls.map(([path]) => path)).not.toContain('/api/v1/reports/dashboard')
})


it('shows operational metrics and sends the selected period to the report API', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const gym = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
  const data = {
    fechaLocal: '2026-12-05', zonaHoraria: 'America/Bogota',
    periodo: { desde: '2026-06-05', hastaExclusivo: '2026-12-06' },
    sociosActivos: 11, entrenadoresActivos: 2, suscripcionesVigentes: 8,
    vencimientosProximos: 2, clases: 3, inscritos: 12, capacidad: 20,
    ocupacionPorcentaje: 60, importeContratadoCop: 240000,
  }
  const fetchMock = vi.fn<typeof fetch>(async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([gym])
    if (path === '/api/v1/auth/gym') return Response.json(gym)
    if (String(path).includes('/reports/growth')) return Response.json({ meses: [{ mes: '2026-12', sociosRegistrados: 9 }] })
    if (String(path).includes('/reports/plans')) return Response.json({ total: 1, items: [{ planId: 1, plan: 'Plan mensual', suscripcionesVigentes: 8 }] })
    if (String(path).includes('/reports/classes')) return Response.json({ total: 0, items: [] })
    const params = new URL(String(path), 'http://localhost').searchParams
    return Response.json(params.has('desde') ? {
      ...data, importeContratadoCop: 0,
      periodo: { desde: params.get('desde'), hastaExclusivo: params.get('hasta') },
    } : data)
  })
  vi.stubGlobal('fetch', fetchMock)
  render(<QueryClientProvider client={new QueryClient()}>
    <MemoryRouter initialEntries={['/app/g/norte']}><App /></MemoryRouter>
  </QueryClientProvider>)

  expect(await screen.findByText('Suscripciones vigentes')).toBeTruthy()
  expect(screen.getByText('60 %')).toBeTruthy()
  expect(await screen.findByText('Plan mensual')).toBeTruthy()
  const menu = screen.getByRole('button', { name: 'Menú del gimnasio' })
  expect(menu.getAttribute('aria-expanded')).toBe('false')
  fireEvent.click(menu)
  expect(menu.getAttribute('aria-expanded')).toBe('true')
  expect(screen.getByRole('link', { name: 'Seleccionar gimnasio' })).toBeTruthy()
  expect(screen.getByText('No hay clases en esta página.')).toBeTruthy()
  for (const [path, init] of fetchMock.mock.calls.filter(([url]) => String(url).includes('/reports/'))) {
    expect(new Headers(init?.headers).get('X-Fortiva-Tenant'), String(path)).toBe('norte')
  }
  fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-12-05' } })
  fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-12-05' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar' }))
  await waitFor(() => {
    const scoped = fetchMock.mock.calls.find(([path]) =>
      path === '/api/v1/reports/dashboard?desde=2026-12-05&hasta=2026-12-06',
    )
    expect(scoped).toBeDefined()
    expect(new Headers(scoped?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
  })
})

it('requests a recovery code and replaces the password with CSRF', async () => {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const fetchMock = vi.fn<typeof fetch>()
    .mockResolvedValueOnce(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'demo-csrf' }))
    .mockResolvedValueOnce(new Response(null, { status: 202 }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', fetchMock)
  render(<QueryClientProvider client={new QueryClient()}>
    <MemoryRouter initialEntries={['/app/acceso']}><App /></MemoryRouter>
  </QueryClientProvider>)
  fireEvent.click(screen.getByRole('link', { name: '¿Olvidaste tu contraseña?' }))
  fireEvent.change(screen.getByLabelText('Correo electrónico'), { target: { value: 'prueba@example.test' } })
  fireEvent.click(screen.getByRole('button', { name: 'Solicitar código' }))
  const tokenInput = await screen.findByLabelText('Código de recuperación')
  fireEvent.change(tokenInput, { target: { value: 'a'.repeat(43) } })
  fireEvent.change(screen.getByLabelText('Nueva contraseña'), { target: { value: 'Clave ficticia de prueba' } })
  fireEvent.change(screen.getByLabelText('Confirma la contraseña'), { target: { value: 'Clave ficticia de prueba' } })
  fireEvent.click(screen.getByRole('button', { name: 'Actualizar contraseña' }))
  expect(await screen.findByText('Ya puedes iniciar sesión con tu nueva contraseña.')).toBeTruthy()
  expect(fetchMock.mock.calls.map(([url]) => url)).toEqual([
    '/api/v1/auth/csrf', '/api/v1/auth/password/forgot', '/api/v1/auth/password/reset',
  ])
  expect(new Headers(fetchMock.mock.calls[2]?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('demo-csrf')
})
