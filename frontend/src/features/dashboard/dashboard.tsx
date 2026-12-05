import { useState, type FormEvent } from 'react'
import { CalendarDays, CreditCard, Dumbbell, Users } from 'lucide-react'

export interface Period {
  desde: string
  hastaExclusivo: string
}

export interface DashboardData {
  fechaLocal: string
  zonaHoraria: string
  periodo: Period
  sociosActivos: number
  entrenadoresActivos: number
  suscripcionesVigentes: number
  vencimientosProximos: number
  clases: number
  inscritos: number
  capacidad: number
  ocupacionPorcentaje: number
  importeContratadoCop: number
}

const number = new Intl.NumberFormat('es-CO')
const pesos = new Intl.NumberFormat('es-CO', {
  style: 'currency', currency: 'COP', maximumFractionDigits: 2,
})

function shiftDate(date: string, days: number) {
  const utc = new Date(`${date}T00:00:00Z`)
  utc.setUTCDate(utc.getUTCDate() + days)
  return utc.toISOString().slice(0, 10)
}

export function DashboardPeriod({ data, apply, reset }: {
  data: DashboardData
  apply: (period: Period) => void
  reset: () => void
}) {
  const [error, setError] = useState('')
  const lastDay = shiftDate(data.periodo.hastaExclusivo, -1)

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const desde = String(form.get('desde'))
    const hasta = String(form.get('hasta'))
    if (desde > hasta) {
      setError('La fecha final debe ser igual o posterior a la inicial.')
      return
    }
    const hastaExclusivo = shiftDate(hasta, 1)
    const days = (Date.parse(hastaExclusivo) - Date.parse(desde)) / 86_400_000
    if (days > 366) {
      setError('Selecciona un periodo de hasta 366 días.')
      return
    }
    setError('')
    apply({ desde, hastaExclusivo })
  }

  return <section aria-labelledby="period-title">
    <h2 id="period-title">Periodo de altas e importe contratado</h2>
    <form className="report-filters" onSubmit={submit}>
      <div><label htmlFor="report-from">Desde</label>
        <input id="report-from" name="desde" type="date" required min="1000-01-01"
          max={data.fechaLocal} defaultValue={data.periodo.desde} /></div>
      <div><label htmlFor="report-until">Hasta</label>
        <input id="report-until" name="hasta" type="date" required min="1000-01-01"
          max={data.fechaLocal} defaultValue={lastDay} /></div>
      <button className="primary">Aplicar</button>
      <button type="button" className="secondary" onClick={event => {
        event.currentTarget.form?.reset()
        setError('')
        reset()
      }}>Restablecer</button>
    </form>
    {error && <p className="notice" role="alert">{error}</p>}
  </section>
}

export function DashboardMetrics({ data }: { data: DashboardData }) {
  return <>
    <p className="report-date">Corte del gimnasio · <time dateTime={data.fechaLocal}>{data.fechaLocal}</time> · {data.zonaHoraria}</p>
    <section aria-labelledby="operations-title">
      <h2 id="operations-title">Operación del gimnasio</h2>
      <dl className="gym-grid">
        <div className="metric"><Users size={20} /><dt>Socios activos</dt><dd>{number.format(data.sociosActivos)}</dd></div>
        <div className="metric"><Dumbbell size={20} /><dt>Entrenadores activos</dt><dd>{number.format(data.entrenadoresActivos)}</dd></div>
        <div className="metric"><CreditCard size={20} /><dt>Suscripciones vigentes</dt><dd>{number.format(data.suscripcionesVigentes)}</dd></div>
        <div className="metric"><CalendarDays size={20} /><dt>Vencimientos en 5 días</dt><dd>{number.format(data.vencimientosProximos)}</dd></div>
        <div className="metric"><CalendarDays size={20} /><dt>Clases</dt><dd>{number.format(data.clases)}</dd></div>
        <div className="metric"><Users size={20} /><dt>Ocupación</dt><dd>{number.format(data.ocupacionPorcentaje)} %</dd>
          <dd className="metric-note">{number.format(data.inscritos)} inscripciones · {number.format(data.capacidad)} plazas</dd></div>
      </dl>
    </section>
    <section aria-labelledby="contracted-title">
      <h2 id="contracted-title">Importe contratado</h2>
      <p className="metric report-total">{pesos.format(data.importeContratadoCop)} <small>COP</small></p>
    </section>
  </>
}
