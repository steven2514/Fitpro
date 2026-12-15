import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { Pager } from '../../shared/profiles'
import { ActionConfirm, BillingProblem } from '../subscriptions/shared'
import { CatalogSearch, ExerciseTextFields, readExerciseText, useCatalog } from './catalog'
import { exercises, removeExercise, removeWorkout, saveExercise, workout, workoutKeys, type CatalogEntry,
  type Exercise, type ExerciseFields, type Workout } from './api'
import { canEdit, positiveId, useWorkoutChanges, workoutPath } from './shared'
import { WorkoutForm } from './workout-form'

function TemplatePicker({ gym, choose }: { gym: Gym; choose: (entry: CatalogEntry) => void }) {
  const query = useCatalog(gym, 'picker')
  const rows = query.data.data
  return <section className="class-panel" aria-label="Seleccionar ejercicio de catálogo">
    <CatalogSearch query={query} prefix="exercise-picker" />
    {query.data.isPending && <p role="status">Cargando catálogo…</p>}
    {query.data.isError && <BillingProblem error={query.data.error} gym={gym} fallback="No pudimos cargar el catálogo." />}
    {rows && <>
      {rows.items.length === 0 ? <p className="empty-state">No hay ejercicios en esta página.</p> :
        <ul className="class-participants">{rows.items.map(item => <li key={item.id}>
          <strong>{item.nombre} · {item.grupoMuscular}</strong>
          <button type="button" className="secondary" onClick={() => choose(item)} aria-label={`Usar ${item.nombre}`}>Usar ejercicio</button>
        </li>)}</ul>}
      <Pager {...rows} change={page => query.setFilter({ ...query.filter, page })} />
    </>}
  </section>
}

function ExerciseEditor({ gym, routine, row, finish }: { gym: Gym; routine: number; row?: Exercise; finish: () => void }) {
  const [template, setTemplate] = useState<CatalogEntry>()
  const [catalogOpen, setCatalogOpen] = useState(false)
  const [invalid, setInvalid] = useState(false)
  const changed = useWorkoutChanges(gym.slug)
  const save = useMutation({
    mutationFn: (data: ExerciseFields) => saveExercise(gym.slug, routine, data, row?.id),
    onSuccess: async () => { await changed(); finish() },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const text = readExerciseText(values)
    const number = (key: string) => Number(String(values.get(key) || 'NaN'))
    const series = number('series'), repeticiones = number('repeticiones'), descansoSegundos = number('descanso')
    const orden = values.get('orden') === '' ? null : number('orden')
    const valid = !!text.nombre && Number.isInteger(series) && series >= 1 && series <= 1000
      && Number.isInteger(repeticiones) && repeticiones >= 1 && repeticiones <= 10000
      && Number.isInteger(descansoSegundos) && descansoSegundos >= 0 && descansoSegundos <= 86400
      && (orden === null || Number.isInteger(orden) && orden >= 1 && orden <= 10000)
    setInvalid(!valid)
    if (valid) save.mutate({ ...text, grupoMuscular: text.grupoMuscular || null, series,
      repeticiones, descansoSegundos, orden, catalogoId: template?.id })
  }
  const fields = template ?? (row ? { ...row, grupoMuscular: row.grupoMuscular ?? '' } : undefined)
  return <section className="class-panel">
    <h2>{row ? 'Editar ejercicio' : 'Añadir ejercicio'}</h2>
    <div className="client-actions">
      <button type="button" className="secondary" aria-expanded={catalogOpen} onClick={() => setCatalogOpen(!catalogOpen)}>Elegir del catálogo</button>
      {template && <button type="button" className="secondary" onClick={() => setTemplate(undefined)}>Quitar selección</button>}
    </div>
    {catalogOpen && <TemplatePicker gym={gym} choose={entry => { setTemplate(entry); setCatalogOpen(false) }} />}
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}>
        <ExerciseTextFields key={template?.id ?? 'manual'} row={fields} prefix="workout-exercise" locked={!!template} />
        <div className="workout-dose">
          <div><label htmlFor="exercise-sets">Series</label><input id="exercise-sets" name="series" type="number" required min={1} max={1000} defaultValue={row?.series ?? 3} /></div>
          <div><label htmlFor="exercise-reps">Repeticiones</label><input id="exercise-reps" name="repeticiones" type="number" required min={1} max={10000} defaultValue={row?.repeticiones ?? 10} /></div>
          <div><label htmlFor="exercise-rest">Descanso (s)</label><input id="exercise-rest" name="descanso" type="number" required min={0} max={86400} defaultValue={row?.descansoSegundos ?? 60} /></div>
          <div><label htmlFor="exercise-order">Orden</label><input id="exercise-order" name="orden" type="number" min={1} max={10000} defaultValue={row?.orden ?? ''} /></div>
        </div>
      </fieldset>
      {invalid && <p className="notice" role="alert">Revisa el nombre, las series, repeticiones, descanso y orden.</p>}
      {save.isError && <BillingProblem error={save.error} gym={gym} fallback="No pudimos guardar el ejercicio." />}
      <div className="client-actions"><button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar ejercicio'}</button>
        <button type="button" className="secondary" disabled={save.isPending} onClick={finish}>Volver a la rutina</button></div>
    </form>
  </section>
}

