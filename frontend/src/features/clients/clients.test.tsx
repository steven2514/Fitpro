// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'
import type { Client } from './api'

const north = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur', role: 'GYM_ADMIN' }
const fixture: Client = {
  id: 17, nombre: 'Ana', apellido: 'Prueba', email: 'ana@example.test', fechaRegistro: '2026-12-05',
  estadoMembresia: 'ACTIVE', documento: null, telefono: null, direccion: null,
}
const page = (items: unknown[], total = items.length, index = 0) => Response.json({ items, total, page: index, size: 10 })

function setup(route: string, requests: typeof fetch) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const fetchMock = vi.fn(requests)
  vi.stubGlobal('fetch', fetchMock)
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={query}>
    <MemoryRouter initialEntries={[route]}><App /></MemoryRouter>
  </QueryClientProvider>)
  return { fetchMock, query }
}

afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('keeps client search, membership filter and pagination on the server', async () => {
  const { fetchMock } = setup('/app/g/norte/clientes', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    const params = new URL(String(path), 'http://localhost').searchParams
    return page(params.get('page') === '1' ? [] : [fixture], 12, Number(params.get('page')))
  })
  expect(await screen.findByText('Ana Prueba')).toBeTruthy()
  fireEvent.change(screen.getByLabelText('Buscar socio'), { target: { value: 'ana' } })
  fireEvent.change(screen.getByLabelText('Membresía'), { target: { value: 'ACTIVE' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByText('Ana Prueba')
  fireEvent.click(screen.getByRole('button', { name: 'Siguiente' }))
  expect(await screen.findByText('No hay socios en esta página.')).toBeTruthy()
  const call = fetchMock.mock.calls.find(([url]) => String(url).includes('q=ana&page=1&size=10&estadoMembresia=ACTIVE'))
  expect(new Headers(call?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
})

it('registers, edits and confirms deletion, invalidating the dashboard for the current gym', async () => {
  let row = fixture
  const { fetchMock, query } = setup('/app/g/norte/clientes/nuevo', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    if (String(path).includes('/subscriptions?')) return page([{ id: 5, plan: 'Plan Norte', fechaInicio: '2026-12-01', fechaFin: '2026-12-31' }])
    if (init?.method === 'POST') return Response.json(row, { status: 201 })
    if (init?.method === 'PUT') { row = { ...row, nombre: 'Ana María' }; return Response.json(row) }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 })
    if (String(path).includes('/clients?')) return page([])
    return Response.json(row)
  })
  const northDashboard = ['gym', 'norte', 'dashboard']
  const southDashboard = ['gym', 'sur', 'dashboard']
  query.setQueryData(northDashboard, { sociosActivos: 2 })
  query.setQueryData(southDashboard, { sociosActivos: 4 })
  fireEvent.change(await screen.findByLabelText('Correo electrónico'), { target: { value: 'ana@example.test' } })
  fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: '   ' } })
  fireEvent.change(screen.getByLabelText('Apellido'), { target: { value: 'Prueba' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  expect(await screen.findByText('Escribe el nombre y el apellido.')).toBeTruthy()
  fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: 'Ana' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  expect(await screen.findByText('Perfil registrado.')).toBeTruthy()
  expect(await screen.findByText('Plan Norte')).toBeTruthy()
  expect(fetchMock.mock.calls.some(([path]) => String(path).includes('clienteId=17&vigente=true'))).toBe(true)
  fireEvent.click(screen.getByRole('link', { name: 'Editar perfil' }))
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Ana María' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  expect(await screen.findByText('Perfil actualizado.')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar perfil' }))
  const confirmation = screen.getByRole('alertdialog')
  fireEvent.click(within(confirmation).getByRole('button', { name: 'Cancelar' }))
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar perfil' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar eliminación' }))
  expect(await screen.findByText('Perfil eliminado.')).toBeTruthy()
  expect(query.getQueryState(northDashboard)?.isInvalidated).toBe(true)
  expect(query.getQueryState(southDashboard)?.isInvalidated).toBe(false)
  expect(fetchMock.mock.calls.filter(([, init]) => ['POST', 'PUT', 'DELETE'].includes(init?.method ?? '')).map(([, init]) =>
    [new Headers(init?.headers).get('X-Fortiva-Tenant'), new Headers(init?.headers).get('X-CSRF-TOKEN')],
  )).toEqual([['norte', 'csrf-demo'], ['norte', 'csrf-demo'], ['norte', 'csrf-demo']])
})

it('rejects a direct management link for a member without requesting private profiles', async () => {
  const member = { ...north, role: 'MEMBER' }
  const { fetchMock } = setup('/app/g/norte/clientes/17', async path =>
    Response.json(path === '/api/v1/auth/gyms' ? [member] : member))
  expect(await screen.findByText('Tu rol no permite gestionar socios.')).toBeTruthy()
  expect(fetchMock.mock.calls.some(([path]) => String(path).includes('/clients'))).toBe(false)
})

it('does not replay an invitation after the active gym changes', async () => {
  let active = north
  const { fetchMock } = setup('/app/g/norte/clientes/invitar', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north, south])
    if (path === '/api/v1/auth/gym') return Response.json(active)
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    expect(JSON.parse(String(init?.body))).toEqual({ email: 'invitada@example.test', role: 'MEMBER' })
    expect(new Headers(init?.headers).get('X-Fortiva-Tenant')).toBe('norte')
    active = south
    return Response.json({}, { status: 409 })
  })
  fireEvent.change(await screen.findByLabelText('Correo electrónico'), { target: { value: 'invitada@example.test' } })
  fireEvent.click(screen.getByRole('button', { name: 'Enviar invitación' }))
  expect(await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })).toBeTruthy()
  await waitFor(() => expect(fetchMock.mock.calls.filter(([path]) => path === '/api/v1/auth/invitations')).toHaveLength(1))
})
