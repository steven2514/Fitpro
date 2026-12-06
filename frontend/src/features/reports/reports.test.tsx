// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { App } from '../../app'

function setup(role: string) {
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  const gym = { id: 1, slug: 'norte', timeZone: 'America/Bogota', role }
  const responsePage = { items: [], total: 0, page: 0, size: 10 }
  const fetcher = vi.fn<typeof fetch>(async (input) => {
    const url = String(input)
    if (url.endsWith('/auth/gym')) return Response.json(gym)
    if (url.endsWith('/auth/gyms')) return Response.json([gym])
    if (url.includes('/dashboard')) return Response.json({ fechaLocal: '2026-12-06', periodo: { desde: '2026-06-06', hastaExclusivo: '2026-12-07' } })
    if (url.includes('/growth')) return Response.json({ meses: [{ mes: '2026-11', sociosRegistrados: 3 }] })
    if (url.includes('/notices')) return Response.json(url.includes('UNCONFIRMED') ? {
      ...responsePage, total: 1, items: [{ id: 5, vencimiento: '2026-12-06', estado: 'UNCONFIRMED', creadoUtc: '2026-12-01T10:00:00', finalizadoUtc: null }],
    } : responsePage)
    if (url.includes('/export')) return new Response('mes,sociosRegistrados', { headers: { 'Content-Type': 'text/csv' } })
    return new Response(null, { status: 404 })
  })
  vi.stubGlobal('fetch', fetcher)
  render(<QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
    <MemoryRouter initialEntries={['/app/g/norte/reportes']}><App /></MemoryRouter>
  </QueryClientProvider>)
  return fetcher
}

afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals() })

it('filters dates and notices, selects a chart entry and downloads CSV with the gym header', async () => {
  const fetcher = setup('GYM_ADMIN')
  const chart = await screen.findByRole('button', { name: /2026-11/ })
  fireEvent.click(chart)
  expect(chart.getAttribute('aria-pressed')).toBe('true')
  fireEvent.change(await screen.findByLabelText('Desde'), { target: { value: '2026-11-01' } })
  fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-30' } })
  fireEvent.click(screen.getByRole('button', { name: 'Aplicar' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url]) => String(url).includes('/growth?desde=2026-11-01&hasta=2026-12-01'))).toBe(true))
  fireEvent.change(screen.getByLabelText('Estado del aviso'), { target: { value: 'UNCONFIRMED' } })
  await screen.findByText('Aviso #5 · Sin confirmar')
  const create = vi.fn(() => 'blob:ritunex-reporte')
  vi.stubGlobal('URL', Object.assign(class extends URL {}, { createObjectURL: create, revokeObjectURL: vi.fn() }))
  const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
  fireEvent.click(screen.getByRole('button', { name: 'Descargar CSV' }))
  await waitFor(() => expect(click).toHaveBeenCalledOnce())
  const download = fetcher.mock.calls.find(([url]) => String(url).includes('/export?'))
  expect(String(download?.[0])).toContain('hasta=2026-12-01&tipo=GROWTH')
  expect(new Headers(download?.[1]?.headers).get('X-Fortiva-Tenant')).toBe('norte')
})

it('does not request any administrative report when a member opens the route', async () => {
  const fetcher = setup('MEMBER')
  await screen.findByRole('alert')
  expect(screen.queryByRole('link', { name: 'Reportes' })).toBeNull()
  expect(fetcher.mock.calls.every(([url]) => !String(url).includes('/reports/'))).toBe(true)
})
