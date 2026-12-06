// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'

const north = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur', role: 'GYM_ADMIN' }
const trainer = { id: 7, nombre: 'Eva', especialidad: 'Fuerza', horario: '18:00', telefono: '555 0100',
  email: 'eva@example.test', estadoMembresia: 'ACTIVE' }
const page = (items: unknown[], total = items.length, index = 0) => Response.json({ items, total, page: index, size: 10 })
function mount(route: string, request: typeof fetch, query = new QueryClient({ defaultOptions: { queries: { retry: false } } })) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const mock = vi.fn(request)
  vi.stubGlobal('fetch', mock)
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[route]}><App /></MemoryRouter></QueryClientProvider>)
  return mock
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('filters and paginates trainers server-side without showing contact in the list', async () => {
  const mock = mount('/app/g/norte/entrenadores', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    const params = new URL(String(path), 'http://localhost').searchParams
    return page(Number(params.get('page')) ? [] : [trainer], 11, Number(params.get('page')))
  })
  await screen.findByText('Eva')
  expect(screen.queryByText(trainer.email)).toBeNull()
  fireEvent.change(screen.getByLabelText('Buscar entrenador'), { target: { value: 'Fuerza' } })
  fireEvent.change(screen.getByLabelText('Membresía'), { target: { value: 'ACTIVE' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByText('Eva')
  fireEvent.click(screen.getByRole('button', { name: 'Siguiente' }))
  await screen.findByText('No hay entrenadores en esta página.')
  expect(mock.mock.calls.some(([p, init]) => String(p).includes('q=Fuerza&page=1&size=10&estadoMembresia=ACTIVE')
    && new Headers(init?.headers).get('X-Fortiva-Tenant') === 'norte')).toBe(true)
})

it('registers and edits a trainer and requires explicit confirmation to delete', async () => {
  let row = trainer
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  query.setQueryData(['gym', 'norte', 'dashboard'], { entrenadoresActivos: 1 })
  const mock = mount('/app/g/norte/entrenadores/nuevo', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    if (init?.method === 'POST') return Response.json(row, { status: 201 })
    if (init?.method === 'PUT') { row = { ...row, especialidad: 'Movilidad' }; return Response.json(row) }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 })
    if (String(path).includes('?')) return page([])
    return Response.json(row)
  }, query)
  fireEvent.change(await screen.findByLabelText('Correo electrónico'), { target: { value: trainer.email } })
  fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: '  ' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  await screen.findByText('Escribe el nombre del entrenador.')
  fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: 'Eva' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  await screen.findByText('Perfil registrado.')
  fireEvent.click(screen.getByRole('link', { name: 'Editar perfil' }))
  fireEvent.change(await screen.findByLabelText('Especialidad'), { target: { value: 'Movilidad' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar perfil' }))
  await screen.findByText('Perfil actualizado.')
  await screen.findByText('Movilidad')
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar perfil' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Cancelar' }))
  expect(mock.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar perfil' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar eliminación' }))
  await screen.findByText('Perfil eliminado.')
  expect(query.getQueryState(['gym', 'norte', 'dashboard'])?.isInvalidated).toBe(true)
  expect(mock.mock.calls.filter(([, init]) => init?.method && init.method !== 'GET').map(([, init]) =>
    new Headers(init?.headers).get('X-CSRF-TOKEN'))).toEqual(['csrf-demo', 'csrf-demo', 'csrf-demo'])
})

it('shows only the trainer’s own classes and authorized student names in the trainer view', async () => {
  const gym = { ...north, role: 'TRAINER' }
  const mock = mount('/app/g/norte/entrenadores/mi-perfil', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([gym])
    if (path === '/api/v1/auth/gym') return Response.json(gym)
    if (String(path).includes('/classes?')) return page([{ id: 4, nombre: 'Circuito', diaSemana: 'MONDAY', hora: '18:00:00', inscritos: 1, capacidad: 3 }])
    if (String(path).includes('/students?')) return page([{ id: 8, nombre: 'Leo', apellido: 'Prueba' }])
    return Response.json(trainer)
  })
  await screen.findByText('Circuito')
  await screen.findByText('Leo Prueba')
  expect(screen.queryByRole('link', { name: 'Leo Prueba' })).toBeNull()
  expect(screen.queryByRole('link', { name: 'Editar perfil' })).toBeNull()
  expect(mock.mock.calls.some(([path]) => path === '/api/v1/trainers/me')).toBe(true)
})

it('purges gym data and does not retry a TRAINER invitation after a context conflict', async () => {
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const key = ['gym', 'norte', 'clients', 'detail', 1]
  query.setQueryData(key, { email: 'private@example.test' })
  let active = north
  const mock = mount('/app/g/norte/entrenadores/invitar', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north, south])
    if (path === '/api/v1/auth/gym') return Response.json(active)
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    expect(JSON.parse(String(init?.body))).toEqual({ email: 'eva@example.test', role: 'TRAINER' })
    active = south
    return Response.json({}, { status: 409 })
  }, query)
  fireEvent.change(await screen.findByLabelText('Correo electrónico'), { target: { value: trainer.email } })
  fireEvent.click(screen.getByRole('button', { name: 'Enviar invitación' }))
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(key)).toBeUndefined()
  await waitFor(() => expect(mock.mock.calls.filter(([p]) => p === '/api/v1/auth/invitations')).toHaveLength(1))
})

it('clears private caches after an expired session', async () => {
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const key = ['gym', 'norte', 'trainers', 'detail', 7]
  query.setQueryData(key, trainer)
  mount('/app/g/norte/entrenadores', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    return new Response(null, { status: 401 })
  }, query)
  await screen.findByRole('heading', { name: 'Inicia sesión' })
  expect(query.getQueryData(key)).toBeUndefined()
})
