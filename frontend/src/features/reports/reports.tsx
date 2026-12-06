
import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import type { Gym } from '../../api/auth'
import { tenantCsv, tenantRequest } from '../../api/http'
import { Pager, ProfileProblem, type Page } from '../../shared/profiles'
import { DashboardPeriod, type DashboardData, type Period } from '../dashboard/dashboard'
import { LedgerSummary } from '../operations/payments'

type Report = 'GROWTH' | 'SUBSCRIPTIONS' | 'CLASSES'
type Export = Report | 'DASHBOARD' | 'PLANS'
type NoticeStatus = 'PENDING' | 'SENDING' | 'SENT' | 'UNCONFIRMED' | 'DISCARDED'
interface Notice { id: number; vencimiento: string; estado: NoticeStatus; creadoUtc: string; finalizadoUtc: string | null }
interface Growth { meses: { mes: string; sociosRegistrados: number }[] }
interface Contracts {
  estados: { vigentes: number; proximas: number; vencidas: number; canceladas: number }
  planes: Page<{ planId: number; nombre: string; contratos: number; importeContratadoCop: number }>
}
interface ClassRow { claseId: number; clase: string; diaSemana: string; hora: string; capacidad: number; inscritos: number; ocupacionPorcentaje: number }
interface Bar { id: number | string; label: string; value: number; detail?: string }

const labels = { GROWTH: 'Crecimiento', SUBSCRIPTIONS: 'Suscripciones', CLASSES: 'Clases' }
const notices: Record<NoticeStatus, string> = {
  PENDING: 'Pendiente', SENDING: 'En proceso', SENT: 'Aceptado por SMTP', UNCONFIRMED: 'Sin confirmar', DISCARDED: 'Descartado',
}
const money = new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', currencyDisplay: 'code' })
const count = new Intl.NumberFormat('es-CO')
const size = 10

function dates(period?: Period) {
  return new URLSearchParams(period ? { desde: period.desde, hasta: period.hastaExclusivo } : {})
}

function Chart({ title, rows, format = count.format }: { title: string; rows: Bar[]; format?: (value: number) => string }) {
  const [selected, select] = useState<Bar['id']>()
  const current = rows.find(row => row.id === selected)
  const max = Math.max(1, ...rows.map(row => row.value))
  return <section className="chart-panel">
    <h2>{title}</h2>
    {rows.length ? <>
      <ul className="chart-bars interactive-report" aria-label={title}>{rows.map(row => <li key={row.id}>
        <button type="button" className="secondary" aria-pressed={selected === row.id} onClick={() => select(row.id)}>
          <span className="bar-label"><strong>{row.label}</strong><span>{format(row.value)}</span></span>
          <span className="bar-track" aria-hidden="true"><span style={{ width: (row.value / max * 100) + '%' }} /></span>
        </button>
      </li>)}</ul>
      {current && <p role="status">{current.label} · {current.detail ?? format(current.value)}</p>}
    </> : <p className="empty-state">No hay datos para esta selección.</p>}
  </section>
}

