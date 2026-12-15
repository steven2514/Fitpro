import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, Plus } from 'lucide-react'
import { Link, Route, Routes, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ApiError, tenantRequest } from '../../api/http'
import { Pager } from '../../shared/profiles'
import { BillingProblem } from '../subscriptions/shared'
import { blankPlan, dayTypes, methods, moveExercise, newExercise, newSeries, setTarget, torsoPierna, weekdayNames,
  type Day, type Exercise, type Measurement, type PersonalRoutine, type PersonalSummary, type Plan, type Series } from './personal-plan'
import './personal.css'

const api = '/personal-workouts'
const key = (gym: Gym) => ['gym', gym.slug, 'personal-workouts'] as const

function PersonalList({ gym }: { gym: Gym }) {
  const query = useQuery({ queryKey: key(gym), queryFn: ({ signal }) => tenantRequest<PersonalSummary[]>(gym.slug, api, { signal }) })
  return <section className="personal-section" aria-labelledby="personal-title">
    <h2 id="personal-title">Rutinas personales</h2>
    <div className="personal-actions">
      <Link className="primary action-link" to="personales/nueva"><Plus size={18} /> Crear rutina personal</Link>
      <Link className="secondary action-link" to="personales/torso-pierna">Importar Torso-Pierna</Link>
    </div>
    {query.isPending && <p role="status">Cargando rutinas personales…</p>}
    {query.isError && <><BillingProblem gym={gym} error={query.error} fallback="No pudimos cargar tus rutinas personales." />
      <button className="secondary" onClick={() => void query.refetch()}>Reintentar</button></>}
    {query.data?.length === 0 && <p className="empty-state">Todavía no tienes rutinas personales.</p>}
    {!!query.data?.length && <ul className="client-list" aria-label="Rutinas personales">
      {query.data.map(item => <li key={item.id}><Link to={'personales/' + item.id}>
        <strong>{item.name}</strong><span>{methods[item.method]}</span>
      </Link></li>)}
    </ul>}
  </section>
}

export { PersonalList }

export function CatalogPicker({ gym, onAdd, full }: { gym: Gym; onAdd: (name: string, catalogId?: number) => void; full: boolean }) {
  const [name, setName] = useState('')
  const [criteria, setCriteria] = useState({ q: '', page: 0 })
  const params = new URLSearchParams({ q: criteria.q, page: String(criteria.page) })
  const query = useQuery({
    queryKey: [...key(gym), 'catalog', criteria],
    queryFn: ({ signal }) => tenantRequest<{ items: { id: number; nombre: string; grupoMuscular: string }[];
      page: number; size: number; total: number }>(gym.slug, `${api}/catalog?${params}`, { signal }),
  })
  return <details className="personal-picker">
    <summary>Añadir ejercicio</summary>
    <div className="personal-fields">
      <label>Nombre del ejercicio<input value={name} onChange={e => setName(e.target.value)} maxLength={150} /></label>
      <button type="button" className="secondary" onClick={() => setCriteria({ q: name.trim(), page: 0 })}>Buscar en el catálogo</button>
      <button type="button" className="secondary" disabled={full || !name.trim()} onClick={() => {
        onAdd(name.trim())
        setName('')
      }}>Añadir con este nombre</button>
    </div>
    {query.isPending && <p role="status">Cargando catálogo…</p>}
    {query.isError && <BillingProblem gym={gym} error={query.error} fallback="No pudimos cargar el catálogo." />}
    {query.data?.items.length === 0 && <p className="empty-state">No se encontraron ejercicios.</p>}
    {!!query.data?.items.length && <><ul className="personal-catalog">
      {query.data.items.map(exercise => <li key={exercise.id}>
        <button type="button" className="secondary" disabled={full} onClick={() => onAdd(exercise.nombre, exercise.id)}>
          {exercise.nombre}{exercise.grupoMuscular && <small>{exercise.grupoMuscular}</small>}
        </button>
      </li>)}
    </ul><Pager {...query.data} change={page => setCriteria({ ...criteria, page })} /></>}
  </details>
}

function SetEditor({ series, measurement, change, remove, index }: {
  measurement: Measurement
  series: Series; change: (value: Series) => void; remove?: () => void; index: number
}) {
  function numeric(key: keyof Pick<Series, 'minReps' | 'maxReps' | 'durationSeconds' | 'restSeconds' | 'loadKg' | 'rir' | 'rpe'>,
                   label: string, min: number, max: number, step = 1, required = false) {
    return <label>{label}<input type="number" inputMode="decimal" min={min} max={max} step={step} required={required}
      value={series[key] ?? ''} onChange={e => change({ ...series, [key]: e.target.value === '' ? null : e.target.valueAsNumber })} /></label>
  }
  return <fieldset className="personal-set">
    <legend>Serie {index + 1}</legend>
    <div className="personal-fields">
      <label>Tipo de serie<select value={series.type}
        onChange={e => change({ ...series, type: e.target.value as Series['type'] })}>
        <option value="WARMUP">Aproximación</option><option value="WORKING">Efectiva</option>
      </select></label>
      {measurement === 'DURATION' ? numeric('durationSeconds', 'Duración (s)', 1, 3600, 1, true) : <>
        {numeric('minReps', 'Repeticiones mín.', 1, 200, 1, true)}
        {numeric('maxReps', 'Repeticiones máx.', series.minReps || 1, 200, 1, true)}
      </>}
      {numeric('loadKg', 'Carga (kg)', 0, 9999, .01)}
      {numeric('restSeconds', 'Descanso (s)', 0, 3600, 1, true)}
      {numeric('rir', 'RIR', 0, 10)}
      {numeric('rpe', 'RPE', 1, 10, .1)}
    </div>
    {remove && <button type="button" className="secondary" onClick={remove}>Quitar serie {index + 1}</button>}
  </fieldset>
}

