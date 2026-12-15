import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ApiError, tenantRequest } from '../../api/http'
import { Pager } from '../../shared/profiles'
import { ActionConfirm, BillingProblem } from '../subscriptions/shared'
import { workouts, workout } from './api'
import { CatalogPicker } from './personal'
import { weekdayNames, type PersonalRoutine, type PersonalSummary } from './personal-plan'
import { canComplete, currentSession, elapsed, isOpen, newActualSet, previousExercise, savedSession,
  sessionKeys, setLabel, startSession, workoutHistory, type Action, type ActualSet, type Entry,
  type PlannedExercise, type Session, type Source, type Start } from './active-model'
import { useWorkoutSync } from './active-sync'
import './active.css'

const sourceLabels = { FREE: 'Entrenamiento libre', PERSONAL: 'Rutina personal', ASSIGNED: 'Rutina asignada' }
const statusLabels = { ACTIVE: 'En marcha', PAUSED: 'En pausa', FINISHED: 'Finalizado', ENDED_EARLY: 'Finalizado antes de tiempo', CANCELLED: 'Cancelado' }
const root = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/entrenar`

function SessionHistory({ gym }: { gym: Gym }) {
  const list = useQuery({ queryKey: [...sessionKeys(gym.slug), 'history'], queryFn: ({ signal }) => workoutHistory(gym.slug, signal) })
  return <section aria-labelledby="workout-history-title">
    <h2 id="workout-history-title">Entrenamientos recientes</h2>
    {list.isPending && <p role="status">Cargando entrenamientos…</p>}
    {list.isError && <BillingProblem gym={gym} error={list.error} fallback="No pudimos consultar tu historial." />}
    {list.data?.length === 0 && <p className="empty-state">Todavía no tienes entrenamientos finalizados.</p>}
    {!!list.data?.length && <ul className="client-list">
      {list.data.map(row => <li key={row.id}><Link to={root(gym) + '/' + row.id}>
        <strong>{row.title}</strong><span>{statusLabels[row.status]}</span>
        <time dateTime={row.endedAt}>{new Date(row.endedAt).toLocaleDateString('es')}</time>
      </Link></li>)}
    </ul>}
  </section>
}

function AssignedPicker({ gym, onPick }: { gym: Gym; onPick: (id: number) => void }) {
  const [page, setPage] = useState(0)
  const result = useQuery({
    queryKey: [...sessionKeys(gym.slug), 'assigned', page],
    queryFn: ({ signal }) => workouts(gym.slug, '', '', page, signal),
  })
  if (result.isPending) return <p role="status">Cargando rutinas asignadas…</p>
  if (result.isError) return <BillingProblem gym={gym} error={result.error} fallback="No pudimos consultar las rutinas asignadas." />
  if (!result.data.items.length) return <p className="empty-state">No hay rutinas asignadas en esta página.</p>
  return <><ul className="active-choices">{result.data.items.map(item => <li key={item.id}>
    <button type="button" className="secondary" onClick={() => onPick(item.id)}>{item.nombre}</button>
  </li>)}</ul><Pager {...result.data} change={setPage} /></>
}

function Starter({ gym }: { gym: Gym }) {
  const [search] = useSearchParams()
  const asked = search.get('source')
  const [source, setSource] = useState<Source>(asked === 'PERSONAL' || asked === 'ASSIGNED' ? asked : 'FREE')
  const initialId = Number(search.get('routine'))
  const [id, setId] = useState<number | null>(Number.isSafeInteger(initialId) && initialId > 0 ? initialId : null)
  const [day, setDay] = useState<number | null>(null)
  const [attempt, setAttempt] = useState<Start>()
  const navigate = useNavigate()
  const client = useQueryClient()
  const open = useQuery({ queryKey: [...sessionKeys(gym.slug), 'open'], queryFn: async ({ signal }) => (await currentSession(gym.slug, signal)) ?? null })
  const own = useQuery({
    queryKey: [...sessionKeys(gym.slug), 'personal'],
    queryFn: ({ signal }) => tenantRequest<PersonalSummary[]>(gym.slug, '/personal-workouts', { signal }),
    enabled: source === 'PERSONAL' && !open.data,
  })
  const plan = useQuery({
    queryKey: [...sessionKeys(gym.slug), 'personal', id],
    queryFn: ({ signal }) => tenantRequest<PersonalRoutine>(gym.slug, `/personal-workouts/${id}`, { signal }),
    enabled: source === 'PERSONAL' && id !== null && !open.data,
  })
  const assignment = useQuery({
    queryKey: [...sessionKeys(gym.slug), 'assignment', id],
    queryFn: ({ signal }) => workout(gym.slug, id!, signal),
    enabled: source === 'ASSIGNED' && id !== null && !open.data,
  })
  const start = useMutation({
    mutationFn: (input: Start) => startSession(gym.slug, input),
    onSuccess: session => {
      client.setQueryData([...sessionKeys(gym.slug), session.id], session)
      client.setQueryData([...sessionKeys(gym.slug), 'open'], isOpen(session.status) ? session : null)
      navigate(root(gym) + '/' + session.id)
    },
    onError: err => {
      if (err instanceof ApiError && err.status === 409) void open.refetch()
    },
  })
  function begin() {
    const input = { source, routineId: source === 'FREE' ? null : id, day: source === 'PERSONAL' ? day : null }
    const previous = attempt
    const same = previous && previous.source === input.source && previous.routineId === input.routineId && previous.day === input.day
    const body = same ? previous : { ...input, requestKey: crypto.randomUUID() }
    setAttempt(body)
    start.mutate(body)
  }
  return <div className="active-workout">
    <h1>Entrenar</h1>
    {open.isPending && <p role="status">Buscando un entrenamiento en curso…</p>}
    {open.isError && <><BillingProblem gym={gym} error={open.error} fallback="No pudimos comprobar tu sesión activa." />
      <button className="secondary" onClick={() => void open.refetch()}>Reintentar</button></>}
    {open.data && <section className="active-card">
      <h2>{open.data.planned.title}</h2><p>{statusLabels[open.data.status]}</p>
      <Link className="primary action-link" to={root(gym) + '/' + open.data.id}>Volver al entrenamiento</Link>
    </section>}
    {open.isSuccess && open.data === null && <section className="active-card">
      <h2>Nuevo entrenamiento</h2>
      <label>Origen<select disabled={start.isPending} value={source} onChange={e => {
        setSource(e.target.value as Source); setId(null); setDay(null)
      }}>{Object.entries(sourceLabels).map(([value, label]) => <option value={value} key={value}>{label}</option>)}</select></label>
      {source === 'PERSONAL' && <>
        {own.isPending && <p role="status">Cargando rutinas personales…</p>}
        {own.isError && <BillingProblem gym={gym} error={own.error} fallback="No pudimos consultar tus rutinas." />}
        {own.data && <label>Rutina personal<select value={id ?? ''} onChange={e => {
          setId(Number(e.target.value) || null); setDay(null)
        }}><option value="">Selecciona una rutina</option>
          {own.data.map(item => <option value={item.id} key={item.id}>{item.name}</option>)}
        </select></label>}
        {id !== null && plan.isPending && <p role="status">Cargando los días…</p>}
        {plan.isError && <BillingProblem gym={gym} error={plan.error} fallback="No pudimos consultar esta rutina." />}
        {plan.data && <label>Día de la rutina<select value={day ?? ''} onChange={e => setDay(e.target.value === '' ? null : Number(e.target.value))}>
          <option value="">Selecciona un día</option>
          {plan.data.days.map((entry, index) => <option value={index} key={index}>{weekdayNames[index]} · {entry.title}</option>)}
        </select></label>}
      </>}
      {source === 'ASSIGNED' && <>
        {assignment.isPending && id !== null && <p role="status">Cargando rutina…</p>}
        {assignment.isError && <BillingProblem gym={gym} error={assignment.error} fallback="No pudimos consultar esta rutina." />}
        {assignment.data && <p>Rutina seleccionada: {assignment.data.nombre}</p>}
        <AssignedPicker gym={gym} onPick={setId} />
      </>}
      {start.isError && <BillingProblem gym={gym} error={start.error} fallback="No pudimos iniciar el entrenamiento. Puedes reintentar." />}
      <button className="primary" disabled={start.isPending || (source === 'PERSONAL' && (!plan.data || day === null))
        || (source === 'ASSIGNED' && !assignment.data)} onClick={begin}>{start.isPending ? 'Iniciando…' : 'Iniciar entrenamiento'}</button>
    </section>}
    <SessionHistory gym={gym} />
  </div>
}

function PreviousResult({ gym, session, exercise }: { gym: Gym; session: number; exercise: string }) {
  const [open, setOpen] = useState(false)
  const previous = useQuery({
    queryKey: [...sessionKeys(gym.slug), session, 'previous', exercise],
    queryFn: async ({ signal }) => (await previousExercise(gym.slug, session, exercise, signal)) ?? null,
    enabled: open,
  })
  return <details onToggle={event => setOpen(event.currentTarget.open)}>
    <summary>Último rendimiento</summary>
    {previous.isPending && <p role="status">Consultando…</p>}
    {previous.isError && <BillingProblem gym={gym} error={previous.error} fallback="No pudimos consultar el rendimiento." />}
    {previous.data === null && <p>Aún no hay series realizadas para este ejercicio.</p>}
    {previous.data && <><time dateTime={previous.data.endedAt}>{new Date(previous.data.endedAt).toLocaleDateString('es')}</time>
      {previous.data.occurrences.map((sets, index) => <ul key={index}>{sets.map(set => <li key={set.id}>{setLabel(set)}</li>)}</ul>)}
    </>}
  </details>
}

function Targets({ plan }: { plan: PlannedExercise }) {
  return <details><summary>Objetivos planificados</summary>
    {plan.notes && <p className="active-note">{plan.notes}</p>}
    <ul>{plan.sets.map((target, index) => <li key={index}>
      {target.count} × {target.type === 'WARMUP' ? 'aproximación' : 'efectiva'} · {plan.measurement === 'DURATION'
        ? `${target.durationSeconds} s` : `${target.minReps}–${target.maxReps} rep`}
      {target.loadKg !== null && ` · ${target.loadKg} kg`} · descanso {target.restSeconds} s
      {target.rir !== null && ` · RIR ${target.rir}`}{target.rpe !== null && ` · RPE ${target.rpe}`}
    </li>)}</ul>
  </details>
}

function ActualSeries({ entry, item, index, onChange, remove }: {
  entry: Entry; item: ActualSet; index: number; onChange: (set: ActualSet) => void; remove: () => void
}) {
  function number(field: 'reps' | 'durationSeconds' | 'loadKg' | 'rir' | 'rpe', label: string, min: number, max: number, step = 1) {
    return <label>{label}<input type="number" inputMode={step === 1 ? 'numeric' : 'decimal'} min={min} max={max}
      step={step} value={item[field] ?? ''} onChange={e => {
        const input = e.target.valueAsNumber
        if (e.target.value && (!Number.isFinite(input) || !e.target.validity.valid)) return
        const next = { ...item, [field]: Number.isFinite(input) ? input : null }
        onChange({ ...next, completed: next.completed && canComplete(next, entry.measurement) })
      }} /></label>
  }
  return <fieldset className="active-series">
    <legend>Serie {index + 1}</legend>
    <div className="active-fields">
      <label>Tipo<select value={item.type} onChange={e => onChange({ ...item, type: e.target.value as ActualSet['type'] })}>
        <option value="WARMUP">Aproximación</option><option value="WORKING">Efectiva</option>
      </select></label>
      {entry.measurement === 'DURATION' ? number('durationSeconds', 'Duración real (s)', 1, 86400)
        : number('reps', 'Repeticiones reales', 1, 10000)}
      {number('loadKg', 'Peso real (kg)', 0, 9999, .01)}
      {number('rir', 'RIR', 0, 10)}{number('rpe', 'RPE', 1, 10, .1)}
    </div>
    <div className="active-actions">
      <button className="secondary" aria-pressed={item.completed} disabled={!item.completed && !canComplete(item, entry.measurement)}
        onClick={() => onChange({ ...item, completed: !item.completed })}>{item.completed ? 'Desmarcar serie' : 'Completar serie'}</button>
      <button className="secondary" onClick={remove}>Quitar serie</button>
    </div>
  </fieldset>
}

function ExerciseChoice({ gym, label, onSelect }: {
  gym: Gym; label: string; onSelect: (name: string, id: number | null, measurement: Entry['measurement']) => void
}) {
  const [measurement, setMeasurement] = useState<Entry['measurement']>('REPS')
  return <details className="active-choice">
    <summary>{label}</summary>
    <label>Medida del ejercicio<select value={measurement} onChange={e => setMeasurement(e.target.value as Entry['measurement'])}>
      <option value="REPS">Repeticiones</option><option value="DURATION">Duración</option>
    </select></label>
    <CatalogPicker gym={gym} full={false} onAdd={(name, id) => onSelect(name, id ?? null, measurement)} />
  </details>
}

function EditExercise({ gym, session, entry, index, count, change, move, remove, replace, persisted }: {
  gym: Gym; session: Session; entry: Entry; index: number; count: number; persisted: boolean
  change: (entry: Entry) => void; move: (offset: -1 | 1) => void; remove: () => void; replace: (entry: Entry) => void
}) {
  const target = session.planned.exercises.find(exercise => exercise.id === entry.id)
  return <section className="active-card">
    <h2>{index + 1}. {entry.name}</h2>
    <div className="active-actions">
      <button className="secondary" aria-label={'Subir ' + entry.name} disabled={index === 0} onClick={() => move(-1)}>↑</button>
      <button className="secondary" aria-label={'Bajar ' + entry.name} disabled={index === count - 1} onClick={() => move(1)}>↓</button>
      <button className="secondary" onClick={() => {
        if (!entry.sets.some(set => set.completed) || window.confirm('¿Quitar este ejercicio y sus series realizadas?')) remove()
      }}>Quitar ejercicio</button>
    </div>
    {target && <Targets plan={target} />}
    {persisted && <PreviousResult gym={gym} session={session.id} exercise={entry.id} />}
    <label>Notas del ejercicio<textarea maxLength={1000} value={entry.notes}
      onChange={e => change({ ...entry, notes: e.target.value })} /></label>
    <h3>Resultados reales</h3>
    {entry.sets.map((series, setIndex) => <ActualSeries key={series.id} entry={entry} item={series} index={setIndex}
      onChange={value => change({ ...entry, sets: entry.sets.map(set => set.id === value.id ? value : set) })}
      remove={() => {
        if (!series.completed || window.confirm('¿Quitar esta serie realizada?')) {
          change({ ...entry, sets: entry.sets.filter(set => set.id !== series.id) })
        }
      }} />)}
    <div className="active-actions">
      <button className="secondary" disabled={entry.sets.length >= 200}
        onClick={() => change({ ...entry, sets: [...entry.sets, newActualSet('WARMUP')] })}>Añadir aproximación</button>
      <button className="secondary" disabled={entry.sets.length >= 200}
        onClick={() => change({ ...entry, sets: [...entry.sets, newActualSet()] })}>Añadir serie efectiva</button>
    </div>
    <ExerciseChoice gym={gym} label="Sustituir ejercicio" onSelect={(name, catalogId, measurement) => {
      if (!entry.sets.some(set => set.completed) || window.confirm('¿Sustituir este ejercicio y quitar sus series realizadas?')) {
        replace({ id: crypto.randomUUID(), name, catalogId, measurement, notes: '', sets: [newActualSet()] })
      }
    }} />
  </section>
}

function Timings({ session }: { session: Session }) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (!isOpen(session.status)) return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [session.status])
  const delta = isOpen(session.status) ? Math.max(0, now - Date.parse(session.asOf)) : 0
  return <div className="active-times">
    <span>Total <strong>{elapsed(session.totalMillis + delta)}</strong></span>
    <span>Efectivo <strong>{elapsed(session.effectiveMillis + (session.status === 'ACTIVE' ? delta : 0))}</strong></span>
  </div>
}

function SessionSummary({ gym, session }: { gym: Gym; session: Session }) {
  const summary = session.summary
  const completed = session.journal.exercises.filter(exercise => exercise.sets.some(set => set.completed))
  return <div className="active-workout">
    <Link to={root(gym)}>Volver a Entrenar</Link>
    <h1>{session.planned.title}</h1>
    <p>{statusLabels[session.status]}</p>
    <p><time dateTime={session.startedAt}>{new Date(session.startedAt).toLocaleString('es')}</time>
      {session.endedAt && <> · <time dateTime={session.endedAt}>{new Date(session.endedAt).toLocaleString('es')}</time></>}
    </p>
    <Timings session={session} />
    {summary && <><div className="active-card">
      <h2>Resumen</h2>
      <p>Ejercicios realizados: <strong>{summary.exercises}</strong></p>
      <dl className="active-fields">
        <div><dt>Aproximación</dt><dd>{summary.warmups} series · {summary.warmupReps} rep · {summary.warmupVolume} kg·rep</dd></div>
        <div><dt>Efectivas</dt><dd>{summary.workingSets} series · {summary.workingReps} rep · {summary.workingVolume} kg·rep</dd></div>
      </dl>
    </div>
    {completed.map(exercise => <section className="active-card" key={exercise.id}>
      <h2>{exercise.name}</h2>
      <ul>{exercise.sets.filter(set => set.completed).map(set => <li key={set.id}>{setLabel(set, exercise.measurement)}</li>)}</ul>
      {exercise.notes && <p className="active-note">{exercise.notes}</p>}
    </section>)}</>}
    {(session.journal.notes || session.journal.symptoms) && <section className="active-card">
      <h2>Notas privadas</h2>
      {session.journal.notes && <p className="active-note">{session.journal.notes}</p>}
      {session.journal.symptoms && <p className="active-note"><strong>Bienestar</strong> {session.journal.symptoms}</p>}
    </section>}
  </div>
}

const closing = {
  FINISH: ['Finalizar entrenamiento', 'Las series completadas se guardarán en el historial.'],
  END_EARLY: ['Finalizar antes de tiempo', 'Se guardarán las series realizadas y tus notas privadas.'],
  CANCEL: ['Cancelar entrenamiento', 'Las series de esta sesión no se incluirán en tu historial de rendimiento.'],
} as const

function SessionEditor({ gym, initial }: { gym: Gym; initial: Session }) {
  const { state, sync } = useWorkoutSync(gym.slug, initial)
  const { session, journal, pending, sending, action, error } = state
  const closingSession = action === 'FINISH' || action === 'END_EARLY' || action === 'CANCEL'
  const [confirm, setConfirm] = useState<keyof typeof closing>()
  const client = useQueryClient()
  useEffect(() => {
    if (!isOpen(session.status)) {
      void client.invalidateQueries({ queryKey: sessionKeys(gym.slug) })
    }
  }, [client, gym.slug, session.status])
  if (!isOpen(session.status)) return <SessionSummary gym={gym} session={session} />
  const err = error instanceof ApiError ? error.status : undefined
  const reload = err === 409 || err === 401 || err === 403
  const setExercises = (exercises: Entry[]) => sync.edit({ ...journal, exercises })
  return <div className="active-workout">
    <header className="active-session-header">
      <h1>{session.planned.title}</h1>
      <p>{statusLabels[session.status]}</p>
      <Timings session={session} />
      <p role="status">{error ? 'Error al sincronizar' : pending || sending ? 'Pendiente de sincronización' : 'Guardado'}</p>
      <div className="active-actions">
        <button className="secondary" disabled={sending || !!error}
          onClick={() => void sync.flush(session.status === 'ACTIVE' ? 'PAUSE' : 'RESUME')}>
          {session.status === 'ACTIVE' ? 'Pausar' : 'Reanudar'}
        </button>
        <button className="primary" disabled={sending || !!error} onClick={() => setConfirm('FINISH')}>Finalizar entrenamiento</button>
      </div>
    </header>
    {!!error && <><BillingProblem gym={gym} error={error} fallback={reload
      ? 'Tu copia cambió en otro dispositivo. Revisa tus cambios antes de cargar la versión guardada.'
      : 'Tu borrador sigue visible. Reintenta para guardarlo en el servidor.'} />
      {reload ? <button className="secondary" onClick={() => {
        if (window.confirm('¿Cargar la versión guardada y descartar los cambios de esta pantalla?')) void sync.loadServer()
      }}>Cargar versión guardada</button>
        : <button className="secondary" onClick={() => void sync.flush()}>Reintentar sincronización</button>}</>}
    {confirm && <ActionConfirm title={closing[confirm][0]} description={closing[confirm][1]} pending={sending}
      cancel={() => setConfirm(undefined)} confirm={() => {
        const action: Action = confirm
        setConfirm(undefined)
        void sync.flush(action)
      }} />}
    <fieldset className="active-form" disabled={confirm !== undefined || reload || closingSession}>
      <legend>Ejercicios de la sesión</legend>
      {!journal.exercises.length && <p className="empty-state">Añade tu primer ejercicio.</p>}
      {journal.exercises.map((entry, index) => <EditExercise key={entry.id} gym={gym} session={session} entry={entry} index={index}
        count={journal.exercises.length} persisted={session.journal.exercises.some(item => item.id === entry.id)}
        change={value => setExercises(journal.exercises.map(item => item.id === entry.id ? value : item))}
        remove={() => setExercises(journal.exercises.filter(item => item.id !== entry.id))}
        replace={value => setExercises(journal.exercises.map(item => item.id === entry.id ? value : item))}
        move={offset => {
          const exercises = [...journal.exercises]
          const target = index + offset
          if (target < 0 || target >= exercises.length) return
          exercises.splice(index, 1)
          exercises.splice(target, 0, entry)
          setExercises(exercises)
        }} />)}
      {journal.exercises.length < 200 && <ExerciseChoice gym={gym} label="Agregar ejercicio" onSelect={(name, catalogId, measurement) =>
        setExercises([...journal.exercises, { id: crypto.randomUUID(), catalogId, name, measurement, notes: '', sets: [newActualSet()] }])} />}
    </fieldset>
    <section className="active-card">
      <h2>Bienestar y notas privadas</h2>
      <label>Notas del entrenamiento<textarea value={journal.notes} maxLength={2000} disabled={reload || !!confirm || closingSession}
        onChange={e => sync.edit({ ...journal, notes: e.target.value })} /></label>
      <label>Molestias, dolor u otros síntomas<textarea value={journal.symptoms} maxLength={2000} disabled={reload || !!confirm || closingSession}
        onChange={e => sync.edit({ ...journal, symptoms: e.target.value })} /></label>
      <div className="active-actions">
        <button className="secondary" disabled={sending || !!error} onClick={() => setConfirm('END_EARLY')}>Finalizar antes de tiempo</button>
        <button className="secondary" disabled={sending || !!error} onClick={() => setConfirm('CANCEL')}>Cancelar entrenamiento</button>
      </div>
    </section>
  </div>
}

export function ActiveWorkout({ gym }: { gym: Gym }) {
  const id = Number(useParams().sessionId)
  const valid = Number.isSafeInteger(id) && id > 0
  const data = useQuery({ queryKey: [...sessionKeys(gym.slug), id], queryFn: ({ signal }) => savedSession(gym.slug, id, signal), enabled: valid })
  if (!valid) return <Starter gym={gym} />
  if (data.isPending) return <p role="status">Cargando el entrenamiento…</p>
  if (data.isError) return <><Link to={root(gym)}>Volver a Entrenar</Link>
    <BillingProblem gym={gym} error={data.error} fallback="No pudimos consultar este entrenamiento." /></>
  return <SessionEditor key={gym.slug + ':' + id} gym={gym} initial={data.data} />
}
