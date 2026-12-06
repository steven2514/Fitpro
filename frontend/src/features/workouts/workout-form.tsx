import { useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import type { Gym } from '../../api/auth'
import { ProfilePicker, type Choice } from '../classes/shared'
import { getStudents, getTrainer } from '../trainers/api'
import { Pager, ProfileProblem } from '../../shared/profiles'
import { createWorkout, editWorkout, type Workout, type WorkoutFields } from './api'
import { canManage, useWorkoutChanges, workoutPath } from './shared'

function StudentPicker({ gym, selected, choose }: { gym: Gym; selected: Choice | null; choose: (row: Choice | null) => void }) {
  const [page, setPage] = useState(0)
  const trainer = useQuery({
    queryKey: ['gym', gym.slug, 'trainers', 'detail', 'me'],
    queryFn: ({ signal }) => getTrainer(gym.slug, 'me', signal),
  })
  const id = trainer.data?.id
  const students = useQuery({
    queryKey: ['gym', gym.slug, 'trainers', 'detail', id, 'students', page],
    queryFn: ({ signal }) => {
      if (!id) throw new Error('Falta el perfil de entrenador')
      return getStudents(gym.slug, id, page, signal)
    },
    enabled: !!id,
  })
  const choices = (students.data?.items ?? []).map(row => ({ id: row.id, label: `${row.nombre} ${row.apellido}` }))
  if (selected && !choices.some(row => row.id === selected.id)) choices.unshift(selected)
  return <div className="class-picker">
    <label htmlFor="workout-student">Alumno autorizado</label>
    <select id="workout-student" value={selected?.id ?? ''} onChange={event =>
      choose(choices.find(row => row.id === Number(event.target.value)) ?? null)}>
      <option value="">Selecciona un alumno</option>{choices.map(row => <option key={row.id} value={row.id}>{row.label}</option>)}
    </select>
    {(trainer.isPending || students.isFetching) && <p role="status">Cargando alumnos…</p>}
    {(trainer.isError || students.isError) && <ProfileProblem gym={gym} error={trainer.error ?? students.error} fallback="No pudimos consultar tus alumnos." />}
    {students.isSuccess && students.data.items.length === 0 && <p className="empty-state">No hay alumnos autorizados en esta página.</p>}
    {students.isSuccess && <Pager {...students.data} change={setPage} />}
  </div>
}

export function WorkoutForm({ gym, row }: { gym: Gym; row?: Workout }) {
  const [client, setClient] = useState<Choice | null>(null)
  const [trainer, setTrainer] = useState<Choice | null>(null)
  const [invalid, setInvalid] = useState(false)
  const navigate = useNavigate()
  const changed = useWorkoutChanges(gym.slug)
  const save = useMutation({
    mutationFn: (data: WorkoutFields) => {
      if (row) return editWorkout(gym.slug, row.id, data)
      if (client) return createWorkout(gym.slug, data, client.id, trainer?.id ?? null)
      throw new Error('Falta el socio')
    },
    onSuccess: async result => {
      await changed()
      navigate(`${workoutPath(gym)}/${result.id}`, { replace: true, state: { success: row ? 'Rutina actualizada.' : 'Rutina creada.' } })
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const read = (key: string) => String(form.get(key) ?? '').trim()
    const nombre = read('nombre')
    if (!nombre || (!row && !client)) { setInvalid(true); return }
    setInvalid(false)
    save.mutate({ nombre, objetivo: read('objetivo') || null, nivel: read('nivel') || null })
  }
  return <section>
    <header className="client-heading"><Link to={workoutPath(gym)}>Rutinas</Link><h1>{row ? 'Editar rutina' : 'Crear rutina'}</h1></header>
    <form className="client-form workout-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}>
        <div><label htmlFor="workout-name">Nombre</label><input id="workout-name" name="nombre" defaultValue={row?.nombre} maxLength={50} required /></div>
        <div><label htmlFor="workout-goal">Objetivo</label><input id="workout-goal" name="objetivo" defaultValue={row?.objetivo ?? ''} maxLength={100} /></div>
        <div><label htmlFor="workout-level">Nivel</label><input id="workout-level" name="nivel" defaultValue={row?.nivel ?? ''} maxLength={50} /></div>
        {!row && (canManage(gym) ? <>
          <ProfilePicker gym={gym} kind="client" selected={client} onChange={setClient} legend="Socio de la rutina" />
          <ProfilePicker gym={gym} kind="trainer" selected={trainer} onChange={setTrainer} />
          <p className="client-help">Si asignas un entrenador, el socio debe ser uno de sus alumnos autorizados.</p>
        </> : <StudentPicker gym={gym} selected={client} choose={setClient} />)}
      </fieldset>
      {invalid && <p className="notice" role="alert">Escribe un nombre y selecciona un socio para la rutina.</p>}
      {save.isError && <ProfileProblem error={save.error} gym={gym} fallback="No pudimos guardar la rutina. Comprueba que el socio y el entrenador estén autorizados." />}
      <div className="client-actions"><button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar rutina'}</button>
        <Link className="secondary action-link" to={row ? `${workoutPath(gym)}/${row.id}` : workoutPath(gym)}>Cancelar</Link></div>
    </form>
  </section>
}
