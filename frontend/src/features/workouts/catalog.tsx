import { useState, type FormEvent, type ReactNode } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ActionConfirm, BillingProblem } from '../subscriptions/shared'
import { Pager } from '../../shared/profiles'
import { catalog, catalogEntry, removeCatalog, saveCatalog, workoutKeys, type CatalogEntry, type CatalogFields } from './api'
import { canManage, positiveId, useWorkoutChanges, workoutPath } from './shared'

export function useCatalog(gym: Gym, purpose: 'list' | 'picker') {
  const [filter, setFilter] = useState({ q: '', group: '', page: 0 })
  const data = useQuery({
    queryKey: [...workoutKeys.catalog(gym.slug), purpose, filter],
    queryFn: ({ signal }) => catalog(gym.slug, filter.q, filter.group, filter.page, signal),
  })
  return { data, filter, setFilter }
}
export type CatalogQuery = ReturnType<typeof useCatalog>

export function CatalogSearch({ query, prefix, children }: { query: CatalogQuery; prefix: string; children?: ReactNode }) {
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    query.setFilter({ q: String(form.get('q')).trim(), group: String(form.get('group')).trim(), page: 0 })
  }
  return <form className="client-filters" onSubmit={submit}>
    <div><label htmlFor={`${prefix}-q`}>Buscar ejercicio</label><input id={`${prefix}-q`} name="q" type="search" maxLength={100} /></div>
    <div><label htmlFor={`${prefix}-group`}>Grupo muscular</label><input id={`${prefix}-group`} name="group" maxLength={80} /></div>
    <button className="secondary">Aplicar filtros</button>{children}
  </form>
}

export function CatalogList({ gym }: { gym: Gym }) {
  const query = useCatalog(gym, 'list')
  const location = useLocation()
  return <section>
    <header className="client-title"><h1>Catálogo de ejercicios</h1>
      {canManage(gym) && <Link className="primary action-link" to="nuevo">Crear ejercicio de catálogo</Link>}
    </header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <CatalogSearch query={query} prefix="catalog" />
    {query.data.isPending && <p role="status">Cargando catálogo…</p>}
    {query.data.isError && <><BillingProblem error={query.data.error} gym={gym} fallback="No pudimos cargar el catálogo." />
      <button className="secondary" onClick={() => void query.data.refetch()}>Reintentar</button></>}
    {query.data.isSuccess && <>
      {query.data.data.items.length ? <ul className="client-list" aria-label="Ejercicios de catálogo">
        {query.data.data.items.map(row => <li key={row.id}><Link to={String(row.id)}>
          <strong>{row.nombre}</strong><span>{row.grupoMuscular}</span>
        </Link></li>)}
      </ul> : <p className="empty-state">No hay ejercicios en esta página.</p>}
      <Pager {...query.data.data} change={page => query.setFilter({ ...query.filter, page })} />
    </>}
  </section>
}

export function ExerciseTextFields({ row, prefix, groupRequired = false, locked = false }: {
  row?: Partial<CatalogFields>; prefix: string; groupRequired?: boolean; locked?: boolean
}) {
  return <>
    <div><label htmlFor={`${prefix}-name`}>Nombre</label><input id={`${prefix}-name`} name="nombre" maxLength={100}
      defaultValue={row?.nombre ?? ''} readOnly={locked} required /></div>
    <div><label htmlFor={`${prefix}-group`}>Grupo muscular</label><input id={`${prefix}-group`} name="grupo" maxLength={80}
      defaultValue={row?.grupoMuscular ?? ''} readOnly={locked} required={groupRequired} /></div>
    <div><label htmlFor={`${prefix}-description`}>Descripción</label><textarea id={`${prefix}-description`} name="descripcion"
      defaultValue={row?.descripcion ?? ''} readOnly={locked} maxLength={1000} rows={2} /></div>
    <div><label htmlFor={`${prefix}-instructions`}>Instrucciones</label><textarea id={`${prefix}-instructions`} name="instrucciones"
      defaultValue={row?.instrucciones ?? ''} readOnly={locked} maxLength={4000} rows={4} /></div>
  </>
}
export function readExerciseText(form: FormData) {
  const read = (key: string) => String(form.get(key) ?? '').trim()
  return { nombre: read('nombre'), grupoMuscular: read('grupo'),
    descripcion: read('descripcion') || null, instrucciones: read('instrucciones') || null }
}

