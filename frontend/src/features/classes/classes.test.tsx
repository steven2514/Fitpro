// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'
import type { Scheduled } from './api'

const north = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur' }
const member = { ...north, role: 'MEMBER' }
const entry: Scheduled = { id: 3, nombre: 'Circuito Norte', descripcion: null, hora: '07:30:00', diaSemana: 'MONDAY',
  entrenadorId: 1, entrenador: 'Eva', duracionMinutos: 45, capacidad: 2, inscritos: 1, cuposDisponibles: 1 }
const dataPage = (items: unknown[], total = items.length, page = 0) => Response.json({ items, total, page, size: 10 })
const csrf = () => Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
const matches = (path: RequestInfo | URL, value: string) => String(path).includes(value)
function mount(route: string, handler: typeof fetch) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const requests = vi.fn(handler)
  vi.stubGlobal('fetch', requests)
  const query = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[route]}><App /></MemoryRouter></QueryClientProvider>)
  return { requests, query }
}

afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('loads the weekly schedule then queries the server for filtered pages', async () => {
  const { requests } = mount('/app/g/norte/clases', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    const params = new URL(String(path), 'http://localhost').searchParams
    return dataPage(params.get('page') === '1' ? [] : [entry], 12, Number(params.get('page')))
  })
  await screen.findByRole('region', { name: 'Lunes' })
  fireEvent.click(screen.getByRole('button', { name: 'Listado' }))
  await screen.findByRole('list', { name: 'Listado de clases' })
  fireEvent.change(screen.getByLabelText('Buscar clase'), { target: { value: 'circuito' } })
  fireEvent.change(screen.getByLabelText('Día'), { target: { value: 'MONDAY' } })
  fireEvent.click(screen.getByLabelText('Con cupos'))
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByRole('list', { name: 'Listado de clases' })
  fireEvent.click(screen.getByRole('button', { name: 'Siguiente' }))
  await screen.findByText('No hay clases en esta página.')
  const call = requests.mock.calls.find(([path]) => matches(path, 'q=circuito&disponibles=true&page=1&size=10&diaSemana=MONDAY'))
  expect(new Headers(call?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
})

it('creates, edits and deletes a class with trainer selection and confirmation', async () => {
  let row = entry
  const { requests, query } = mount('/app/g/norte/clases/nueva', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([north])
    if (path === '/api/v1/auth/gym') return Response.json(north)
    if (path === '/api/v1/auth/csrf') return csrf()
    if (matches(path, '/trainers?')) return dataPage([{ id: 1, nombre: 'Eva' }])
    if (matches(path, '/clients?') || matches(path, '/enrollments?') || matches(path, '/classes?')) return dataPage([])
    if (init?.method === 'POST') return Response.json(row, { status: 201 })
    if (init?.method === 'PUT') { row = { ...row, nombre: 'Circuito editado' }; return Response.json(row) }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 })
    return Response.json(row)
  })
  query.setQueryData(['gym', 'norte', 'dashboard'], { clases: 1 })
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Circuito Norte' } })
  fireEvent.change(screen.getByLabelText('Hora'), { target: { value: '07:30' } })
  fireEvent.change(screen.getByLabelText('Capacidad'), { target: { value: '2' } })
  await screen.findByRole('option', { name: 'Eva (#1)' })
  fireEvent.change(screen.getByLabelText('Entrenador', { exact: true }), { target: { value: '1' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar clase' }))
  await screen.findByText('Clase creada.')
  fireEvent.click(screen.getByRole('link', { name: 'Editar clase' }))
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Circuito editado' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar clase' }))
  await screen.findByText('Clase actualizada.')
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar clase' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Volver' }))
  expect(requests.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar clase' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Clase eliminada.')
  expect(query.getQueryState(['gym', 'norte', 'dashboard'])?.isInvalidated).toBe(true)
  const create = requests.mock.calls.find(([path, init]) => path === '/api/v1/classes' && init?.method === 'POST')
  expect(JSON.parse(String(create?.[1]?.body)).entrenadorId).toBe(1)
})

it('guides members without benefits and never requests other participants', async () => {
  const { requests } = mount('/app/g/norte/clases/3', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([member])
    if (path === '/api/v1/auth/gym') return Response.json(member)
    if (matches(path, '/enrollment')) return Response.json({ inscrito: false, elegible: false })
    return Response.json(entry)
  })
  await screen.findByText('Necesitas una suscripción vigente con acceso a clases.')
  expect((screen.getByRole('button', { name: 'Inscribirme' }) as HTMLButtonElement).disabled).toBe(true)
  expect(requests.mock.calls.some(([path]) => matches(path, '/enrollments'))).toBe(false)
})

it('reconciles a lost last seat without replaying the POST', async () => {
  let full = false
  const { requests } = mount('/app/g/norte/clases/3', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([member])
    if (path === '/api/v1/auth/gym') return Response.json(member)
    if (path === '/api/v1/auth/csrf') return csrf()
    if (init?.method === 'POST') {
      full = true
      return Response.json({ detail: 'La clase no tiene cupos disponibles' }, { status: 409 })
    }
    if (matches(path, '/enrollment')) return Response.json({ inscrito: false, elegible: true })
    return Response.json(full ? { ...entry, inscritos: 2, cuposDisponibles: 0 } : entry)
  })
  fireEvent.click(await screen.findByRole('button', { name: 'Inscribirme' }))
  await screen.findByText('La clase no tiene cupos disponibles')
  await screen.findByText('Sin cupos')
  await waitFor(() => expect(requests.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1))
})

it('purges classes from the previous gym after a stale enrollment', async () => {
  let active = member
  const { requests, query } = mount('/app/g/norte/clases/3', async (path, init) => {
    if (path === '/api/v1/auth/gyms') return Response.json([member, south])
    if (path === '/api/v1/auth/gym') return Response.json(active)
    if (path === '/api/v1/auth/csrf') return csrf()
    if (init?.method === 'POST') { active = { ...member, slug: 'sur' }; return Response.json({}, { status: 409 }) }
    if (matches(path, '/enrollment')) return Response.json({ inscrito: false, elegible: true })
    return Response.json(entry)
  })
  fireEvent.click(await screen.findByRole('button', { name: 'Inscribirme' }))
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(['gym', 'norte', 'classes', 'detail', 3])).toBeUndefined()
  expect(requests.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
})

it('shows a trainer their participants without management buttons', async () => {
  const coach = { ...north, role: 'TRAINER' }
  mount('/app/g/norte/clases/3', async path => {
    if (path === '/api/v1/auth/gyms') return Response.json([coach])
    if (path === '/api/v1/auth/gym') return Response.json(coach)
    if (matches(path, '/enrollments')) return dataPage([{ clienteId: 8, nombre: 'Socia', apellido: 'Prueba' }])
    return Response.json(entry)
  })
  await screen.findByText('Socia Prueba')
  expect(screen.queryByRole('link', { name: 'Editar clase' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Inscribir socio' })).toBeNull()
})
