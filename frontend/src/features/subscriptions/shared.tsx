import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { gymKeys, type Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { Pager, ProfileProblem } from '../../shared/profiles'
import type { Choice } from '../classes/shared'
import { listPlans, subscriptionKeys, type Subscription } from './api'

export const root = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}`
export const canManage = (gym: Gym) => gym.role === 'GYM_OWNER' || gym.role === 'GYM_ADMIN'
const pesos = new Intl.NumberFormat('es-CO')
export const cop = (amount: number) => `${pesos.format(amount)} COP`
export function stateLabel(row: Subscription) {
  if (row.estado === 'CANCELADA') return 'Cancelada'
  if (row.estado === 'VENCIDA') return 'Vencida'
  if (row.proximaAVencer) return 'Próxima a vencer'
  return row.vigente ? 'Vigente' : 'Programada'
}

export function useSubscriptionChanges(gym: string) {
  const client = useQueryClient()
  return async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: subscriptionKeys.all(gym) }),
      client.invalidateQueries({ queryKey: subscriptionKeys.plans(gym) }),
      client.invalidateQueries({ queryKey: gymKeys.dashboard(gym) }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'charts'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'clients', 'detail'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'classes'] }),
    ])
  }
}

export function BillingProblem({ error, gym, fallback }: { error: unknown; gym: Gym; fallback: string }) {
  const detail = error instanceof ApiError && error.status === 409 ? error.problem?.detail : undefined
  return <ProfileProblem error={error} gym={gym} fallback={detail || fallback} />
}

export function ActionConfirm({ title, description, pending, cancel, confirm }: {
  title: string; description: string; pending: boolean; cancel: () => void; confirm: () => void
}) {
  return <section className="client-confirm" role="alertdialog" aria-label={title}>
    <h2>{title}</h2><p>{description}</p><div className="client-actions">
      <button type="button" className="secondary" disabled={pending} onClick={cancel}>Volver</button>
      <button type="button" className="secondary" disabled={pending} onClick={confirm}>{pending ? 'Procesando…' : 'Confirmar'}</button>
    </div>
  </section>
}

export function PlanPicker({ gym, active, selected, choose, exclude }: {
  gym: Gym; active: boolean; selected: Choice | null; choose: (value: Choice | null) => void; exclude?: number
}) {
  const [page, setPage] = useState(0)
  const query = useQuery({
    queryKey: [...subscriptionKeys.plans(gym.slug), 'picker', active, page],
    queryFn: ({ signal }) => listPlans(gym.slug, active, page, signal),
  })
  const choices = (query.data?.items ?? []).filter(row => row.id !== exclude).map(row => ({
    id: row.id, label: `${row.nombre}${active ? ` · ${cop(row.precioContrato)}` : row.activo ? '' : ' · Inactivo'}`,
  }))
  const options = selected && !choices.some(row => row.id === selected.id) ? [selected, ...choices] : choices
  return <div className="class-picker">
    <label htmlFor="subscription-plan">Plan</label>
    <select id="subscription-plan" value={selected?.id ?? ''} onChange={event => choose(
      options.find(row => row.id === Number(event.target.value)) ?? null,
    )}>
      <option value="">{active ? 'Selecciona un plan' : 'Todos los planes'}</option>
      {options.map(row => <option key={row.id} value={row.id}>{row.label}</option>)}
    </select>
    {query.isPending && <p role="status">Cargando planes…</p>}
    {query.isError && <BillingProblem error={query.error} gym={gym} fallback="No pudimos consultar los planes." />}
    {query.isSuccess && choices.length === 0 && <p className="empty-state">No hay planes en esta página.</p>}
    {query.isSuccess && (query.data.total > query.data.size || page > 0) && <Pager {...query.data} change={setPage} />}
  </div>
}
