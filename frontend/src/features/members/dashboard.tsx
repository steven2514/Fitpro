
import { useQuery } from '@tanstack/react-query'
import { Activity, CalendarDays, Dumbbell, Salad, UserRound } from 'lucide-react'
import { Link } from 'react-router'
import { gymKeys, type Gym } from '../../api/auth'
import { ApiError, tenantRequest } from '../../api/http'
import { membershipLabels, ProfileProblem, type Membership } from '../../shared/profiles'
import type { Scheduled } from '../classes/api'
import { classPath } from '../classes/shared'
import { foodList, key, measurements } from '../wellness/api'
import { workoutKeys, workouts } from '../workouts/api'
import { workoutPath } from '../workouts/shared'

interface Subscription {
  id: number
  plan: string
  beneficios: string | null
  beneficiosContratados: string | null
  beneficiosRegistrados: boolean
  incluyeClases: boolean
  fechaFin: string
  diasRestantes: number
  proximaAVencer: boolean
}

interface Dashboard {
  nombre: string
  suscripcion: Subscription | null
  proximas: { fecha: string; clase: Scheduled }[]
}

interface Profile {
  nombre: string
  apellido: string
  email: string
  telefono: string | null
  fechaRegistro: string
  estadoMembresia: Membership
}

const root = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}`
const date = new Intl.DateTimeFormat('es-CO', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })
const number = new Intl.NumberFormat('es-CO', { maximumFractionDigits: 2 })
const formatDate = (iso: string) => date.format(new Date(iso + 'T00:00:00Z'))
const quickLinks = [
  ['rutinas', 'Mis rutinas', Dumbbell],
  ['clases', 'Clases', CalendarDays],
  ['nutricion', 'Alimentación', Salad],
  ['progreso', 'Mi progreso', Activity],
] as const

function SnapshotProblem({ error, gym, retry }: { error: unknown; gym: Gym; retry: () => void }) {
  const noProfile = error instanceof ApiError && error.status === 404
  return <>
    <ProfileProblem error={error} gym={gym} fallback={noProfile
      ? 'Tu cuenta todavía no está vinculada a un perfil de socio en este gimnasio.'
      : 'No pudimos cargar esta información.'} />
    {!noProfile && <button className="secondary" onClick={retry}>Reintentar</button>}
  </>
}

function MemberSubscription({ gym, data }: { gym: Gym; data: Subscription | null }) {
  return <section className="class-panel member-plan">
    <h2>Mi suscripción</h2>
    {data ? <>
      <p className="member-status">Vigente</p>
      <p className="member-plan-name">{data.plan}</p>
      <p><strong>{data.diasRestantes} {data.diasRestantes === 1 ? 'día restante' : 'días restantes'}</strong>
        {' · '}Vence el <time dateTime={data.fechaFin}>{formatDate(data.fechaFin)}</time></p>
      {data.proximaAVencer && <p className="member-expiry">Tu suscripción está próxima a vencer. Consulta con tu gimnasio para renovarla.</p>}
      <p>{data.incluyeClases ? 'Incluye acceso a clases' : 'El plan contratado no incluye acceso a clases'}</p>
      <p className="plan-benefits"><strong>Beneficios contratados</strong>{' · '}
        {data.beneficiosRegistrados ? data.beneficiosContratados || 'Sin beneficios adicionales' : 'Sin registro histórico'}</p>
      {data.beneficios && <p className="plan-benefits"><strong>Catálogo actual</strong>{' · '}<span>{data.beneficios}</span></p>}
      <Link className="secondary action-link" to={`${root(gym)}/suscripciones/${data.id}`}>Ver mi suscripción</Link>
    </> : <>
      <p className="empty-state">No tienes una suscripción vigente.</p>
      <Link className="secondary action-link" to={root(gym) + '/suscripciones'}>Ver mis suscripciones</Link>
    </>}
  </section>
}

function Previews({ gym }: { gym: Gym }) {
  const routine = useQuery({
    queryKey: [...workoutKeys.all(gym.slug), 'member-preview'], gcTime: 0,
    queryFn: ({ signal }) => workouts(gym.slug, '', '', 0, signal),
  })
  const progress = useQuery({
    queryKey: [...key(gym.slug), 'measurements', 'member-preview'], gcTime: 0,
    queryFn: ({ signal }) => measurements(gym.slug, 0, signal),
  })
  const nutrition = useQuery({
    queryKey: [...key(gym.slug), 'nutrition', 'member-preview'], gcTime: 0,
    queryFn: ({ signal }) => foodList(gym.slug, 0, signal),
  })
  const denied = [routine, progress, nutrition].find(q => q.error instanceof ApiError && [401, 403, 409].includes(q.error.status))
  if (denied) return <SnapshotProblem gym={gym} error={denied.error} retry={() => void denied.refetch()} />
  const latest = progress.data?.items[0]
  return <div className="member-grid">
    <section className="class-panel">
      <h2>Rutinas asignadas</h2>
      {routine.isPending && <p role="status">Cargando rutinas…</p>}
      {routine.isError && <SnapshotProblem gym={gym} error={routine.error} retry={() => void routine.refetch()} />}
      {routine.isSuccess && (routine.data.items.length ? <ul className="client-list">
        {routine.data.items.slice(0, 3).map(row => <li key={row.id}><Link to={`${workoutPath(gym)}/${row.id}#ejercicios`}>
          <strong>{row.nombre}</strong>{row.nivel && <span>{row.nivel}</span>}
          <span>Ver ejercicios</span>
        </Link></li>)}
      </ul> : <p className="empty-state">Aún no tienes rutinas asignadas.</p>)}
      <Link to={workoutPath(gym)} className="member-text-link">Todas mis rutinas</Link>
    </section>
    <section className="class-panel">
      <h2>Evolución física</h2>
      {progress.isPending && <p role="status">Cargando progreso…</p>}
      {progress.isError && <SnapshotProblem gym={gym} error={progress.error} retry={() => void progress.refetch()} />}
      {progress.isSuccess && (latest ? <>
        <p>Última medición · <time dateTime={latest.fecha}>{formatDate(latest.fecha)}</time></p>
        <dl className="client-facts member-progress">
          <div><dt>Peso</dt><dd>{number.format(latest.pesoKg)} kg</dd></div>
          <div><dt>IMC</dt><dd>{number.format(latest.imc)}</dd></div>
          {latest.cambioPesoKg != null && <div><dt>Cambio desde la medición anterior</dt>
            <dd>{latest.cambioPesoKg > 0 ? '+' : ''}{number.format(latest.cambioPesoKg)} kg</dd></div>}
        </dl>
      </> : <p className="empty-state">Aún no has registrado mediciones.</p>)}
      <Link to={root(gym) + '/progreso'} className="member-text-link">Ver mi evolución</Link>
    </section>
    <section className="class-panel">
      <h2>Recomendaciones nutricionales</h2>
      {nutrition.isPending && <p role="status">Cargando recomendaciones…</p>}
      {nutrition.isError && <SnapshotProblem gym={gym} error={nutrition.error} retry={() => void nutrition.refetch()} />}
      {nutrition.isSuccess && (nutrition.data.items.length ? <ul className="client-list">
        {nutrition.data.items.slice(0, 2).map(row => <li key={row.id}><div>
          <strong>{row.tipoComida} · {number.format(row.calorias)} kcal</strong>
          {row.descripcion && <span>{row.descripcion}</span>}
        </div></li>)}
      </ul> : <p className="empty-state">Aún no tienes recomendaciones.</p>)}
      <Link to={root(gym) + '/nutricion'} className="member-text-link">Ver mi alimentación</Link>
    </section>
  </div>
}

