// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'
import type { Plan, Subscription } from './api'

const north = { id: 1, slug: 'norte', role: 'GYM_OWNER', timeZone: 'America/Bogota' }
const south = { ...north, id: 2, slug: 'sur' }
const plan: Plan = { id: 5, nombre: 'Mensual', precioContrato: 85000, duracionDias: 30, descripcion: '30 días',
  beneficios: 'Clases dirigidas', incluyeClases: true, destacado: false, activo: true, moneda: 'COP' }
const sub: Subscription = { id: 8, clienteId: 4, planId: plan.id, plan: plan.nombre, socio: 'Ada Demo',
  fechaInicio: '2030-01-01', fechaFin: '2030-01-31', estado: 'ACTIVA', importeContratado: 85000,
  incluyeClases: true, moneda: 'COP', vigente: true, proximaAVencer: true }
const page = (items: unknown[], total = items.length, index = 0) => Response.json({ items, total, page: index, size: 10 })
function mount(route: string, handle: (path: string, init?: RequestInit) => Response, gym = north) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const requests = vi.fn<typeof fetch>(async (input, init) => {
    const path = String(input)
    if (path === '/api/v1/auth/gyms') return Response.json([gym, south])
    if (path === '/api/v1/auth/gym') return Response.json(gym)
    if (path === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    return handle(path, init)
  })
  vi.stubGlobal('fetch', requests)
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[route]}><App /></MemoryRouter></QueryClientProvider>)
  return { requests, query }
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('creates and edits a COP plan then asks before deactivating', async () => {
  let row = plan
  const { requests } = mount('/app/g/norte/planes/nuevo', (path, init) => {
    if (init?.method === 'PUT') row = { ...row, nombre: 'Mensual ajustado' }
    if (path.endsWith('/deactivate')) row = { ...row, activo: false }
    return Response.json(row)
  })
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Mensual' } })
  fireEvent.change(screen.getByLabelText('Precio por periodo (COP)'), { target: { value: '85000' } })
  fireEvent.change(screen.getByLabelText('Duración (días)'), { target: { value: '30' } })
  fireEvent.click(screen.getByLabelText('Incluye acceso a clases'))
  fireEvent.click(screen.getByRole('button', { name: 'Guardar plan' }))
  await screen.findByText('Plan creado.')
  fireEvent.click(screen.getByRole('link', { name: 'Editar plan' }))
  fireEvent.change(await screen.findByLabelText('Nombre'), { target: { value: 'Mensual ajustado' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar plan' }))
  await screen.findByText('Plan actualizado.')
  fireEvent.click(screen.getByRole('button', { name: 'Desactivar plan' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Volver' }))
  expect(requests.mock.calls.some(([url]) => String(url).endsWith('/deactivate'))).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Desactivar plan' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Plan desactivado.')
  const write = requests.mock.calls.find(([url, init]) => url === '/api/v1/plans' && init?.method === 'POST')
  expect(JSON.parse(String(write?.[1]?.body))).toMatchObject({ precioContrato: 85000, duracionDias: 30, incluyeClases: true })
})

it('contracts, renews with the expected date and cancels with an explicit confirmation', async () => {
  let row = sub
  const { requests, query } = mount('/app/g/norte/suscripciones/contratar', (path, init) => {
    if (path.startsWith('/api/v1/clients?')) return page([{ id: 4, nombre: 'Ada', apellido: 'Demo' }])
    if (path.startsWith('/api/v1/plans?')) return page([plan])
    if (path.endsWith('/renew')) row = { ...row, fechaFin: '2030-03-02', importeContratado: 170000 }
    if (path.endsWith('/cancel')) { row = { ...row, estado: 'CANCELADA', vigente: false, proximaAVencer: false }; return new Response(null, { status: 204 }) }
    return Response.json(row, { status: init?.method === 'POST' && path.endsWith('subscriptions') ? 201 : 200 })
  })
  query.setQueryData(['gym', 'norte', 'classes', 'detail', 12, 'enrollment'], { elegible: false })
  await screen.findByRole('option', { name: 'Ada Demo (#4)' })
  await screen.findByRole('option', { name: /Mensual/ })
  fireEvent.change(screen.getByLabelText('Socio', { exact: true }), { target: { value: '4' } })
  fireEvent.change(screen.getByLabelText('Plan', { exact: true }), { target: { value: '5' } })
  fireEvent.click(screen.getByRole('button', { name: 'Confirmar contratación' }))
  await screen.findByText('Suscripción contratada.')
  expect(query.getQueryState(['gym', 'norte', 'classes', 'detail', 12, 'enrollment'])?.isInvalidated).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Renovar suscripción' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Suscripción renovada.')
  const renewal = requests.mock.calls.find(([url]) => String(url).endsWith('/renew'))
  expect(JSON.parse(String(renewal?.[1]?.body))).toEqual({ fechaFinEsperada: '2030-01-31' })
  expect(new Headers(renewal?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
  expect(new Headers(renewal?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('csrf-demo')
  fireEvent.click(screen.getByRole('button', { name: 'Cancelar suscripción' }))
  await screen.findByText(/Las inscripciones ya confirmadas se conservan/)
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Suscripción cancelada.')
})

it('validates dates and applies filters before server pagination', async () => {
  const { requests } = mount('/app/g/norte/suscripciones', path => {
    if (path.startsWith('/api/v1/clients?')) return page([{ id: 4, nombre: 'Ada', apellido: 'Demo' }])
    if (path.startsWith('/api/v1/plans?')) return page([plan])
    const params = new URL(path, 'http://localhost').searchParams
    return page(params.get('page') === '1' ? [] : [sub], 12, Number(params.get('page')))
  })
  await screen.findByText('Próxima a vencer')
  fireEvent.click(screen.getByText('Filtrar por socio o plan'))
  await screen.findByRole('option', { name: 'Ada Demo (#4)' })
  await screen.findByRole('option', { name: 'Mensual' })
  fireEvent.change(screen.getByLabelText('Socio', { exact: true }), { target: { value: '4' } })
  fireEvent.change(screen.getByLabelText('Plan', { exact: true }), { target: { value: '5' } })
  fireEvent.change(screen.getByLabelText('Estado'), { target: { value: 'PROXIMA' } })
  fireEvent.change(screen.getByLabelText('Vence desde'), { target: { value: '2030-01-10' } })
  fireEvent.change(screen.getByLabelText('Vence hasta'), { target: { value: '2030-01-09' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByText('La fecha final debe ser igual o posterior a la inicial.')
  fireEvent.change(screen.getByLabelText('Vence hasta'), { target: { value: '2030-01-31' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
  await screen.findByText('Próxima a vencer')
  fireEvent.click(screen.getByRole('button', { name: 'Siguiente' }))
  await screen.findByText('No hay suscripciones en esta página.')
  expect(requests.mock.calls.some(([path]) => {
    const p = new URL(String(path), 'http://localhost').searchParams
    return p.get('page') === '1' && p.get('clienteId') === '4' && p.get('planId') === '5' &&
      p.get('estado') === 'PROXIMA' && p.get('venceDesde') === '2030-01-10' && p.get('venceHasta') === '2030-01-31'
  })).toBe(true)
})

it('shows a member their subscription without administrative actions', async () => {
  mount('/app/g/norte/suscripciones/8', () => Response.json(sub), { ...north, role: 'MEMBER' })
  await screen.findByText('Importe contratado')
  expect(screen.queryByText('Ada Demo')).toBeNull()
  expect(screen.queryByRole('button', { name: 'Renovar suscripción' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Cancelar suscripción' })).toBeNull()
})

it('obeys the current gym after an expired context without replaying a renewal', async () => {
  const gym = { ...north }
  const { requests, query } = mount('/app/g/norte/suscripciones/8', (path, init) => {
    if (init?.method === 'POST' && path.endsWith('/renew')) {
      Object.assign(gym, south)
      return Response.json({ detail: 'El gimnasio activo ha cambiado' }, { status: 409 })
    }
    return Response.json(sub)
  }, gym)
  fireEvent.click(await screen.findByRole('button', { name: 'Renovar suscripción' }))
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByRole('heading', { name: 'Selecciona un gimnasio' })
  expect(query.getQueryData(['gym', 'norte', 'subscriptions', 'detail', 8])).toBeUndefined()
  expect(requests.mock.calls.filter(([url]) => String(url).endsWith('/renew'))).toHaveLength(1)
})
