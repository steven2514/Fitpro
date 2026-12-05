import { useState } from 'react'
import { tenantRequest } from '../../api/http'
import type { Period } from './dashboard'

interface CountPage<T> { items: T[]; total: number }
interface Growth { meses: { mes: string; sociosRegistrados: number }[] }
interface Plan { planId: number; plan: string; suscripcionesVigentes: number }
interface ClassReport { claseId: number; clase: string; inscritos: number; capacidad: number; ocupacionPorcentaje: number }

const pageSize = 6
const quantity = new Intl.NumberFormat('es-CO')
const month = new Intl.DateTimeFormat('es-CO', { month: 'short', year: 'numeric', timeZone: 'UTC' })

export async function reportCharts(tenant: string, period: Period, plansPage: number, classesPage: number, signal: AbortSignal) {
  const dates = new URLSearchParams({ desde: period.desde, hasta: period.hastaExclusivo })
  const [growth, plans, classes] = await Promise.all([
    tenantRequest<Growth>(tenant, `/reports/growth?${dates}`, { signal }),
    tenantRequest<CountPage<Plan>>(tenant, `/reports/plans?page=${plansPage}&size=${pageSize}`, { signal }),
    tenantRequest<CountPage<ClassReport>>(tenant, `/reports/classes?page=${classesPage}&size=${pageSize}`, { signal }),
  ])
  return { growth, plans, classes }
}

interface Bar { id: string | number; label: string; value: number; detail?: string }

function Bars({ title, rows, limit, empty }: { title: string; rows: Bar[]; limit?: number; empty: string }) {
  const maximum = limit ?? Math.max(1, ...rows.map(row => row.value))
  return <>
    <h2>{title}</h2>
    {rows.length === 0 ? <p className="empty-state">{empty}</p> : <ul className="chart-bars" aria-label={title}>
      {rows.map(row => <li key={row.id}>
        <div className="bar-label"><strong>{row.label}</strong><span>{row.detail ?? quantity.format(row.value)}</span></div>
        <div className="bar-track" aria-hidden="true"><div style={{ width: `${Math.min(100, row.value / maximum * 100)}%` }} /></div>
      </li>)}
    </ul>}
  </>
}

function Pager({ page, total, change, label }: { page: number; total: number; change: (page: number) => void; label: string }) {
  const pages = Math.ceil(total / pageSize)
  if (pages <= 1 && page === 0) return null
  return <nav className="report-pager" aria-label={label}>
    <button className="secondary" disabled={page === 0} onClick={() => change(page - 1)}>Anterior</button>
    <span>Página {page + 1} de {Math.max(1, pages)}</span>
    <button className="secondary" disabled={page + 1 >= pages} onClick={() => change(page + 1)}>Siguiente</button>
  </nav>
}

export function useChartPages() {
  const [plansPage, changePlans] = useState(0)
  const [classesPage, changeClasses] = useState(0)
  return { plansPage, classesPage, changePlans, changeClasses }
}

export function DashboardCharts({ charts, pages }: {
  charts: Awaited<ReturnType<typeof reportCharts>>
  pages: ReturnType<typeof useChartPages>
}) {
  return <section className="report-charts" aria-label="Gráficos del gimnasio">
    <article className="chart-panel">
      <Bars title="Altas de socios por mes" empty="No hubo altas en este periodo." rows={charts.growth.meses.map(row => ({
        id: row.mes, label: month.format(new Date(`${row.mes}-01T00:00:00Z`)), value: row.sociosRegistrados,
      }))} />
    </article>
    <article className="chart-panel">
      <Bars title="Suscripciones vigentes por plan" empty="No hay planes en esta página." rows={charts.plans.items.map(row => ({
        id: row.planId, label: row.plan, value: row.suscripcionesVigentes,
      }))} />
      <Pager label="Páginas de planes" page={pages.plansPage} total={charts.plans.total} change={pages.changePlans} />
    </article>
    <article className="chart-panel">
      <Bars title="Ocupación por clase" empty="No hay clases en esta página." limit={100} rows={charts.classes.items.map(row => ({
        id: row.claseId, label: row.clase, value: row.ocupacionPorcentaje,
        detail: `${quantity.format(row.ocupacionPorcentaje)} % · ${row.inscritos}/${row.capacidad}`,
      }))} />
      <Pager label="Páginas de clases" page={pages.classesPage} total={charts.classes.total} change={pages.changeClasses} />
    </article>
  </section>
}
