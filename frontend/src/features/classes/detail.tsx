import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { Pager } from '../../shared/profiles'
import { changeEnrollment, classKeys, deleteClass, getClass, getOwnEnrollment, getParticipants, type Scheduled } from './api'
import { ClassForm } from './form'
import { Capacity } from './schedule'
import { ClassHeading, ClassProblem, classPath, dayLabel, managesClasses, ProfilePicker, type Choice, useClassChanges } from './shared'

function Confirm({ title, description, pending, onCancel, onConfirm }: {
  title: string; description: string; pending: boolean; onCancel: () => void; onConfirm: () => void
}) {
  return <section className="client-confirm" role="alertdialog" aria-label={title}>
    <h2>{title}</h2><p>{description}</p>
    <div className="client-actions">
      <button className="secondary" disabled={pending} onClick={onCancel}>Volver</button>
      <button className="secondary danger-action" disabled={pending} onClick={onConfirm}>{pending ? 'Procesando…' : 'Confirmar'}</button>
    </div>
  </section>
}

function useEnrollment(gym: Gym, id: number, completed: () => void) {
  const changed = useClassChanges(gym.slug)
  return useMutation({
    mutationFn: ({ action, client }: { action: 'enroll' | 'cancel'; client?: number }) =>
      changeEnrollment(gym.slug, id, action, client),
    onSuccess: async () => { completed(); await changed() },
    onError: error => {
      if (error instanceof ApiError && error.status === 409) void changed()
    },
  })
}

function MyEnrollment({ gym, entry }: { gym: Gym; entry: Scheduled }) {
  const [confirm, setConfirm] = useState(false)
  const own = useQuery({
    queryKey: [...classKeys.detail(gym.slug, entry.id), 'enrollment'],
    queryFn: ({ signal }) => getOwnEnrollment(gym.slug, entry.id, signal),
  })
  const change = useEnrollment(gym, entry.id, () => setConfirm(false))
  return <section className="class-panel">
    <h2>Mi inscripción</h2>
    {own.isPending && <p role="status">Comprobando inscripción…</p>}
    {own.isError && <ClassProblem error={own.error} gym={gym} fallback="No pudimos comprobar tu inscripción o tu perfil de socio." />}
    {own.isSuccess && <>
      <p>{own.data.inscrito ? 'Tienes una inscripción en esta clase.' : 'No tienes una inscripción en esta clase.'}</p>
      {!own.data.inscrito && !own.data.elegible && <p className="empty-state">Necesitas una suscripción vigente con acceso a clases.</p>}
      {own.data.inscrito
        ? <button className="secondary" disabled={change.isPending} onClick={() => { change.reset(); setConfirm(true) }}>Cancelar mi inscripción</button>
        : <button className="primary" disabled={!own.data.elegible || !entry.cuposDisponibles || change.isPending}
          onClick={() => change.mutate({ action: 'enroll' })}>{change.isPending ? 'Inscribiendo…' : 'Inscribirme'}</button>}
    </>}
    {confirm && <Confirm title="¿Cancelar tu inscripción?" description="Tu plaza volverá a estar disponible."
      pending={change.isPending} onCancel={() => setConfirm(false)} onConfirm={() => change.mutate({ action: 'cancel' })} />}
    {change.isSuccess && <p role="status" className="success-state">
      {change.variables?.action === 'enroll' ? 'Inscripción confirmada.' : 'Inscripción cancelada.'}</p>}
    {change.isError && <ClassProblem gym={gym} error={change.error} fallback="No pudimos actualizar la inscripción." />}
  </section>
}