function WorkoutDetail({ gym, row }: { gym: Gym; row: Workout }) {
  const [page, setPage] = useState(0)
  const [editor, setEditor] = useState<Exercise | 'new'>()
  const [confirm, setConfirm] = useState<'workout' | Exercise>()
  const navigate = useNavigate()
  const location = useLocation()
  const exercisesHeading = useRef<HTMLHeadingElement>(null)
  useEffect(() => {
    if (location.hash === '#ejercicios') {
      exercisesHeading.current?.focus({ preventScroll: true })
      exercisesHeading.current?.scrollIntoView?.()
    }
  }, [location.hash])
  const changed = useWorkoutChanges(gym.slug)
  const entries = useQuery({
    queryKey: [...workoutKeys.detail(gym.slug, row.id), 'exercises', page],
    queryFn: ({ signal }) => exercises(gym.slug, row.id, page, signal),
  })
  const removal = useMutation({
    mutationFn: (target: 'workout' | Exercise) => target === 'workout' ? removeWorkout(gym.slug, row.id)
      : removeExercise(gym.slug, row.id, target.id),
    onSuccess: (_, target) => {
      setConfirm(undefined)
      if (target === 'workout') navigate(workoutPath(gym), { replace: true, state: { success: 'Rutina eliminada.' } })
      else setPage(0)
      void changed()
    },
  })
  function ask(target: 'workout' | Exercise) { removal.reset(); setConfirm(target) }
  return <section>
    <header className="client-heading"><Link to={workoutPath(gym)}>Rutinas</Link><h1>{row.nombre}</h1>
      {gym.role === 'MEMBER' && <Link className="primary action-link"
        to={`/app/g/${encodeURIComponent(gym.slug)}/entrenar?source=ASSIGNED&routine=${row.id}`}>Entrenar con esta rutina</Link>}
      {canEdit(gym) && <div className="client-actions"><Link className="secondary action-link" to="editar">Editar rutina</Link>
        <button className="secondary danger-action" onClick={() => ask('workout')}>Eliminar rutina</button></div>}
    </header>
    {location.state?.success && <p role="status" className="success-state">{location.state.success}</p>}
    {removal.isSuccess && removal.variables !== 'workout' && <p role="status" className="success-state">Ejercicio eliminado.</p>}
    <dl className="client-facts">
      {canEdit(gym) && <div><dt>Socio</dt><dd>{row.socio}</dd></div>}
      <div><dt>Entrenador</dt><dd>{row.entrenador || 'Sin asignar'}</dd></div>
      <div><dt>Objetivo</dt><dd>{row.objetivo || 'Sin registrar'}</dd></div>
      <div><dt>Nivel</dt><dd>{row.nivel || 'Sin registrar'}</dd></div>
    </dl>
    {confirm && <ActionConfirm title={confirm === 'workout' ? '¿Eliminar la rutina?' : '¿Eliminar el ejercicio?'}
      description={confirm === 'workout' ? 'La rutina y sus ejercicios se eliminarán de este gimnasio.' : `Se eliminará ${confirm.nombre} de esta rutina.`}
      pending={removal.isPending} cancel={() => setConfirm(undefined)} confirm={() => removal.mutate(confirm)} />}
    {removal.isError && <BillingProblem gym={gym} error={removal.error} fallback="No pudimos completar la eliminación." />}
    <div className="client-title"><h2 id="ejercicios" ref={exercisesHeading} tabIndex={-1}>Ejercicios</h2>
      {canEdit(gym) && !editor && <button className="secondary" onClick={() => setEditor('new')}>Añadir ejercicio</button>}
    </div>
    {editor && <ExerciseEditor key={editor === 'new' ? 'new' : editor.id} gym={gym} routine={row.id}
      row={editor === 'new' ? undefined : editor} finish={() => setEditor(undefined)} />}
    {entries.isPending && <p role="status">Cargando ejercicios…</p>}
    {entries.isError && <BillingProblem gym={gym} error={entries.error} fallback="No pudimos cargar los ejercicios." />}
    {entries.isSuccess && <>
      {entries.data.items.length ? <ol className="routine-exercises">{entries.data.items.map(item => <li key={item.id} className="class-panel">
        <h3>{item.orden == null ? item.nombre : `${item.orden}. ${item.nombre}`}</h3>
        {item.grupoMuscular && <p className="member-status">{item.grupoMuscular}</p>}
        <dl className="client-facts">
          <div><dt>Series</dt><dd>{item.series}</dd></div>
          <div><dt>Repeticiones</dt><dd>{item.repeticiones}</dd></div>
          <div><dt>Descanso</dt><dd>{item.descansoSegundos} s</dd></div>
        </dl>
        {item.descripcion && <p className="plan-benefits">{item.descripcion}</p>}
        {item.instrucciones && <p className="plan-benefits">{item.instrucciones}</p>}
        {canEdit(gym) && <div className="client-actions">
          <button className="secondary" aria-label={`Editar ejercicio ${item.nombre}`} onClick={() => setEditor(item)}>Editar</button>
          <button className="secondary danger-action" aria-label={`Eliminar ejercicio ${item.nombre}`} onClick={() => ask(item)}>Eliminar</button>
        </div>}
      </li>)}</ol> : <p className="empty-state">No hay ejercicios en esta página.</p>}
      <Pager {...entries.data} change={setPage} />
    </>}
  </section>
}

export function WorkoutRecord({ gym, edit }: { gym: Gym; edit?: boolean }) {
  const id = positiveId(useParams().id)
  const row = useQuery({ queryKey: workoutKeys.detail(gym.slug, id),
    queryFn: ({ signal }) => workout(gym.slug, id, signal), enabled: !!id })
  if (!id) return <p role="alert" className="notice">Rutina no disponible.</p>
  if (row.isPending) return <p role="status">Cargando rutina…</p>
  if (row.isError) return <BillingProblem gym={gym} error={row.error} fallback="Rutina no disponible en este gimnasio." />
  return edit ? <WorkoutForm key={id} gym={gym} row={row.data} /> : <WorkoutDetail key={id} gym={gym} row={row.data} />
}
