import { useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import type { Gym } from '../../api/auth'
import { days, saveClass, type ClassFields, type Day, type Scheduled } from './api'
import { ClassHeading, ClassProblem, classPath, ProfilePicker, type Choice, useClassChanges } from './shared'

export function ClassForm({ gym, entry }: { gym: Gym; entry?: Scheduled }) {
  const [trainer, setTrainer] = useState<Choice | null>(() => entry?.entrenadorId
    ? { id: entry.entrenadorId, label: entry.entrenador ?? 'Entrenador asignado' } : null)
  const [invalid, setInvalid] = useState(false)
  const navigate = useNavigate()
  const changed = useClassChanges(gym.slug)
  const save = useMutation({
    mutationFn: (data: ClassFields) => saveClass(gym.slug, data, entry?.id),
    onSuccess: async row => {
      await changed()
      navigate(`${classPath(gym)}/${row.id}`, { replace: true, state: { success: entry ? 'Clase actualizada.' : 'Clase creada.' } })
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const read = (key: string) => String(form.get(key) ?? '').trim()
    const nombre = read('nombre')
    const capacidad = Number(read('capacidad'))
    const duracionMinutos = Number(read('duracion'))
    const hora = read('hora')
    const valid = !!nombre && Number.isInteger(capacidad) && capacidad >= (entry?.inscritos || 1)
      && capacidad <= 2147483647 && Number.isInteger(duracionMinutos) && duracionMinutos >= 1 && duracionMinutos <= 1440
      && /^\d{2}:\d{2}$/.test(hora)
    setInvalid(!valid)
    if (valid) save.mutate({
      nombre, descripcion: read('descripcion') || null, capacidad, duracionMinutos,
      hora: entry?.hora.slice(0, 5) === hora ? entry.hora : hora,
      diaSemana: read('dia') as Day, entrenadorId: trainer?.id ?? null,
    })
  }
  return <section>
    <ClassHeading gym={gym} title={entry ? 'Editar clase' : 'Crear clase'} />
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}>
        <div><label htmlFor="class-name">Nombre</label><input id="class-name" name="nombre" maxLength={50} defaultValue={entry?.nombre} required /></div>
        <div><label htmlFor="class-description">Descripción</label><textarea id="class-description" name="descripcion"
          maxLength={2000} defaultValue={entry?.descripcion ?? ''} rows={3} /></div>
        <div><label htmlFor="class-form-day">Día de la semana</label><select id="class-form-day" name="dia" defaultValue={entry?.diaSemana ?? 'MONDAY'}>
          {days.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></div>
        <div className="class-form-grid">
          <div><label htmlFor="class-time">Hora</label><input id="class-time" name="hora" type="time" defaultValue={entry?.hora.slice(0, 5)} required /></div>
          <div><label htmlFor="class-duration">Duración (min)</label><input id="class-duration" name="duracion" type="number"
            min={1} max={1440} defaultValue={entry?.duracionMinutos ?? 60} required /></div>
          <div><label htmlFor="class-capacity">Capacidad</label><input id="class-capacity" name="capacidad" type="number"
            min={entry?.inscritos || 1} max={2147483647} defaultValue={entry?.capacidad} required /></div>
        </div>
        <ProfilePicker gym={gym} kind="trainer" selected={trainer} onChange={setTrainer} />
      </fieldset>
      {invalid && <p className="notice" role="alert">Revisa el nombre, la hora, la duración y la capacidad de la clase.</p>}
      {save.isError && <ClassProblem gym={gym} error={save.error}
        fallback="No pudimos guardar la clase. Verifica el horario y el entrenador seleccionado." />}
      <div className="client-actions">
        <button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar clase'}</button>
        <Link className="secondary action-link" to={entry ? `${classPath(gym)}/${entry.id}` : classPath(gym)}>Cancelar</Link>
      </div>
    </form>
  </section>
}
