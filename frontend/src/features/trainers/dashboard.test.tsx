// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'

const north = { id: 1, slug: 'norte', role: 'TRAINER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur' }
const lesson = {
  id: 12, nombre: 'Movilidad Norte', diaSemana: 'MONDAY', hora: '07:30:00',
  entrenador: 'Eva', capacidad: 8, inscritos: 3, cuposDisponibles: 5, duracionMinutos: 45,
}
const dashboard = { fechaLocal: '2026-12-06', alumnos: 9, clases: 11, inscripciones: 21, rutinas: 5,
  proximas: [{ fecha: '2026-12-07', clase: lesson }] }
const page = (items: unknown[]) => Response.json({ items, page: 0, size: 10, total: items.length })

function setup(path: string, handler: (path: string) => Response, active = () => north) {
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const calls = vi.fn<typeof fetch>(async input => {
    const url = String(input)
    if (url.endsWith('/auth/gym')) return Response.json(active())
    if (url.endsWith('/auth/gyms')) return Response.json([north, south])
    return handler(url)
  })
  vi.stubGlobal('fetch', calls)
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[path]}><App /></MemoryRouter></QueryClientProvider>)
  return { calls, query }
}

afterEach(() => { cleanup(); vi.unstubAllGlobals() })

it('reads trainer-only indicators and links the next class, weekly agenda and permitted modules', async () => {
  const { calls } = setup('/app/g/norte', url => url.includes('/me/dashboard') ? Response.json(dashboard) : page([lesson]))
  const stats = await screen.findByLabelText('Indicadores del entrenador')
  expect(within(stats).getByText('21')).toBeTruthy()
  expect(within(stats).getByText('9')).toBeTruthy()
  expect(within(stats).getByText('11')).toBeTruthy()
  expect(within(stats).getByText('5')).toBeTruthy()
  const next = await screen.findByRole('list', { name: 'Próximas clases' })
  expect(within(next).getByRole('link').getAttribute('href')).toBe('/app/g/norte/clases/12')
  expect(within(await screen.findByLabelText('Horario semanal')).getByText('Movilidad Norte')).toBeTruthy()
  const menu = screen.getByRole('navigation', { name: 'Navegación del gimnasio' })
  expect(within(menu).getByRole('link', { name: 'Mi ficha de entrenador' })).toBeTruthy()
  expect(within(menu).queryByRole('link', { name: /Reportes|Planes|Suscripciones|Nutrición/ })).toBeNull()
  const request = calls.mock.calls.find(([url]) => String(url).includes('/me/dashboard'))
  expect(new Headers(request?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
})

it('uses the authorized student directory and defers physical data to the consent endpoint', async () => {
  const { calls } = setup('/app/g/norte/alumnos', url => {
    if (url.endsWith('/trainers/me')) return Response.json({ id: 6, nombre: 'Eva' })
    if (url.includes('/trainers/6/students?')) return page([{ id: 8, nombre: 'Leo', apellido: 'Prueba' }])
    if (url.includes('/workouts?')) return page([{ id: 2, nombre: 'Plan de Leo' }])
    if (url.includes('/progress/clients/8')) return new Response(null, { status: 404 })
    return new Response(null, { status: 500 })
  })
  await screen.findByRole('heading', { name: 'Leo Prueba' })
  expect(calls.mock.calls.every(([url]) => !String(url).includes('/progress'))).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Consultar rutinas' }))
  expect((await screen.findByRole('link', { name: /Plan de Leo/ })).getAttribute('href')).toBe('/app/g/norte/rutinas/2')
  expect(calls.mock.calls.some(([url]) => String(url).includes('clienteId=8'))).toBe(true)
  fireEvent.click(screen.getByRole('link', { name: 'Consultar progreso' }))
  await screen.findByText(/El progreso compartido no está disponible/)
  expect(screen.queryByText('Historial de mediciones')).toBeNull()
})

it('purges trainer and physical data after a stale gym response', async () => {
  let active = north
  const { query } = setup('/app/g/norte', url => {
    expect(url).toContain('/me/dashboard')
    active = south
    return new Response(null, { status: 409 })
  }, () => active)
  const privateKey = ['gym', 'norte', 'wellness', 'measurements', 8, 0]
  query.setQueryData(privateKey, { pesoKg: 60 })
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(privateKey)).toBeUndefined()
  expect(screen.queryByRole('heading', { name: 'Panel del entrenador' })).toBeNull()
})

it.each(['/reportes', '/suscripciones', '/planes'])('blocks direct trainer navigation to %s', async route => {
  const { calls } = setup('/app/g/norte' + route, () => new Response(null, { status: 500 }))
  await screen.findByRole('alert')
  expect(calls.mock.calls.every(([url]) => String(url).includes('/auth/'))).toBe(true)
})