function Notices({ gym }: { gym: Gym }) {
  const [page, setPage] = useState(0)
  const [estado, filter] = useState('')
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  if (estado) params.set('estado', estado)
  const query = useQuery({
    queryKey: ['gym', gym.slug, 'reports', 'notices', page, estado],
    queryFn: ({ signal }) => tenantRequest<Page<Notice>>(gym.slug, `/reports/notices?${params}`, { signal }),
  })
  return <section className="class-panel">
    <h2>Avisos de vencimiento</h2>
    <p>El sistema envía los avisos automáticamente. Los envíos sin confirmar requieren conciliación antes de cualquier reintento.</p>
    <div className="report-filters"><div><label htmlFor="notice-status">Estado del aviso</label>
      <select id="notice-status" value={estado} onChange={event => { filter(event.target.value); setPage(0) }}>
        <option value="">Todos</option>
        {Object.entries(notices).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></div>
      <button type="button" className="secondary" disabled={query.isFetching} onClick={() => void query.refetch()}>Actualizar avisos</button>
    </div>
    {query.isPending && <p role="status">Cargando avisos…</p>}
    {query.isError && <ProfileProblem gym={gym} error={query.error} fallback="No pudimos consultar los avisos." />}
    {query.isSuccess && <>
      {query.data.items.length ? <ul className="client-list">{query.data.items.map(row => <li key={row.id}><div>
        <strong>Aviso #{row.id} · {notices[row.estado]}</strong>
        <span>Vence {row.vencimiento} · Creado {row.creadoUtc.replace('T', ' ')} UTC</span>
        {row.finalizadoUtc && <span>Finalizado {row.finalizadoUtc.replace('T', ' ')} UTC</span>}
      </div></li>)}</ul> : <p className="empty-state">No hay avisos en este estado.</p>}
      <Pager {...query.data} change={setPage} />
    </>}
  </section>
}

export function Reports({ gym }: { gym: Gym }) {
  if (gym.role !== 'GYM_OWNER' && gym.role !== 'GYM_ADMIN') return <p role="alert">No tienes permiso para consultar reportes.</p>
  return <ManagementReports key={gym.slug} gym={gym} />
}

function ManagementReports({ gym }: { gym: Gym }) {
  const [view, select] = useState<Report>('GROWTH')
  const [period, setPeriod] = useState<Period>()
  const [page, setPage] = useState(0)
  const [order, setOrder] = useState('POPULARITY')
  const [format, setFormat] = useState<Export>('GROWTH')
  const [exportError, setExportError] = useState<unknown>()
  const [downloading, setDownloading] = useState(false)
  const activeDownload = useRef<AbortController>(null)
  useEffect(() => () => activeDownload.current?.abort(), [])

  const prefix = ['gym', gym.slug, 'reports']
  const range = dates(period)
  const metrics = useQuery({
    queryKey: [...prefix, 'dashboard', period],
    queryFn: ({ signal }) => tenantRequest<DashboardData>(gym.slug, `/reports/dashboard?${range}`, { signal }),
  })
  const table = new URLSearchParams(range)
  table.set('page', String(page))
  table.set('size', String(size))
  const report = useQuery({
    queryKey: [...prefix, view, view === 'CLASSES' ? order : period, page],
    queryFn: async ({ signal }) => {
      if (view === 'GROWTH') return { growth: await tenantRequest<Growth>(gym.slug, `/reports/growth?${range}`, { signal }) }
      if (view === 'SUBSCRIPTIONS') return { contracts: await tenantRequest<Contracts>(gym.slug, `/reports/subscriptions?${table}`, { signal }) }
      return { classes: await tenantRequest<Page<ClassRow>>(gym.slug, `/reports/classes?page=${page}&size=${size}&orden=${order}`, { signal }) }
    },
  })
  function apply(value?: Period) { setPeriod(value); setPage(0) }
  async function download() {
    const controller = new AbortController()
    activeDownload.current = controller
    setDownloading(true)
    setExportError(undefined)
    const params = dates(period)
    params.set('tipo', format)
    if (format === 'CLASSES') params.set('orden', order)
    if (format === view && (view === 'CLASSES' || view === 'SUBSCRIPTIONS')) {
      params.set('page', String(page)); params.set('size', String(size))
    }
    try {
      const file = await tenantCsv(gym.slug, `/reports/export?${params}`, controller.signal)
      if (controller.signal.aborted) return
      const url = URL.createObjectURL(file)
      const link = document.createElement('a')
      link.href = url
      link.download = 'ritunex-' + format.toLowerCase() + '.csv'
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 0)
    } catch (error) {
      if (!controller.signal.aborted) setExportError(error)
    } finally {
      if (activeDownload.current === controller) activeDownload.current = null
      if (!controller.signal.aborted) setDownloading(false)
    }
  }

  return <section>
    <header className="client-heading"><h1>Reportes y avisos</h1></header>
    {metrics.isPending && <p role="status">Cargando periodo…</p>}
    {metrics.isError && <ProfileProblem gym={gym} error={metrics.error} fallback="No pudimos consultar el periodo." />}
    {metrics.data && <DashboardPeriod key={metrics.data.periodo.desde + '/' + metrics.data.periodo.hastaExclusivo}
      data={metrics.data} apply={apply} reset={() => apply()} />}
    <div className="class-views" role="group" aria-label="Tipo de reporte">
      {(Object.keys(labels) as Report[]).map(type =>
        <button type="button" className="secondary" key={type} aria-pressed={view === type} onClick={() => {
          select(type); setFormat(type); setPage(0)
        }}>{labels[type]}</button>)}
    </div>
    {view === 'CLASSES' && <div className="report-filters"><div><label htmlFor="class-sort">Orden de clases</label>
      <select id="class-sort" value={order} onChange={event => { setOrder(event.target.value); setPage(0) }}>
        <option value="POPULARITY">Inscripciones</option><option value="OCCUPANCY">Ocupación</option>
      </select></div></div>}
    {report.isPending && <p role="status">Cargando reporte…</p>}
    {report.isError && <><ProfileProblem gym={gym} error={report.error} fallback="No pudimos consultar este reporte." />
      <button className="secondary" onClick={() => void report.refetch()}>Reintentar reporte</button></>}
    {report.isSuccess && report.data.growth && <Chart title="Altas por mes" rows={report.data.growth.meses.map(row => ({
      id: row.mes, label: row.mes, value: row.sociosRegistrados,
    }))} />}
    {report.isSuccess && report.data.contracts && <>
      <h2>Suscripciones al corte actual</h2>
      <dl className="gym-grid">{Object.entries({ vigentes: 'Vigentes', vencidas: 'Vencidas', canceladas: 'Canceladas', proximas: 'Próximas a vencer (5 días)' })
        .map(([key, label]) => <div className="metric" key={key}><dt>{label}</dt>
          <dd>{count.format(report.data.contracts!.estados[key as keyof Contracts['estados']])}</dd></div>)}</dl>
      <p>Los importes por plan corresponden a contratos iniciados en el periodo. Los cobros y saldos se muestran por separado.</p>
      {metrics.isSuccess && <p>Importe contratado total · <strong>{money.format(metrics.data.importeContratadoCop)}</strong></p>}
      <Chart title="Importes contratados por plan" format={money.format} rows={report.data.contracts.planes.items.map(row => ({
        id: row.planId, label: row.nombre, value: row.importeContratadoCop, detail: count.format(row.contratos) + ' contratos',
      }))} />
      <Pager {...report.data.contracts.planes} change={setPage} />
      {metrics.isSuccess && <LedgerSummary gym={gym} period={metrics.data.periodo} csv />}
    </>}
    {report.isSuccess && report.data.classes && <>
      <p>Ocupación actual de las clases recurrentes del gimnasio.</p>
      <Chart title={order === 'POPULARITY' ? 'Popularidad por clase' : 'Ocupación por clase'}
        format={order === 'POPULARITY' ? count.format : value => count.format(value) + ' %'}
        rows={report.data.classes.items.map(row => ({
          id: row.claseId, label: row.clase + ' · ' + row.diaSemana + ' ' + row.hora,
          value: order === 'POPULARITY' ? row.inscritos : row.ocupacionPorcentaje,
          detail: row.inscritos + '/' + row.capacidad + ' plazas · ' + row.ocupacionPorcentaje + ' %',
        }))} />
      <Pager {...report.data.classes} change={setPage} />
    </>}
    <div className="report-filters"><div><label htmlFor="report-export">Reporte CSV</label>
      <select id="report-export" value={format} onChange={event => setFormat(event.target.value as Export)}>
        {Object.entries({ DASHBOARD: 'Resumen', ...labels, PLANS: 'Distribución de planes' }).map(([value, label]) =>
          <option key={value} value={value}>{label}</option>)}
      </select></div>
      <button type="button" className="secondary" disabled={downloading} onClick={() => void download()}>
        {downloading ? 'Preparando CSV…' : 'Descargar CSV'}
      </button>
    </div>
    <p>Los reportes paginados exportan la página visible o, si se elige otro reporte, hasta 100 filas de su primera página.</p>
    {exportError != null && <ProfileProblem gym={gym} error={exportError} fallback="No pudimos descargar el CSV." />}
    <Notices gym={gym} />
  </section>
}
