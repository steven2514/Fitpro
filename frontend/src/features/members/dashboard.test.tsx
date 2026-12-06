// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'

const north = { id: 1, slug: 'norte', role: 'MEMBER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur' }
const dashboard = { nombre: 'Ada', suscripcion: { id: 2, plan: 'Fuerza Norte', beneficios: 'Sesiones guiadas',
  incluyeClases: true, fechaFin: '2026-12-08', diasRestantes: 2, proximaAVencer: true },
  proximas: [{ fecha: '2026-12-07', clase: { id: 4, nombre: 'Movilidad', hora: '08:30:00', duracionMinutos: 30 } }] }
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

it('shows subscription, enrolled classes and private previews using only the member scope', async () => {
  const { calls } = setup('/app/g/norte', url => {
    if (url.endsWith('/clients/me/dashboard')) return Response.json(dashboard)
    if (url.includes('/workouts?')) return page([{ id: 5, nombre: 'Rutina propia' }])
    if (url.includes('/progress/measurements?')) return page([{ fecha: '2026-12-01', pesoKg: 71, imc: 22, cambioPesoKg: -1 }])
    if (url.includes('/nutrition?')) return page([{ id: 6, tipoComida: 'Almuerzo', calorias: 500, descripcion: 'Recomendación propia' }])
    return new Response(null, { status: 404 })
  })
  await screen.findByRole('heading', { name: 'Hola, Ada' })
  expect(screen.getByText('2 días restantes')).toBeTruthy()
  expect(screen.getByText(/próxima a vencer/)).toBeTruthy()
  expect(screen.getByText('Sesiones guiadas')).toBeTruthy()
  expect(within(screen.getByRole('list', { name: 'Clases inscritas' })).getByRole('link').getAttribute('href')).toBe('/app/g/norte/clases/4')
  expect((await screen.findByRole('link', { name: /Rutina propia/ })).getAttribute('href')).toBe('/app/g/norte/rutinas/5#ejercicios')
  await screen.findByText('71 kg')
  await screen.findByText('Recomendación propia')
  expect(within(screen.getByRole('navigation', { name: 'Accesos rápidos del socio' })).getAllByRole('link')).toHaveLength(4)
  const menu = screen.getByRole('navigation', { name: 'Navegación del gimnasio' })
  expect(within(menu).queryByRole('link', { name: /Reportes|Entrenadores|Socios/ })).toBeNull()
  const callsToData = calls.mock.calls.filter(([url]) => !String(url).includes('/auth/'))
  expect(callsToData.every(([url, init]) => !String(url).includes('clienteId') &&
    new Headers(init?.headers).get('X-Fortiva-Tenant') === 'norte')).toBe(true)
})

it('shows the personal profile and links to the existing consent controls', async () => {
  setup('/app/g/norte/mi-perfil', url => url.endsWith('/clients/me')
    ? Response.json({ nombre: 'Ada', apellido: 'Demo', email: 'ada@example.test', telefono: null,
      estadoMembresia: 'ACTIVE', fechaRegistro: '2026-01-01' }) : page([]))
  await screen.findByText('ada@example.test')
  fireEvent.click(screen.getByRole('link', { name: 'Gestionar consentimiento' }))
  await screen.findByRole('heading', { name: 'Consentimiento de progreso' })
})

it('purges member previews and redirects when a private request detects another active gym', async () => {
  let active = north
  const { query } = setup('/app/g/norte', url => {
    if (url.endsWith('/clients/me/dashboard')) return Response.json(dashboard)
    if (url.includes('/progress/measurements?')) {
      active = south
      return new Response(null, { status: 409 })
    }
    return page([])
  }, () => active)
  const privateKey = ['gym', 'norte', 'wellness', 'measurements', 'member-preview']
  query.setQueryData(privateKey, { items: [{ fecha: '2026-01-01', pesoKg: 71 }] })
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(privateKey)).toBeUndefined()
  expect(screen.queryByRole('heading', { name: 'Hola, Ada' })).toBeNull()
})

it.each(['/reportes', '/clientes/84', '/progreso/compartido/84'])('blocks members opening %s directly', async route => {
  const { calls } = setup('/app/g/norte' + route, () => new Response(null, { status: 500 }))
  await screen.findByRole('alert')
  expect(calls.mock.calls.every(([url]) => String(url).includes('/auth/'))).toBe(true)
})
