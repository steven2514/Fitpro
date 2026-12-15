import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Link, Route, Routes, useLocation } from 'react-router'
import type { Gym } from '../../api/auth'
import { Pager } from '../../shared/profiles'
import { BillingProblem } from '../subscriptions/shared'
import { workoutKeys, workouts } from './api'
import { CatalogForm, CatalogList, CatalogRecord } from './catalog'
import { WorkoutRecord } from './detail'
import { canEdit, canManage, workoutPath } from './shared'
import { PersonalList, PersonalRoutes } from './personal'
import { WorkoutForm } from './workout-form'

export function WorkoutResults({ gym, client, trainer, q = '', level = '' }: {
  gym: Gym; client?: number; trainer?: number; q?: string; level?: string
}) {
  const [page, setPage] = useState(0)
  const query = useQuery({
    queryKey: [...workoutKeys.all(gym.slug), 'list', { client, trainer, q, level, page }],
    queryFn: ({ signal }) => workouts(gym.slug, q, level, page, signal, client, trainer),
  })
  if (query.isPending) return <p role="status">Cargando rutinas…</p>
  if (query.isError) return <><BillingProblem gym={gym} error={query.error} fallback="No pudimos cargar las rutinas." />
    <button className="secondary" onClick={() => void query.refetch()}>Reintentar</button></>
  return <>
    {query.data.items.length ? <ul className="client-list" aria-label="Rutinas">
      {query.data.items.map(row => <li key={row.id}><Link to={`${workoutPath(gym)}/${row.id}`}>
        <strong>{row.nombre}</strong><span>{row.objetivo || 'Sin objetivo registrado'}</span>
        <span>{row.nivel || 'Sin nivel'}{canEdit(gym) && row.socio ? ` · ${row.socio}` : ''}</span>
      </Link></li>)}
    </ul> : <p className="empty-state">No hay rutinas en esta página.</p>}
    <Pager {...query.data} change={setPage} />
  </>
}

export function RelatedWorkouts({ gym, client, trainer }: { gym: Gym; client?: number; trainer?: number }) {
  const [open, setOpen] = useState(false)
  return <section className="billing-history">
    <h2>Rutinas asignadas</h2>
    <button type="button" className="secondary" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Ocultar rutinas' : 'Ver rutinas'}</button>
    {open && <WorkoutResults gym={gym} client={client} trainer={trainer} />}
  </section>
}

function WorkoutList({ gym }: { gym: Gym }) {
  const location = useLocation()
  const [filter, setFilter] = useState({ q: '', level: '' })
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setFilter({ q: String(form.get('q')).trim(), level: String(form.get('level')).trim() })
  }
  return <section>
    <header className="client-title"><h1>{gym.role === 'MEMBER' ? 'Mis rutinas' : 'Rutinas'}</h1>
      {canEdit(gym) && <div className="client-actions"><Link className="secondary action-link" to="catalogo">Catálogo de ejercicios</Link>
        <Link className="primary action-link" to="nueva">Crear rutina</Link></div>}
    </header>
    {location.state?.success && <p role="status" className="success-state">{location.state.success}</p>}
    {gym.role === 'MEMBER' && <><PersonalList gym={gym} /><h2>Rutinas asignadas por entrenadores</h2></>}
    <form className="client-filters" onSubmit={search}>
      <div><label htmlFor="routine-query">Buscar rutina</label><input id="routine-query" name="q" type="search" maxLength={100} /></div>
      <div><label htmlFor="routine-level">Nivel</label><input id="routine-level" name="level" maxLength={50} /></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    <WorkoutResults gym={gym} key={JSON.stringify(filter)} {...filter} />
  </section>
}
function Denied() { return <p role="alert" className="notice">Tu rol no permite realizar esta operación.</p> }
export function Workouts({ gym }: { gym: Gym }) {
  return <Routes>
    <Route index element={<WorkoutList gym={gym} />} />
    <Route path="personales/*" element={gym.role === 'MEMBER' ? <PersonalRoutes key={gym.slug} gym={gym} /> : <Denied />} />
    <Route path="nueva" element={canEdit(gym) ? <WorkoutForm gym={gym} /> : <Denied />} />
    <Route path=":id" element={<WorkoutRecord gym={gym} />} />
    <Route path=":id/editar" element={canEdit(gym) ? <WorkoutRecord gym={gym} edit /> : <Denied />} />
    <Route path="catalogo" element={canEdit(gym) ? <CatalogList gym={gym} /> : <Denied />} />
    <Route path="catalogo/nuevo" element={canManage(gym) ? <CatalogForm gym={gym} /> : <Denied />} />
    <Route path="catalogo/:catalogId" element={canEdit(gym) ? <CatalogRecord gym={gym} /> : <Denied />} />
    <Route path="catalogo/:catalogId/editar" element={canManage(gym) ? <CatalogRecord gym={gym} edit /> : <Denied />} />
    <Route path="*" element={<p role="alert" className="notice">Rutina no disponible.</p>} />
  </Routes>
}