export function MemberHome({ gym }: { gym: Gym }) {
  const summary = useQuery({
    queryKey: [...gymKeys.dashboard(gym.slug), 'member'], gcTime: 0,
    queryFn: ({ signal }) => tenantRequest<Dashboard>(gym.slug, '/clients/me/dashboard', { signal }),
  })
  return <section className="member-home">
    <header className="member-hero">
      <h1>{summary.isSuccess ? `Hola, ${summary.data.nombre}` : 'Mi inicio'}</h1>
      <Link className="member-profile-link" to={root(gym) + '/mi-perfil'}><UserRound size={20} aria-hidden="true" />Mi perfil</Link>
    </header>
    <nav className="member-shortcuts" aria-label="Accesos rápidos del socio">
      {quickLinks.map(([path, label, Icon]) => <Link key={path} to={`${root(gym)}/${path}`}>
        <Icon size={22} aria-hidden="true" />{label}
      </Link>)}
    </nav>
    {summary.isPending && <p role="status">Cargando tu inicio…</p>}
    {summary.isError && <SnapshotProblem gym={gym} error={summary.error} retry={() => void summary.refetch()} />}
    {summary.isSuccess && <>
      <div className="member-grid member-grid-featured">
        <MemberSubscription gym={gym} data={summary.data.suscripcion} />
        <section className="class-panel">
          <h2>Mis próximas clases</h2>
          {summary.data.proximas.length ? <ul className="client-list" aria-label="Clases inscritas">
            {summary.data.proximas.map(({ fecha, clase }) => <li key={clase.id}>
              <Link to={`${classPath(gym)}/${clase.id}`}><strong>{clase.nombre}</strong>
                <span><time dateTime={fecha}>{formatDate(fecha)}</time> · {clase.hora.slice(0, 5)}</span>
                <span>{clase.duracionMinutos} min</span>
              </Link>
            </li>)}
          </ul> : <p className="empty-state">No tienes inscripciones próximas.</p>}
          <Link className="member-text-link" to={classPath(gym)}>Explorar clases</Link>
        </section>
      </div>
      <Previews gym={gym} />
    </>}
  </section>
}

export function MemberProfile({ gym }: { gym: Gym }) {
  const profile = useQuery({
    queryKey: ['gym', gym.slug, 'clients', 'detail', 'me'], gcTime: 0,
    queryFn: ({ signal }) => tenantRequest<Profile>(gym.slug, '/clients/me', { signal }),
  })
  return <section>
    <header className="client-heading"><Link to={root(gym)}>Mi inicio</Link><h1>Mi perfil</h1></header>
    {profile.isPending && <p role="status">Cargando tu perfil…</p>}
    {profile.isError && <SnapshotProblem gym={gym} error={profile.error} retry={() => void profile.refetch()} />}
    {profile.isSuccess && <section className="class-panel">
      <h2>{profile.data.nombre} {profile.data.apellido}</h2>
      <dl className="client-facts">
        <div><dt>Correo electrónico</dt><dd>{profile.data.email}</dd></div>
        <div><dt>Teléfono</dt><dd>{profile.data.telefono || 'Sin registrar'}</dd></div>
        <div><dt>Membresía</dt><dd>{membershipLabels[profile.data.estadoMembresia]}</dd></div>
        <div><dt>Fecha de registro</dt><dd><time dateTime={profile.data.fechaRegistro}>{formatDate(profile.data.fechaRegistro)}</time></dd></div>
      </dl>
      <h2>Privacidad del progreso</h2>
      <Link className="secondary action-link" to={root(gym) + '/progreso/consentimiento'}>Gestionar consentimiento</Link>
    </section>}
  </section>
}