function ExerciseEditor({ item, index, change, move, remove, count }: {
  item: Exercise; index: number; change: (item: Exercise) => void;
  move: (offset: -1 | 1) => void; remove: () => void; count: number
}) {
  return <details className="personal-exercise">
    <summary>{index + 1}. {item.name || 'Ejercicio'} · {item.sets.length} series</summary>
    <div className="personal-actions">
      <button type="button" className="secondary" aria-label={'Subir ' + item.name} disabled={index === 0} onClick={() => move(-1)}><ArrowUp size={18} /></button>
      <button type="button" className="secondary" aria-label={'Bajar ' + item.name} disabled={index === count - 1} onClick={() => move(1)}><ArrowDown size={18} /></button>
      <button type="button" className="secondary" onClick={remove}>Quitar ejercicio</button>
    </div>
    <label>Nombre<input value={item.name} maxLength={150} required onChange={e => change({ ...item, name: e.target.value })} /></label>
    <label>Notas<textarea value={item.notes} maxLength={1000} onChange={e => change({ ...item, notes: e.target.value })} /></label>
    <label>Medida<select value={item.measurement} onChange={e => {
      const measurement = e.target.value as Measurement
      change({ ...item, measurement, sets: item.sets.map(series => ({ ...series, ...setTarget(measurement) })) })
    }}><option value="REPS">Repeticiones</option><option value="DURATION">Duración</option></select></label>
    {item.sets.map((series, setIndex) => <SetEditor key={setIndex} series={series} index={setIndex} measurement={item.measurement}
      change={value => change({ ...item, sets: item.sets.map((entry, i) => i === setIndex ? value : entry) })}
      remove={item.sets.length > 1 ? () => change({ ...item, sets: item.sets.filter((_, i) => i !== setIndex) }) : undefined} />)}
    <div className="personal-actions">
      <button className="secondary" type="button" disabled={item.sets.length >= 20}
        onClick={() => change({ ...item, sets: [...item.sets, newSeries('WARMUP', item.measurement)] })}>Añadir aproximación</button>
      <button className="secondary" type="button" disabled={item.sets.length >= 20}
        onClick={() => change({ ...item, sets: [...item.sets, newSeries('WORKING', item.measurement)] })}>Añadir serie efectiva</button>
    </div>
  </details>
}

