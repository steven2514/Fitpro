import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, useLocation } from 'react-router'
import type { Gym } from '../../api/auth'
import { Pager } from '../../shared/profiles'
import { classKeys, days, listClasses, type ClassFilter, type Scheduled } from './api'
import { ClassProblem, classPath, dayLabel, managesClasses } from './shared'

export function Capacity({ entry }: { entry: Scheduled }) {
  return <div className="class-capacity">
    <span>{entry.cuposDisponibles === 0 ? 'Sin cupos' : `${entry.cuposDisponibles} ${entry.cuposDisponibles === 1 ? 'cupo' : 'cupos'}`}</span>
    <meter min={0} max={entry.capacidad} value={entry.inscritos} aria-label="Ocupación" />
    <small>{entry.inscritos}/{entry.capacidad} inscritos</small>
  </div>
}

function ScheduleItem({ entry, gym, showDay }: { entry: Scheduled; gym: Gym; showDay?: boolean }) {
  return <li>
    <Link className="class-card" to={`${classPath(gym)}/${entry.id}`}>
      <small>{showDay ? `${dayLabel(entry.diaSemana)} · ` : ''}<time>{entry.hora.slice(0, 5)}</time> · {entry.duracionMinutos} min</small>
      <strong>{entry.nombre}</strong>
      <span>{entry.entrenador || 'Sin entrenador asignado'}</span>
      <Capacity entry={entry} />
    </Link>
  </li>
}

export function WeeklySchedule({ gym, entries, day, hideEmpty = false }: {
  gym: Gym; entries: Scheduled[]; day?: ClassFilter['day']; hideEmpty?: boolean
}) {
  return <div className="weekly-classes" aria-label="Horario semanal">
    {days.filter(([code]) => !day || day === code).map(([code, label]) => {
      const items = entries.filter(row => row.diaSemana === code)
      if (hideEmpty && !items.length) return null
      return <section key={code} aria-label={label} className="calendar-day"><h2>{label}</h2>
        {items.length ? <ul>{items.map(entry => <ScheduleItem key={entry.id} entry={entry} gym={gym} />)}</ul>
          : <p className="empty-state">Sin clases en esta página.</p>}
      </section>
    })}
  </div>
}

export function Schedule({ gym }: { gym: Gym }) {
  const location = useLocation()
  const [calendar, setCalendar] = useState(true)
  const [filter, setFilter] = useState<ClassFilter>({ q: '', day: '', available: false, page: 0, size: 56 })
  const schedule = useQuery({
    queryKey: [...classKeys.all(gym.slug), 'list', filter],
    queryFn: ({ signal }) => listClasses(gym.slug, filter, signal),
  })
  function view(weekly: boolean) {
    if (weekly !== calendar) {
      setCalendar(weekly)
      setFilter(current => ({ ...current, page: 0, size: weekly ? 56 : 10 }))
    }
  }
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setFilter(current => ({ ...current, q: String(form.get('q')).trim(),
      day: String(form.get('day')) as ClassFilter['day'], available: form.has('available'), page: 0 }))
  }
  return <section>
    <header className="client-title"><h1>{gym.role === 'TRAINER' ? 'Mis clases' : 'Clases'}</h1>
      {managesClasses(gym) && <Link to="nueva" className="primary action-link">Crear clase</Link>}
    </header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <div className="class-views" role="group" aria-label="Vista de clases">
      <button type="button" className="secondary" aria-pressed={calendar} onClick={() => view(true)}>Calendario semanal</button>
      <button type="button" className="secondary" aria-pressed={!calendar} onClick={() => view(false)}>Listado</button>
    </div>
    <form className="client-filters class-filters" onSubmit={search}>
      <div><label htmlFor="class-search">Buscar clase</label><input id="class-search" name="q" type="search"
        maxLength={100} placeholder="Clase, descripción o entrenador" /></div>
      <div><label htmlFor="class-day">Día</label><select id="class-day" name="day">
        <option value="">Todos</option>{days.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></div>
      <label className="class-check"><input type="checkbox" name="available" /> Con cupos</label>
      <button className="secondary">Aplicar filtros</button>
    </form>
    {schedule.isPending && <p role="status">Cargando clases…</p>}
    {schedule.isError && <><ClassProblem error={schedule.error} gym={gym} fallback="No pudimos cargar los horarios." />
      <button className="secondary" onClick={() => void schedule.refetch()}>Reintentar</button></>}
    {schedule.isSuccess && <>
      <p className="client-count">{schedule.data.total} {schedule.data.total === 1 ? 'clase' : 'clases'} · {gym.timeZone}</p>
      {schedule.data.items.length === 0 ? <p className="empty-state">No hay clases en esta página.</p> : calendar ?
        <WeeklySchedule gym={gym} entries={schedule.data.items} day={filter.day} />
        : <ul className="class-schedule-list" aria-label="Listado de clases">
          {schedule.data.items.map(entry => <ScheduleItem key={entry.id} entry={entry} gym={gym} showDay />)}
        </ul>}
      <Pager {...schedule.data} change={page => setFilter(current => ({ ...current, page }))} />
    </>}
  </section>
}
