import { RelatedWorkouts } from '../workouts/workouts'
import { useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, Route, Routes, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { ConfirmProfileRemoval, membershipLabels, Pager, ProfileProblem, useProfileChanges, type Membership } from '../../shared/profiles'
import { createTrainer, deleteTrainer, editTrainer, getClasses, getStudents, getTrainer,
  inviteTrainer, listTrainers, trainerKeys, type Trainer, type TrainerFields } from './api'

const base = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/entrenadores`
const manages = (gym: Gym) => gym.role === 'GYM_OWNER' || gym.role === 'GYM_ADMIN'

function TrainersList({ gym }: { gym: Gym }) {
  const location = useLocation()
  const [filter, setFilter] = useState<{ q: string; status: Membership | ''; page: number }>({ q: '', status: '', page: 0 })
  const trainers = useQuery({
    queryKey: [...trainerKeys.all(gym.slug), 'list', filter],
    queryFn: ({ signal }) => listTrainers(gym.slug, filter.q, filter.status, filter.page, signal),
  })
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setFilter({ page: 0, q: String(form.get('q')).trim(), status: String(form.get('status')) as Membership | '' })
  }
  return <section>
    <header className="client-title"><h1>Entrenadores</h1><div className="client-actions">
      <Link to="invitar" className="secondary action-link">Invitar entrenador</Link>
      <Link to="nuevo" className="primary action-link">Registrar perfil</Link>
    </div></header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <form className="client-filters" onSubmit={search}>
      <div><label htmlFor="trainer-search">Buscar entrenador</label>
        <input id="trainer-search" name="q" type="search" maxLength={100} placeholder="Nombre, especialidad o correo" /></div>
      <div><label htmlFor="trainer-status">Membresía</label><select id="trainer-status" name="status">
        <option value="">Todas</option>
        {Object.entries(membershipLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    {trainers.isPending && <p role="status">Cargando entrenadores…</p>}
    {trainers.isError && <><ProfileProblem error={trainers.error} gym={gym} fallback="No pudimos cargar los entrenadores." />
      <button className="secondary" onClick={() => void trainers.refetch()}>Reintentar</button></>}
    {trainers.isSuccess && <>
      <p className="client-count">Total: {trainers.data.total}</p>
      {trainers.data.items.length === 0 ? <p className="empty-state">No hay entrenadores en esta página.</p> :
        <ul className="client-list" aria-label="Listado de entrenadores">{trainers.data.items.map(row => <li key={row.id}>
          <Link to={String(row.id)}><strong>{row.nombre}</strong><span>{row.especialidad || 'Sin especialidad'}</span>
            <span className="member-status">{membershipLabels[row.estadoMembresia]}</span></Link>
        </li>)}</ul>}
      <Pager {...trainers.data} change={page => setFilter({ ...filter, page })} />
    </>}
  </section>
}

const days: Record<string, string> = {
  MONDAY: 'Lunes', TUESDAY: 'Martes', WEDNESDAY: 'Miércoles', THURSDAY: 'Jueves',
  FRIDAY: 'Viernes', SATURDAY: 'Sábado', SUNDAY: 'Domingo',
}

function TrainerDetail({ gym, profile }: { gym: Gym; profile: Trainer }) {
  const [classesPage, setClassesPage] = useState(0)
  const [studentsPage, setStudentsPage] = useState(0)
  const [confirm, setConfirm] = useState(false)
  const navigate = useNavigate()
  const location = useLocation()
  const changed = useProfileChanges(gym.slug, 'trainers')
  const key = trainerKeys.detail(gym.slug, profile.id)
  const classes = useQuery({
    queryKey: [...key, 'classes', classesPage],
    queryFn: ({ signal }) => getClasses(gym.slug, profile.id, classesPage, signal),
  })
  const students = useQuery({
    queryKey: [...key, 'students', studentsPage],
    queryFn: ({ signal }) => getStudents(gym.slug, profile.id, studentsPage, signal),
  })
  const removal = useMutation({
    mutationFn: () => deleteTrainer(gym.slug, profile.id),
    onSuccess: () => {
      navigate(base(gym), { replace: true, state: { success: 'Perfil eliminado.' } })
      void changed()
    },
  })
  const scopeIssue = [classes.error, students.error, removal.error].find(error =>
    error instanceof ApiError && (error.status === 401 || error.status === 403 || error.status === 409 && error !== removal.error))
  if (scopeIssue) return <ProfileProblem error={scopeIssue} gym={gym} fallback="No pudimos confirmar el acceso a la ficha." />
  return <section>
    <header className="client-heading">
      {manages(gym) && <Link to={base(gym)}>Entrenadores</Link>}
      <h1>{profile.nombre}</h1>
      {manages(gym) && <div className="client-actions">
        <Link className="secondary action-link" to={`${base(gym)}/${profile.id}/editar`}>Editar perfil</Link>
        <button className="secondary danger-action" onClick={() => setConfirm(true)}>Eliminar perfil</button>
      </div>}
    </header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    {confirm && <ConfirmProfileRemoval pending={removal.isPending} gym={gym} label="entrenador" error={removal.error}
      cancel={() => { removal.reset(); setConfirm(false) }} confirm={() => removal.mutate()} />}
    <dl className="client-facts">
      <div><dt>Especialidad</dt><dd>{profile.especialidad || 'Sin registrar'}</dd></div>
      <div><dt>Horario</dt><dd>{profile.horario || 'Sin registrar'}</dd></div>
      <div><dt>Membresía</dt><dd>{membershipLabels[profile.estadoMembresia]}</dd></div>
      <div><dt>Correo electrónico</dt><dd>{profile.email}</dd></div>
      <div><dt>Teléfono</dt><dd>{profile.telefono || 'Sin registrar'}</dd></div>
    </dl>
    <h2>Clases asignadas</h2>
    {classes.isPending && <p role="status">Cargando clases…</p>}
    {classes.isError && <><ProfileProblem error={classes.error} gym={gym} fallback="No pudimos cargar las clases." />
      <button className="secondary" onClick={() => void classes.refetch()}>Reintentar clases</button></>}
    {classes.isSuccess && (classes.data.items.length ? <ul className="client-list">
      {classes.data.items.map(row => <li key={row.id}><div><strong>{row.nombre}</strong>
        <span>{days[row.diaSemana]} · {row.hora.slice(0, 5)}</span><span>{row.inscritos}/{row.capacidad} plazas</span></div></li>)}
    </ul> : <p className="empty-state">No hay clases en esta página.</p>)}
    {classes.isSuccess && <Pager {...classes.data} change={setClassesPage} />}
    <h2>Alumnos autorizados</h2>
    {students.isPending && <p role="status">Cargando alumnos…</p>}
    {students.isError && <><ProfileProblem error={students.error} gym={gym} fallback="No pudimos cargar los alumnos." />
      <button className="secondary" onClick={() => void students.refetch()}>Reintentar alumnos</button></>}
    {students.isSuccess && (students.data.items.length ? <ul className="client-list">
      {students.data.items.map(row => <li key={row.id}><div>
        {manages(gym) ? <Link to={`/app/g/${encodeURIComponent(gym.slug)}/clientes/${row.id}`}>{row.nombre} {row.apellido}</Link>
          : <Link to={`/app/g/${encodeURIComponent(gym.slug)}/progreso/compartido/${row.id}`}
              aria-label={`Consultar progreso de ${row.nombre} ${row.apellido}`}>{row.nombre} {row.apellido}</Link>}
      </div></li>)}
    </ul> : <p className="empty-state">No hay alumnos autorizados en esta página.</p>)}
    {students.isSuccess && <Pager {...students.data} change={setStudentsPage} />}
    <RelatedWorkouts gym={gym} trainer={profile.id} />
  </section>
}

const fields = [['nombre', 'Nombre', 50], ['especialidad', 'Especialidad', 50], ['horario', 'Horario', 50], ['telefono', 'Teléfono', 20]] as const

function TrainerForm({ gym, profile, invitation = false }: { gym: Gym; profile?: Trainer; invitation?: boolean }) {
  const navigate = useNavigate()
  const changes = useProfileChanges(gym.slug, 'trainers')
  const [invalid, setInvalid] = useState(false)
  const mutation = useMutation({
    gcTime: 0,
    mutationFn: async ({ email, data }: { email: string; data: TrainerFields }) => invitation ? inviteTrainer(gym.slug, email)
      : profile ? editTrainer(gym.slug, profile.id, data) : createTrainer(gym.slug, email, data),
    onSuccess: result => {
      if (invitation) {
        navigate(base(gym), { replace: true, state: { success: 'Solicitud de invitación aceptada.' } })
      } else if (result) {
        navigate(`${base(gym)}/${result.id}`, { replace: true, state: { success: profile ? 'Perfil actualizado.' : 'Perfil registrado.' } })
        void changes()
      }
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const text = (key: string) => String(form.get(key) ?? '').trim()
    const data = {
      nombre: text('nombre'), especialidad: text('especialidad') || null,
      horario: text('horario') || null, telefono: text('telefono') || null,
    }
    setInvalid(!invitation && !data.nombre)
    if (invitation || data.nombre) mutation.mutate({ email: text('email'), data })
  }
  const status = mutation.error instanceof ApiError ? mutation.error.status : undefined
  return <section>
    <header className="client-heading"><Link to={base(gym)}>Entrenadores</Link>
      <h1>{invitation ? 'Invitar entrenador' : profile ? 'Editar perfil' : 'Registrar perfil'}</h1></header>
    {!profile && <p className="client-help">{invitation ? 'El destinatario debe aceptar la invitación para adquirir el rol de entrenador.'
      : 'El correo debe tener una membresía activa de entrenador en este gimnasio.'}</p>}
    <form className="client-form" onSubmit={submit}>
      <fieldset disabled={mutation.isPending}>
        {profile ? <p>Correo de acceso · {profile.email}</p> :
          <div><label htmlFor="trainer-email">Correo electrónico</label><input id="trainer-email" name="email" type="email" required maxLength={254} /></div>}
        {!invitation && fields.map(([key, label, max]) => <div key={key}><label htmlFor={`trainer-${key}`}>{label}</label>
          <input id={`trainer-${key}`} name={key} defaultValue={profile?.[key] ?? ''} required={key === 'nombre'} maxLength={max} /></div>)}
      </fieldset>
      {invalid && <p className="notice" role="alert">Escribe el nombre del entrenador.</p>}
      {mutation.isError && <ProfileProblem gym={gym} error={mutation.error} fallback={status === 404
        ? profile ? 'El perfil ya no está disponible.' : 'No existe una membresía activa de entrenador para ese correo.'
        : status === 409 ? 'El registro entra en conflicto con el estado actual. Comprueba el perfil y el gimnasio activo.'
        : 'No pudimos guardar los datos. Revisa el formulario.'} />}
      <div className="client-actions"><button className="primary" disabled={mutation.isPending}>
        {mutation.isPending ? 'Guardando…' : invitation ? 'Enviar invitación' : 'Guardar perfil'}</button>
        <Link className="secondary action-link" to={profile ? `${base(gym)}/${profile.id}` : base(gym)}>Cancelar</Link>
      </div>
    </form>
  </section>
}

function TrainerRecord({ gym, own = false, edit = false }: { gym: Gym; own?: boolean; edit?: boolean }) {
  const param = useParams().id ?? ''
  const id = own ? 'me' : /^[1-9]\d*$/.test(param) && Number(param) <= 2147483647 ? Number(param) : 0
  const query = useQuery({
    queryKey: trainerKeys.detail(gym.slug, id),
    queryFn: ({ signal }) => getTrainer(gym.slug, id, signal),
    enabled: id !== 0,
  })
  if (id === 0) return <p role="alert" className="notice">Perfil no disponible.</p>
  if (query.isPending) return <p role="status">Cargando ficha…</p>
  if (query.isError) return <ProfileProblem error={query.error} gym={gym} fallback="Perfil no disponible en este gimnasio." />
  return edit ? <TrainerForm key={id} gym={gym} profile={query.data} />
    : <TrainerDetail key={id} gym={gym} profile={query.data} />
}

function Denied() { return <p className="notice" role="alert">Tu rol no permite gestionar entrenadores.</p> }

export function Trainers({ gym }: { gym: Gym }) {
  if (!manages(gym)) return gym.role === 'TRAINER' ? <Routes>
    <Route path="mi-perfil" element={<TrainerRecord gym={gym} own />} />
    <Route path="*" element={<Denied />} />
  </Routes> : <Denied />
  return <Routes>
    <Route index element={<TrainersList gym={gym} />} />
    <Route path="nuevo" element={<TrainerForm gym={gym} />} />
    <Route path="invitar" element={<TrainerForm gym={gym} invitation />} />
    <Route path=":id" element={<TrainerRecord gym={gym} />} />
    <Route path=":id/editar" element={<TrainerRecord gym={gym} edit />} />
    <Route path="*" element={<p role="alert" className="notice">Perfil no disponible.</p>} />
  </Routes>
}
