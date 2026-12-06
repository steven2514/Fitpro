import { useState, type ReactNode } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { gymKeys, type Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { listClients } from '../clients/api'
import { listTrainers } from '../trainers/api'
import { Pager, ProfileProblem } from '../../shared/profiles'
import { classKeys, days } from './api'

export const classPath = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/clases`
export const managesClasses = (gym: Gym) => gym.role === 'GYM_OWNER' || gym.role === 'GYM_ADMIN'
export const dayLabel = (day: string) => days.find(([id]) => id === day)?.[1] ?? day

export function ClassHeading({ gym, title, children }: { gym: Gym; title: string; children?: ReactNode }) {
  return <header className="client-heading">
    <Link to={classPath(gym)}>Clases</Link><h1>{title}</h1>{children}
  </header>
}

export function ClassProblem({ error, gym, fallback }: { error: unknown; gym: Gym; fallback: string }) {
  const detail = error instanceof ApiError && error.status === 409 ? error.problem?.detail : undefined
  return <ProfileProblem error={error} gym={gym} fallback={detail || fallback} />
}

export function useClassChanges(gym: string) {
  const client = useQueryClient()
  return async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: classKeys.all(gym) }),
      client.invalidateQueries({ queryKey: gymKeys.dashboard(gym) }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'charts'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'trainers', 'detail'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'clients', 'detail'] }),
    ])
  }
}

export interface Choice { id: number; label: string }

export function ProfilePicker({ gym, kind, selected, onChange, disabled = false, legend, includeInactive = false }: {
  gym: Gym; kind: 'trainer' | 'client'; selected: Choice | null; onChange: (choice: Choice | null) => void; disabled?: boolean; legend?: string; includeInactive?: boolean
}) {
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState({ q: '', page: 0 })
  const trainer = kind === 'trainer'
  const people = useQuery({
    queryKey: ['gym', gym.slug, trainer ? 'trainers' : 'clients', 'class-picker', filter, includeInactive],
    queryFn: async ({ signal }) => {
      if (trainer) {
        const data = await listTrainers(gym.slug, filter.q, 'ACTIVE', filter.page, signal)
        return { ...data, items: data.items.map(row => ({ id: row.id, label: row.nombre })) }
      }
      const data = await listClients(gym.slug, filter.q, includeInactive ? '' : 'ACTIVE', filter.page, signal)
      return { ...data, items: data.items.map(row => ({ id: row.id, label: `${row.nombre} ${row.apellido}` })) }
    },
  })
  const choices = people.data?.items ?? []
  const options = selected && !choices.some(row => row.id === selected.id) ? [selected, ...choices] : choices
  return <fieldset className="class-picker" disabled={disabled}>
    <legend>{legend ?? (trainer ? 'Entrenador asignado' : 'Socio que quieres inscribir')}</legend>
    <div className="class-picker-search">
      <input type="search" aria-label={trainer ? 'Buscar entrenador' : 'Buscar socio'} maxLength={100}
        value={search} onChange={event => setSearch(event.target.value)}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); setFilter({ q: search.trim(), page: 0 }) } }} />
      <button type="button" className="secondary" onClick={() => setFilter({ q: search.trim(), page: 0 })}>Buscar</button>
    </div>
    <label htmlFor={`class-pick-${kind}`}>{trainer ? 'Entrenador' : 'Socio'}</label>
    <select id={`class-pick-${kind}`} value={selected?.id ?? ''} onChange={event =>
      onChange(options.find(row => row.id === Number(event.target.value)) ?? null)}>
      <option value="">{trainer ? 'Sin asignar' : 'Selecciona un socio'}</option>
      {options.map(row => <option key={row.id} value={row.id}>{row.label} (#{row.id})</option>)}
    </select>
    {people.isPending && <p role="status">Cargando perfiles…</p>}
    {people.isError && <ClassProblem error={people.error} gym={gym} fallback="No pudimos cargar los perfiles." />}
    {people.isSuccess && choices.length === 0 && <p className="empty-state">No hay coincidencias.</p>}
    {people.isSuccess && people.data.total > people.data.size && <Pager {...people.data} change={page => setFilter({ ...filter, page })} />}
  </fieldset>
}
