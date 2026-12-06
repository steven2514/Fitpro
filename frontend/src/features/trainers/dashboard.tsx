
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { CalendarDays, ClipboardList, Dumbbell, Users } from 'lucide-react'
import { Link } from 'react-router'
import { gymKeys, type Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { Pager, ProfileProblem } from '../../shared/profiles'
import { classKeys, listClasses, type ClassFilter } from '../classes/api'
import { WeeklySchedule } from '../classes/schedule'
import { classPath } from '../classes/shared'
import { workoutPath } from '../workouts/shared'
import { WorkoutResults } from '../workouts/workouts'
import { getStudents, getTrainer, getTrainerDashboard, trainerKeys } from './api'

const root = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}`
const date = new Intl.DateTimeFormat('es-CO', { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC' })
const count = new Intl.NumberFormat('es-CO')
const indicators = [
  ['alumnos', 'Alumnos autorizados', Users],
  ['clases', 'Clases asignadas', CalendarDays],
  ['inscripciones', 'Inscripciones en mis clases', ClipboardList],
  ['rutinas', 'Rutinas asignadas', Dumbbell],
] as const

function Problem({ gym, error, retry }: { gym: Gym; error: unknown; retry: () => void }) {
  const unlinked = error instanceof ApiError && error.status === 404
  return <>
    <ProfileProblem gym={gym} error={error} fallback={unlinked
      ? 'Tu cuenta todavía no tiene un perfil de entrenador asociado en este gimnasio.'
      : 'No pudimos cargar esta sección.'} />
    {!unlinked && <button type="button" className="secondary" onClick={retry}>Reintentar</button>}
  </>
}

function Agenda({ gym }: { gym: Gym }) {
  const [page, setPage] = useState(0)
  const filter: ClassFilter = { q: '', day: '', available: false, page, size: 14 }
  const agenda = useQuery({
    queryKey: [...classKeys.all(gym.slug), 'list', filter],
    queryFn: ({ signal }) => listClasses(gym.slug, filter, signal),
  })
  return <section>
    <h2>Agenda semanal</h2>
    {agenda.isPending && <p role="status">Cargando agenda…</p>}
    {agenda.isError && <Problem gym={gym} error={agenda.error} retry={() => void agenda.refetch()} />}
    {agenda.isSuccess && <>
      {agenda.data.items.length ? <WeeklySchedule gym={gym} entries={agenda.data.items} hideEmpty />
        : <p className="empty-state">No hay clases asignadas en esta página.</p>}
      <Pager {...agenda.data} change={setPage} />
    </>}
  </section>
}

export function TrainerHome({ gym }: { gym: Gym }) {
  const dashboard = useQuery({
    queryKey: [...gymKeys.dashboard(gym.slug), 'trainer'],
    queryFn: ({ signal }) => getTrainerDashboard(gym.slug, signal),
    staleTime: 0,
    refetchInterval: 60_000,
  })
  return <section className="trainer-home">
    <header className="client-heading"><h1>Panel del entrenador</h1></header>
    <nav className="client-actions trainer-actions" aria-label="Accesos rápidos">
      <Link className="primary action-link" to={root(gym) + '/alumnos'}>Mis alumnos</Link>
      <Link className="secondary action-link" to={classPath(gym)}>Mis clases</Link>
      <Link className="secondary action-link" to={workoutPath(gym) + '/nueva'}>Crear rutina</Link>
      <Link className="secondary action-link" to={root(gym) + '/entrenadores/mi-perfil'}>Mi ficha</Link>
    </nav>
    {dashboard.isPending && <p role="status">Cargando tu panel…</p>}
    {dashboard.isError && <Problem gym={gym} error={dashboard.error} retry={() => void dashboard.refetch()} />}
    {dashboard.isSuccess && <>
      <dl className="gym-grid trainer-metrics" aria-label="Indicadores del entrenador">
        {indicators.map(([key, label, Icon]) => <div className="metric" key={key}>
          <Icon size={20} aria-hidden="true" /><dt>{label}</dt><dd>{count.format(dashboard.data[key])}</dd>
        </div>)}
      </dl>
      <section className="class-panel">
        <h2>Próximas clases</h2>
        <p className="report-date">Horario local · {gym.timeZone}</p>
        {dashboard.data.proximas.length ? <ul className="client-list" aria-label="Próximas clases">
          {dashboard.data.proximas.map(({ fecha, clase }) => <li key={clase.id}>
            <Link to={`${classPath(gym)}/${clase.id}`}>
              <strong>{clase.nombre}</strong>
              <span><time dateTime={fecha}>{date.format(new Date(fecha + 'T00:00:00Z'))}</time> · {clase.hora.slice(0, 5)}</span>
              <span>{clase.inscritos}/{clase.capacidad} inscritos</span>
            </Link>
          </li>)}
        </ul> : <p className="empty-state">Aún no tienes próximas clases asignadas.</p>}
      </section>
      <Agenda gym={gym} />
    </>}
  </section>
}

export function TrainerStudents({ gym }: { gym: Gym }) {
  const [page, setPage] = useState(0)
  const [expanded, setExpanded] = useState<number>()
  const trainer = useQuery({
    queryKey: trainerKeys.detail(gym.slug, 'me'),
    queryFn: ({ signal }) => getTrainer(gym.slug, 'me', signal),
  })
  const id = trainer.isSuccess ? trainer.data.id : undefined
  const students = useQuery({
    queryKey: ['gym', gym.slug, 'trainers', 'detail', id, 'students', page],
    queryFn: ({ signal }) => {
      if (id === undefined) throw new Error('Falta el perfil de entrenador')
      return getStudents(gym.slug, id, page, signal)
    },
    enabled: id !== undefined,
  })
  return <section>
    <header className="client-title">
      <h1>Mis alumnos</h1>
      <Link className="primary action-link" to={workoutPath(gym) + '/nueva'}>Crear rutina</Link>
    </header>
    <p>Los alumnos de tus clases con membresía activa aparecen aquí. El socio controla el acceso a su progreso físico.</p>
    {(trainer.isPending || id !== undefined && students.isPending) && <p role="status">Cargando alumnos…</p>}
    {trainer.isError && <Problem gym={gym} error={trainer.error} retry={() => void trainer.refetch()} />}
    {students.isError && <Problem gym={gym} error={students.error} retry={() => void students.refetch()} />}
    {trainer.isSuccess && students.isSuccess && <>
      {students.data.items.length ? <ul className="trainer-students" aria-label="Alumnos autorizados">
        {students.data.items.map(row => <li className="class-panel" key={row.id}>
          <h2>{row.nombre} {row.apellido}</h2>
          <div className="client-actions trainer-actions">
            <button type="button" className="secondary" aria-expanded={expanded === row.id}
              onClick={() => setExpanded(expanded === row.id ? undefined : row.id)}>
              {expanded === row.id ? 'Cerrar rutinas' : 'Consultar rutinas'}
            </button>
            <Link className="secondary action-link" to={`${root(gym)}/progreso/compartido/${row.id}`}>Consultar progreso</Link>
          </div>
          {expanded === row.id && <div className="billing-history"><WorkoutResults gym={gym} client={row.id} /></div>}
        </li>)}
      </ul> : <p className="empty-state">No hay alumnos autorizados en esta página.</p>}
      <Pager {...students.data} change={value => { setPage(value); setExpanded(undefined) }} />
    </>}
  </section>
}
