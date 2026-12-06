// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'
import { resetCsrf } from '../../api/http'

const base = { id: 1, slug: 'norte', timeZone: 'America/Bogota' }
const stats = { fecha: '2026-01-01', pesoKg: 70, estaturaMetros: 1.7, imc: 24.22, cambioPesoKg: null }
const page = (items: unknown[]) => Response.json({ items, page: 0, size: 10, total: items.length })
function mount(path: string, role: string, handler: (url: string, init?: RequestInit) => Response) {
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  const gym = { ...base, role }
  const fetcher = vi.fn<typeof fetch>(async (input, init) => {
    const url = String(input)
    if (url === '/api/v1/auth/gym') return Response.json(gym)
    if (url === '/api/v1/auth/gyms') return Response.json([gym])
    if (url === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-demo' })
    return handler(url, init)
  })
  vi.stubGlobal('fetch', fetcher)
  const query = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={query}><MemoryRouter initialEntries={[path]}><App /></MemoryRouter></QueryClientProvider>)
  return { fetcher, query }
}
afterEach(() => { cleanup(); resetCsrf(); vi.unstubAllGlobals() })

it('requests no bulk nutritional data and registers a recommendation in a selected profile', async () => {
  let registered = false
  const { fetcher } = mount('/app/g/norte/nutricion', 'GYM_OWNER', (url, init) => {
    if (url.startsWith('/api/v1/clients?')) return page([{ id: 4, nombre: 'Ada', apellido: 'Demo' }])
    if (init?.method === 'POST') { registered = true; return Response.json({ id: 2 }, { status: 201 }) }
    return page(registered ? [{ id: 2, tipoComida: 'Desayuno', calorias: 400, proteinasGramos: 20,
      carbohidratosGramos: 50, grasasGramos: 15, descripcion: 'Objetivo individual' }] : [])
  })
  await screen.findByRole('option', { name: 'Ada Demo (#4)' })
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('/nutrition'))).toBe(false)
  fireEvent.change(screen.getByLabelText('Socio', { exact: true }), { target: { value: '4' } })
  fireEvent.click(await screen.findByRole('button', { name: 'Registrar recomendación' }))
  for (const [label, value] of [['Comida', 'Desayuno'], ['Calorías (kcal)', '400'], ['Proteínas (g)', '20'],
    ['Carbohidratos (g)', '50'], ['Grasas (g)', '15'], ['Recomendaciones y objetivos nutricionales', 'Objetivo individual']]) {
    fireEvent.change(screen.getByLabelText(label!), { target: { value } })
  }
  fireEvent.click(screen.getByRole('button', { name: 'Guardar recomendación' }))
  await screen.findByText('Recomendación guardada.')
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('clienteId=4'))).toBe(true)
})

it('registers weight and height with CSRF and renders real API measurements', async () => {
  let saved = false
  const { fetcher } = mount('/app/g/norte/progreso', 'MEMBER', (_url, init) => {
    if (init?.method === 'PUT') { saved = true; return Response.json(stats) }
    return page(saved ? [stats] : [])
  })
  fireEvent.click(await screen.findByRole('button', { name: 'Registrar medición' }))
  fireEvent.change(screen.getByLabelText('Fecha'), { target: { value: stats.fecha } })
  fireEvent.change(screen.getByLabelText('Peso (kg)'), { target: { value: '70' } })
  fireEvent.change(screen.getByLabelText('Estatura (m)'), { target: { value: '1.7' } })
  fireEvent.click(screen.getByRole('button', { name: 'Guardar medición' }))
  await screen.findByText('Medición guardada.')
  expect(screen.getByRole('list', { name: 'Evolución del peso' })).toBeTruthy()
  const call = fetcher.mock.calls.find(([, init]) => init?.method === 'PUT')
  expect(new Headers(call?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
  expect(new Headers(call?.[1]?.headers).get('X-CSRF-TOKEN')).toBe('csrf-demo')
})

it('grants consent and requires confirmation before revoking it', async () => {
  const entry = { id: 4, email: 'coach@example.test', proposito: 'COACHING', venceUtc: '2030-01-10T15:00:00' }
  let granted = false
  const { fetcher } = mount('/app/g/norte/progreso/consentimiento', 'MEMBER', (_url, init) => {
    if (init?.method === 'POST') { granted = true; return Response.json(entry, { status: 201 }) }
    if (init?.method === 'DELETE') { granted = false; return new Response(null, { status: 204 }) }
    return page(granted ? [entry] : [])
  })
  fireEvent.change(await screen.findByLabelText('Correo de la persona autorizada'), { target: { value: entry.email } })
  fireEvent.click(screen.getByRole('button', { name: 'Autorizar acceso' }))
  await screen.findByText('Consentimiento registrado.')
  fireEvent.click(screen.getByRole('button', { name: 'Revocar' }))
  expect(fetcher.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(false)
  fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Confirmar' }))
  await screen.findByText('Consentimiento revocado.')
  expect(screen.queryByText(entry.email)).toBeNull()
})

it('replaces private data when a trainer loses consent', async () => {
  let allowed = true
  const { query } = mount('/app/g/norte/progreso/compartido/4', 'TRAINER', () =>
    allowed ? page([stats]) : new Response(null, { status: 404 }),
  )
  await screen.findByText('Historial de mediciones')
  allowed = false
  await query.invalidateQueries({ queryKey: ['gym', 'norte', 'wellness', 'measurements'] })
  await screen.findByText(/El progreso compartido no está disponible/)
  expect(screen.queryByText('Historial de mediciones')).toBeNull()
  expect(JSON.stringify(query.getQueryData(['gym', 'norte', 'wellness', 'measurements', 4, 0]))).not.toContain('pesoKg')
})

it('revalidates consent periodically and evicts the trainer history after leaving the screen', async () => {
  let allowed = true
  const { fetcher, query } = mount('/app/g/norte/progreso/compartido/4', 'TRAINER', () =>
    allowed ? page([stats]) : new Response(null, { status: 404 }),
  )
  await screen.findByText('Historial de mediciones')
  allowed = false
  await screen.findByText(/El progreso compartido no está disponible/, {}, { timeout: 7000 })
  const key = ['gym', 'norte', 'wellness', 'measurements', 4, 0]
  expect(fetcher.mock.calls.filter(([url]) => String(url).includes('/progress/clients/4')).length).toBeGreaterThanOrEqual(2)
  expect(JSON.stringify(query.getQueryData(key))).not.toContain('pesoKg')
  cleanup()
  await vi.waitFor(() => expect(query.getQueryData(key)).toBeUndefined())
}, 10000)