function Participants({ gym, entry }: { gym: Gym; entry: Scheduled }) {
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<Choice | null>(null)
  const [cancel, setCancel] = useState<Choice | null>(null)
  const management = managesClasses(gym)
  const participants = useQuery({
    queryKey: [...classKeys.detail(gym.slug, entry.id), 'participants', page],
    queryFn: ({ signal }) => getParticipants(gym.slug, entry.id, page, signal),
  })
  const change = useEnrollment(gym, entry.id, () => { setSelected(null); setCancel(null) })
  return <section className="class-panel">
    <h2>Participantes inscritos</h2>
    {participants.isPending && <p role="status">Cargando participantes…</p>}
    {participants.isError && <><ClassProblem error={participants.error} gym={gym} fallback="No pudimos cargar los participantes." />
      <button className="secondary" onClick={() => void participants.refetch()}>Reintentar participantes</button></>}
    {participants.isSuccess && <>
      {participants.data.items.length ? <ul className="class-participants">{participants.data.items.map(row => <li key={row.clienteId}>
        {management ? <Link to={`/app/g/${encodeURIComponent(gym.slug)}/clientes/${row.clienteId}`}>{row.nombre} {row.apellido}</Link>
          : <span>{row.nombre} {row.apellido}</span>}
        {management && <button className="secondary" disabled={change.isPending} aria-label={`Cancelar inscripción de ${row.nombre} ${row.apellido}`}
          onClick={() => { change.reset(); setCancel({ id: row.clienteId, label: `${row.nombre} ${row.apellido}` }) }}>Cancelar inscripción</button>}
      </li>)}</ul> : <p className="empty-state">No hay participantes en esta página.</p>}
      <Pager {...participants.data} change={setPage} />
    </>}
    {management && <div className="class-enroll-form">
      <ProfilePicker gym={gym} kind="client" selected={selected} onChange={setSelected} disabled={change.isPending} />
      <button className="primary" disabled={!selected || !entry.cuposDisponibles || change.isPending}
        onClick={() => { if (selected) change.mutate({ action: 'enroll', client: selected.id }) }}>Inscribir socio</button>
    </div>}
    {cancel && <Confirm title="¿Cancelar esta inscripción?" description={`Se liberará la plaza de ${cancel.label}.`}
      pending={change.isPending} onCancel={() => setCancel(null)} onConfirm={() => change.mutate({ action: 'cancel', client: cancel.id })} />}
    {change.isSuccess && <p role="status" className="success-state">
      {change.variables?.action === 'enroll' ? 'Inscripción confirmada.' : 'Inscripción cancelada.'}</p>}
    {change.isError && <ClassProblem gym={gym} error={change.error} fallback="No pudimos actualizar la inscripción." />}
  </section>
}

function ClassDetails({ gym, entry }: { gym: Gym; entry: Scheduled }) {
  const [confirm, setConfirm] = useState(false)
  const navigate = useNavigate()
  const location = useLocation()
  const changed = useClassChanges(gym.slug)
  const removal = useMutation({
    mutationFn: () => deleteClass(gym.slug, entry.id),
    onSuccess: () => { navigate(classPath(gym), { replace: true, state: { success: 'Clase eliminada.' } }); void changed() },
    onError: error => { if (error instanceof ApiError && error.status === 409) void changed() },
  })
  return <section>
    <ClassHeading gym={gym} title={entry.nombre}>
      {managesClasses(gym) && <div className="client-actions">
        <Link className="secondary action-link" to="editar">Editar clase</Link>
        <button className="secondary danger-action" onClick={() => { removal.reset(); setConfirm(true) }}>Eliminar clase</button>
      </div>}
    </ClassHeading>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    {confirm && <Confirm title="¿Eliminar esta clase?" description="El servidor sólo permite eliminar clases que no tengan inscripciones."
      pending={removal.isPending} onCancel={() => setConfirm(false)} onConfirm={() => removal.mutate()} />}
    {removal.isError && <ClassProblem gym={gym} error={removal.error} fallback="No pudimos eliminar la clase." />}
    <dl className="client-facts">
      <div><dt>Horario semanal</dt><dd>{dayLabel(entry.diaSemana)} · {entry.hora.slice(0, 5)}</dd></div>
      <div><dt>Duración</dt><dd>{entry.duracionMinutos} min</dd></div>
      <div><dt>Entrenador</dt><dd>{entry.entrenador || 'Sin asignar'}</dd></div>
      <div><dt>Ocupación</dt><dd><Capacity entry={entry} /></dd></div>
    </dl>
    {entry.descripcion && <p>{entry.descripcion}</p>}
    {gym.role === 'MEMBER' ? <MyEnrollment gym={gym} entry={entry} /> : <Participants gym={gym} entry={entry} />}
  </section>
}

export function ClassRecord({ gym, edit = false }: { gym: Gym; edit?: boolean }) {
  const param = useParams().id ?? ''
  const id = /^[1-9]\d*$/.test(param) && Number(param) <= 2147483647 ? Number(param) : 0
  const query = useQuery({
    queryKey: classKeys.detail(gym.slug, id),
    queryFn: ({ signal }) => getClass(gym.slug, id, signal),
    enabled: id > 0,
  })
  if (!id) return <p className="notice" role="alert">Clase no disponible.</p>
  if (query.isPending) return <p role="status">Cargando clase…</p>
  if (query.isError) return <ClassProblem error={query.error} gym={gym} fallback="Clase no disponible en este gimnasio." />
  return edit ? <ClassForm key={id} gym={gym} entry={query.data} /> : <ClassDetails key={id} gym={gym} entry={query.data} />
}
