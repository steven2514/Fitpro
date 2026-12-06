// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'

const owner = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
const routine = { id: 7, nombre: 'Fuerza base', nivel: 'Inicial', objetivo: 'Técnica', clienteId: 9, socio: 'Ada Demo' }
const template = { id: 6, nombre: 'Sentadilla', grupoMuscular: 'Piernas', instrucciones: 'Mantén la postura' }
const dose = { ...template, id: 12, orden: 1, series: 3, repeticiones: 10, descansoSegundos: 60 }
const page = (items: unknown[], total = items.length, index = 0) => Response.json({ items, total, page: index, size: 10 })
function mount(route: string, handler: (path: string, init?: RequestInit) => Response, gym = owner) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const mock = vi.fn<typeof fetch>(async (input, init) => {
    if (input === '/api/v1/auth/gyms') return Response.json([gym])
    if (input === '/api/v1/auth/gym') return Response.json(gym)
    if (input === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    return handler(String(input), init)
  })
  vi.stubGlobal('fetch', mock)
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[route]}><App /></MemoryRouter></QueryClientProvider>)
  return { mock, query }
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('filters the catalog on the server and keeps it scoped to the gym', async () => {
  const { mock } = mount('/app/g/norte/rutinas/catalogo', path => {
    const params = new URL(path, 'http://localhost').searchParams
    return page(params.get('page') === '1' ? [] : [template], 12, Number(params.get('page')))
  })
  await screen.findByText('Sentadilla')
  fireEvent.change(screen.getByLabelText('Buscar ejercicio'), { target: { value: 'sent' } })
  fireEvent.change(screen.getByLabelText('Grupo muscular'), { target: { value: 'Piernas' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByText('Sentadilla')
  fireEvent.click(screen.getByRole('button', { name: 'Siguiente' }))
  await screen.findByText('No hay ejercicios en esta página.')
  const request = mock.mock.calls.find(([path]) => String(path).includes('q=sent&grupo=Piernas&page=1'))
  expect(new Headers(request?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
})

it('assigns a workout, edits metadata, copies a catalog exercise and confirms deletion', async () => {
  let row = routine
  let items: unknown[] = []
  const { mock, query } = mount('/app/g/norte/rutinas/nueva', (path, init) => {
    if (path.startsWith('/api/v1/clients?')) return page([{ id: 9, nombre: 'Ada', apellido: 'Demo' }])
    if (path.startsWith('/api/v1/trainers?')) return page([{ id: 3, nombre: 'Eva' }])
    if (path.startsWith('/api/v1/workouts/catalog?')) return page([template])
    if (path.includes('/exercises?')) return page(items)
    if (path.includes('/workouts?')) return page([])
    if (init?.method === 'POST' && path.endsWith('/exercises')) { items = [dose]; return Response.json(dose, { status: 201 }) }
    if (init?.method === 'PUT') row = { ...row, nombre: 'Fuerza nueva' }
    if (init?.method === 'DELETE') return new Response(null, { status: 204 })
    return Response.json(row)
  })
  query.setQueryData(['gym', 'norte', 'clients', 'detail', 9], { nombre: 'Ada' })
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Fuerza base' } })
  await screen.findByRole('option', { name: 'Ada Demo (#9)' })
  await screen.findByRole('option', { name: 'Eva (#3)' })
  fireEvent.change(screen.getByLabelText('Socio', { exact: true }), { target: { value: '9' } })
  fireEvent.change(screen.getByLabelText('Entrenador', { exact: true }), { target: { value: '3' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar rutina' }))
  await screen.findByText('Rutina creada.')
  const created = mock.mock.calls.find(([p, req]) => p === '/api/v1/workouts' && req?.method === 'POST')
  expect(JSON.parse(String(created?.[1]?.body))).toMatchObject({ clienteId: 9, entrenadorId: 3 })
  fireEvent.click(screen.getByRole('link', { name: 'Editar rutina' }))
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Fuerza nueva' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar rutina' }))
  await screen.findByText('Rutina actualizada.')
  fireEvent.click(screen.getByRole('button', { name: 'Añadir ejercicio' }))
  fireEvent.click(screen.getByRole('button', { name: 'Elegir del catálogo' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Usar Sentadilla' }))
  fireEvent.change(screen.getByLabelText('Orden'), { target: { value: '1' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar ejercicio' }))
  await screen.findByText('1. Sentadilla')
  const copied = mock.mock.calls.find(([p, req]) => String(p).endsWith('/exercises') && req?.method === 'POST')
  expect(JSON.parse(String(copied?.[1]?.body))).toMatchObject({ catalogoId: 6, orden: 1 })
  expect(new Headers(copied?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('csrf-demo')
  expect(query.getQueryState(['gym', 'norte', 'clients', 'detail', 9])?.isInvalidated).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar rutina' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Volver' }))
  expect(mock.mock.calls.some(([, req]) => req?.method === 'DELETE')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Eliminar rutina' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Rutina eliminada.')
})

it('gives members a read-only workout detail and hides management', async () => {
  mount('/app/g/norte/rutinas/7', path => path.includes('/exercises?') ? page([dose]) : Response.json(routine),
    { ...owner, role: 'MEMBER' })
  await screen.findByText('1. Sentadilla')
  expect(screen.queryByRole('button', { name: 'Añadir ejercicio' })).toBeNull()
  expect(screen.queryByRole('link', { name: 'Editar rutina' })).toBeNull()
  expect(screen.queryByText('Ada Demo')).toBeNull()
})

it('lets a trainer choose only from their authorized students', async () => {
  const { mock } = mount('/app/g/norte/rutinas/nueva', path => {
    if (path.endsWith('/trainers/me')) return Response.json({ id: 3 })
    return page([{ id: 9, nombre: 'Ada', apellido: 'Demo' }])
  }, { ...owner, role: 'TRAINER' })
  await screen.findByRole('option', { name: 'Ada Demo' })
  expect(mock.mock.calls.some(([p]) => p === '/api/v1/trainers/3/students?page=0&size=10')).toBe(true)
  expect(mock.mock.calls.some(([p]) => String(p).includes('/clients?'))).toBe(false)
})

it('purges cached routines when the active gym changes without sending a second write', async () => {
  const gym = { ...owner }
  const { mock, query } = mount('/app/g/norte/rutinas/7', (path, init) => {
    if (init?.method === 'DELETE') { gym.slug = 'sur'; return Response.json({}, { status: 409 }) }
    return path.includes('/exercises?') ? page([dose]) : Response.json(routine)
  }, gym)
  fireEvent.click(await screen.findByRole('button', { name: 'Eliminar rutina' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(['gym', 'norte', 'workouts', 'detail', 7])).toBeUndefined()
  expect(mock.mock.calls.filter(([, init]) => init?.method === 'DELETE')).toHaveLength(1)
})