export function CatalogForm({ gym, item }: { gym: Gym; item?: CatalogEntry }) {
  const [invalid, setInvalid] = useState(false)
  const navigate = useNavigate()
  const changed = useWorkoutChanges(gym.slug)
  const save = useMutation({
    mutationFn: (data: CatalogFields) => saveCatalog(gym.slug, data, item?.id),
    onSuccess: async row => {
      await changed()
      navigate(`${workoutPath(gym)}/catalogo/${row.id}`, { replace: true, state: { success: 'Ejercicio de catálogo guardado.' } })
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = readExerciseText(new FormData(event.currentTarget))
    if (!data.nombre || !data.grupoMuscular) { setInvalid(true); return }
    setInvalid(false)
    save.mutate(data)
  }
  return <section>
    <header className="client-heading"><Link to={`${workoutPath(gym)}/catalogo`}>Catálogo</Link><h1>{item ? 'Editar ejercicio de catálogo' : 'Crear ejercicio de catálogo'}</h1></header>
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}><ExerciseTextFields row={item} prefix="catalog-form" groupRequired /></fieldset>
      {invalid && <p role="alert" className="notice">Escribe el nombre y el grupo muscular.</p>}
      {save.isError && <BillingProblem gym={gym} error={save.error} fallback="No pudimos guardar el ejercicio de catálogo." />}
      <div className="client-actions">
        <button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar ejercicio de catálogo'}</button>
        <Link className="secondary action-link" to={`${workoutPath(gym)}/catalogo`}>Cancelar</Link>
      </div>
    </form>
  </section>
}

function CatalogDetail({ gym, item }: { gym: Gym; item: CatalogEntry }) {
  const [confirm, setConfirm] = useState(false)
  const location = useLocation()
  const navigate = useNavigate()
  const changed = useWorkoutChanges(gym.slug)
  const removal = useMutation({
    mutationFn: () => removeCatalog(gym.slug, item.id),
    onSuccess: () => {
      navigate(`${workoutPath(gym)}/catalogo`, { replace: true, state: { success: 'Ejercicio de catálogo eliminado.' } })
      void changed()
    },
  })
  return <section>
    <header className="client-heading"><Link to={`${workoutPath(gym)}/catalogo`}>Catálogo</Link><h1>{item.nombre}</h1></header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <p className="member-status">{item.grupoMuscular}</p>
    {item.descripcion && <p className="plan-benefits">{item.descripcion}</p>}
    <h2>Instrucciones</h2><p className="plan-benefits">{item.instrucciones || 'Sin instrucciones registradas.'}</p>
    {canManage(gym) && <div className="client-actions"><Link className="secondary action-link" to="editar">Editar ejercicio de catálogo</Link>
      <button className="secondary danger-action" onClick={() => setConfirm(true)}>Eliminar del catálogo</button></div>}
    {confirm && <ActionConfirm title="¿Eliminar este ejercicio del catálogo?" description="Las copias guardadas en las rutinas se conservan."
      pending={removal.isPending} cancel={() => setConfirm(false)} confirm={() => removal.mutate()} />}
    {removal.isError && <BillingProblem error={removal.error} gym={gym} fallback="No pudimos eliminar el ejercicio de catálogo." />}
  </section>
}
export function CatalogRecord({ gym, edit = false }: { gym: Gym; edit?: boolean }) {
  const id = positiveId(useParams().catalogId)
  const row = useQuery({ queryKey: [...workoutKeys.catalog(gym.slug), 'detail', id],
    queryFn: ({ signal }) => catalogEntry(gym.slug, id, signal), enabled: !!id })
  if (!id) return <p role="alert" className="notice">Ejercicio de catálogo no disponible.</p>
  if (row.isPending) return <p role="status">Cargando ejercicio…</p>
  if (row.isError) return <BillingProblem gym={gym} error={row.error} fallback="Ejercicio no disponible en este catálogo." />
  return edit ? <CatalogForm key={id} gym={gym} item={row.data} /> : <CatalogDetail key={id} gym={gym} item={row.data} />
}