function DayEditor({ gym, day, change }: { gym: Gym; day: Day; change: (day: Day) => void }) {
  const setExercises = (exercises: Exercise[]) => change({ ...day, exercises })
  return <div className="personal-day">
    <div className="personal-fields">
      <label>Nombre del día<input value={day.title} required maxLength={60} onChange={e => change({ ...day, title: e.target.value })} /></label>
      <label>Tipo de día<select value={day.type} onChange={e => {
        const type = e.target.value as Day['type']
        if (type !== 'TRAINING' && day.exercises.length && !window.confirm('¿Quitar los ejercicios de este día?')) return
        change({ ...day, type, exercises: type === 'TRAINING' ? day.exercises : [] })
      }}>{Object.entries(dayTypes).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
    </div>
    {day.type === 'TRAINING' && <>
      {day.exercises.length === 0 && <p className="empty-state">Añade los ejercicios de este día.</p>}
      {day.exercises.map((item, index) => <ExerciseEditor key={item.id ?? 'draft-' + index} item={item} index={index} count={day.exercises.length}
        change={value => setExercises(day.exercises.map((entry, i) => i === index ? value : entry))}
        remove={() => setExercises(day.exercises.filter((_, i) => i !== index))}
        move={offset => setExercises(moveExercise(day.exercises, index, offset))} />)}
      <CatalogPicker gym={gym} full={day.exercises.length >= 30}
        onAdd={(name, catalogId) => setExercises([...day.exercises, newExercise(name, catalogId)])} />
    </>}
  </div>
}

function PlanEditor({ gym, initial, id }: { gym: Gym; initial: Plan; id?: number }) {
  const [plan, setPlan] = useState(initial)
  const [dayIndex, setDayIndex] = useState(0)
  const [feedback, setFeedback] = useState('')
  const navigate = useNavigate()
  const client = useQueryClient()
  const listPath = `/app/g/${encodeURIComponent(gym.slug)}/rutinas`
  const mutation = useMutation({
    mutationFn: (action: 'save' | 'duplicate' | 'delete'): Promise<PersonalRoutine | void> => {
      if (action === 'delete') return tenantRequest<void>(gym.slug, `${api}/${id}`, { method: 'DELETE' })
      if (action === 'duplicate') return tenantRequest<PersonalRoutine>(gym.slug, `${api}/${id}/duplicate`, { method: 'POST' })
      return tenantRequest<PersonalRoutine>(gym.slug, id ? `${api}/${id}` : api, {
        method: id ? 'PUT' : 'POST',
        body: { name: plan.name, method: plan.method, days: plan.days, revision: plan.revision },
      })
    },
    onSuccess: async (data, action) => {
      if (data) client.setQueryData([...key(gym), data.id], data)
      await client.invalidateQueries({ queryKey: key(gym) })
      if (action === 'delete') navigate(listPath, { replace: true })
      else if (data) {
        setPlan(data)
        setFeedback(action === 'duplicate' ? 'Copia creada.' : 'Rutina guardada.')
        if (data.id !== id) navigate(listPath + '/personales/' + data.id, { replace: true })
      }
    },
  })
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const invalid = plan.days.findIndex(day => !day.title.trim() || day.exercises.some(exercise => !exercise.name.trim()
      || exercise.sets.some(series => series.restSeconds === null || (exercise.measurement === 'DURATION'
        ? !series.durationSeconds
        : !series.minReps || !series.maxReps || series.maxReps < series.minReps))))
    if (invalid >= 0 || !plan.name.trim()) {
      if (invalid >= 0) setDayIndex(invalid)
      setFeedback('Revisa el nombre y las series de la rutina.')
      return
    }
    setFeedback('')
    mutation.mutate('save')
  }
  return <section className="personal-section">
    <Link to={listPath}>Volver a Mis rutinas</Link>
    <h1>{id ? 'Editar rutina personal' : 'Nueva rutina personal'}</h1>
    {id && <Link to={`/app/g/${encodeURIComponent(gym.slug)}/entrenar?source=PERSONAL&routine=${id}`}>Entrenar con esta rutina</Link>}
    <form onSubmit={save} noValidate>
      <fieldset className="personal-plan" disabled={mutation.isPending}>
        <div className="personal-fields">
          <label>Nombre de la rutina<input value={plan.name} required maxLength={100}
            onChange={e => setPlan({ ...plan, name: e.target.value })} /></label>
          <label>Método<select value={plan.method} onChange={e => setPlan({ ...plan, method: e.target.value as Plan['method'] })}>
            {Object.entries(methods).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
        </div>
        <div className="personal-week" role="group" aria-label="Días de la semana">
          {weekdayNames.map((weekday, index) => <button type="button" key={weekday} className="secondary"
            aria-pressed={dayIndex === index} onClick={() => setDayIndex(index)}>
            <strong>{weekday}</strong><small>{plan.days[index]?.title}</small>
          </button>)}
        </div>
        <h2>{weekdayNames[dayIndex]}</h2>
        <DayEditor key={dayIndex} gym={gym} day={plan.days[dayIndex]!}
          change={day => setPlan({ ...plan, days: plan.days.map((value, index) => index === dayIndex ? day : value) })} />
        <div className="personal-actions">
          <button className="primary" type="submit">Guardar rutina</button>
          {id && <><button type="button" className="secondary" onClick={() => mutation.mutate('duplicate')}>Duplicar rutina guardada</button>
            <button type="button" className="secondary" onClick={() => {
              if (window.confirm('¿Eliminar esta rutina personal?')) mutation.mutate('delete')
            }}>Eliminar rutina</button></>}
        </div>
      </fieldset>
      {feedback && <p role="status">{feedback}</p>}
      {mutation.isError && <BillingProblem gym={gym} error={mutation.error}
        fallback={mutation.error instanceof ApiError && mutation.error.status === 409
          ? 'La rutina cambió o alcanzaste el límite. Vuelve a Mis rutinas y comprueba tus cambios.'
          : 'No se pudo guardar la operación. Revisa los campos e inténtalo otra vez.'} />}
    </form>
  </section>
}

function SavedPlan({ gym }: { gym: Gym }) {
  const id = Number(useParams().id)
  const query = useQuery({ queryKey: [...key(gym), id], queryFn: ({ signal }) =>
    tenantRequest<PersonalRoutine>(gym.slug, `${api}/${id}`, { signal }), enabled: Number.isSafeInteger(id) && id > 0 })
  if (!Number.isSafeInteger(id) || id <= 0) return <p role="alert">Rutina personal no disponible.</p>
  if (query.isPending) return <p role="status">Cargando rutina personal…</p>
  if (query.isError) return <BillingProblem gym={gym} error={query.error} fallback="Rutina personal no disponible." />
  return <PlanEditor key={id} gym={gym} id={id} initial={query.data} />
}

export function PersonalRoutes({ gym }: { gym: Gym }) {
  return <Routes>
    <Route path="nueva" element={<PlanEditor key="blank" gym={gym} initial={blankPlan()} />} />
    <Route path="torso-pierna" element={<PlanEditor key="template" gym={gym} initial={torsoPierna()} />} />
    <Route path=":id" element={<SavedPlan gym={gym} />} />
  </Routes>
}
