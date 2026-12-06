import { useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, Route, Routes, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { ApiError } from '../../api/http'
import { ProfilePicker, type Choice } from '../classes/shared'
import { Pager } from '../../shared/profiles'
import { cancel, contract, filterStates, getSubscription, listSubscriptions, renew, subscriptionKeys,
  switchPlan, type Subscription, type SubscriptionFilter } from './api'
import { ActionConfirm, BillingProblem, canManage, cop, PlanPicker, root, stateLabel, useSubscriptionChanges } from './shared'

function SubscriptionRows({ gym, rows }: { gym: Gym; rows: Subscription[] }) {
  return <ul className="client-list billing-rows" aria-label="Suscripciones">
    {rows.map(row => <li key={row.id}><Link to={`${root(gym)}/suscripciones/${row.id}`}>
      <strong>{row.plan}{canManage(gym) ? ` · ${row.socio}` : ''}</strong>
      <span>{cop(row.importeContratado)} contratados</span>
      <span><strong>{stateLabel(row)}</strong><br /><small>Vence el {row.fechaFin}</small></span>
    </Link></li>)}
  </ul>
}

function SubscriptionResults({ gym, filter }: { gym: Gym; filter: SubscriptionFilter }) {
  const [page, setPage] = useState(0)
  const query = useQuery({
    queryKey: [...subscriptionKeys.all(gym.slug), 'list', filter, page],
    queryFn: ({ signal }) => listSubscriptions(gym.slug, filter, page, signal),
  })
  if (query.isPending) return <p role="status">Cargando suscripciones…</p>
  if (query.isError) return <><BillingProblem gym={gym} error={query.error} fallback="No pudimos cargar las suscripciones." />
    <button className="secondary" onClick={() => void query.refetch()}>Reintentar</button></>
  return <>
    {query.data.items.length ? <SubscriptionRows gym={gym} rows={query.data.items} /> :
      <p className="empty-state">No hay suscripciones en esta página.</p>}
    <Pager {...query.data} change={setPage} />
  </>
}

export function SubscriptionHistory({ gym, clientId }: { gym: Gym; clientId: number }) {
  const [open, setOpen] = useState(false)
  return <section className="billing-history">
    <h2>Historial de suscripciones</h2>
    <button type="button" className="secondary" aria-expanded={open} aria-controls="subscription-history"
      onClick={() => setOpen(!open)}>{open ? 'Ocultar historial' : 'Ver historial'}</button>
    <div id="subscription-history">{open && <SubscriptionResults gym={gym} filter={{ clienteId: clientId }} />}</div>
  </section>
}

function SubscriptionList({ gym }: { gym: Gym }) {
  const location = useLocation()
  const [filter, setFilter] = useState<SubscriptionFilter>({})
  const [client, setClient] = useState<Choice | null>(null)
  const [plan, setPlan] = useState<Choice | null>(null)
  const [invalid, setInvalid] = useState(false)
  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const read = (key: string) => String(fields.get(key) ?? '') || undefined
    const venceDesde = read('desde')
    const venceHasta = read('hasta')
    if (venceDesde && venceHasta && venceDesde > venceHasta) { setInvalid(true); return }
    setInvalid(false)
    setFilter({ clienteId: client?.id, planId: plan?.id, estado: read('estado') as SubscriptionFilter['estado'],
      venceDesde, venceHasta })
  }
  return <section>
    <header className="client-title"><h1>{canManage(gym) ? 'Suscripciones' : 'Mis suscripciones'}</h1>
      {canManage(gym) && <Link className="primary action-link" to="contratar">Contratar suscripción</Link>}
    </header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <p className="client-help">Los importes corresponden a contratos. No representan pagos recibidos.</p>
    <form className="billing-filters" onSubmit={apply}>
      {canManage(gym) && <details className="billing-picker"><summary>Filtrar por socio o plan</summary>
        <ProfilePicker gym={gym} kind="client" selected={client} onChange={setClient} legend="Socio" includeInactive />
        <PlanPicker gym={gym} active={false} selected={plan} choose={setPlan} />
      </details>}
      <div className="client-filters billing-filter-row">
        <div><label htmlFor="sub-status">Estado</label><select id="sub-status" name="estado">
          <option value="">Todos</option>{filterStates.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
        </select></div>
        <div><label htmlFor="sub-from">Vence desde</label><input id="sub-from" name="desde" type="date" min="1000-01-01" max="9999-12-31" /></div>
        <div><label htmlFor="sub-to">Vence hasta</label><input id="sub-to" name="hasta" type="date" min="1000-01-01" max="9999-12-31" /></div>
        <button className="secondary">Aplicar filtros</button>
      </div>
    </form>
    {invalid && <p role="alert" className="notice">La fecha final debe ser igual o posterior a la inicial.</p>}
    <SubscriptionResults key={JSON.stringify(filter)} gym={gym} filter={filter} />
  </section>
}

function ContractForm({ gym }: { gym: Gym }) {
  const [client, setClient] = useState<Choice | null>(null)
  const [plan, setPlan] = useState<Choice | null>(null)
  const navigate = useNavigate()
  const changed = useSubscriptionChanges(gym.slug)
  const save = useMutation({
    mutationFn: ({ clientId, planId }: { clientId: number; planId: number }) => contract(gym.slug, clientId, planId),
    onSuccess: async row => {
      await changed()
      navigate(`${root(gym)}/suscripciones/${row.id}`, { replace: true, state: { success: 'Suscripción contratada.' } })
    },
  })
  return <section className="billing-contract">
    <header className="client-heading"><Link to={`${root(gym)}/suscripciones`}>Suscripciones</Link><h1>Contratar suscripción</h1></header>
    <p>La fecha de inicio corresponde al día local del gimnasio. Esta operación registra un importe contratado.</p>
    <fieldset disabled={save.isPending}>
      <ProfilePicker gym={gym} kind="client" selected={client} onChange={setClient} legend="Socio con membresía activa" />
      <PlanPicker gym={gym} active selected={plan} choose={setPlan} />
      <button className="primary" disabled={!client || !plan || save.isPending}
        onClick={() => { if (client && plan) save.mutate({ clientId: client.id, planId: plan.id }) }}>
        {save.isPending ? 'Contratando…' : 'Confirmar contratación'}
      </button>
    </fieldset>
    {save.isError && <BillingProblem gym={gym} error={save.error} fallback="No pudimos contratar la suscripción." />}
  </section>
}

type Action = 'renew' | 'cancel' | 'change'
const labels: Record<Action, { title: string; description: string }> = {
  renew: { title: '¿Renovar suscripción?', description: 'La renovación usa el precio y la duración actuales. Una extensión conserva los beneficios contratados y una renovación tras el vencimiento abre un periodo con las condiciones actuales.' },
  cancel: { title: '¿Cancelar suscripción?', description: 'El socio perderá los beneficios para nuevas inscripciones en clases. Las inscripciones ya confirmadas se conservan.' },
  change: { title: '¿Cambiar de plan?', description: 'La suscripción actual se cerrará y se abrirá otro periodo con las condiciones del plan seleccionado. Las inscripciones ya confirmadas se conservan.' },
}

function SubscriptionDetail({ gym, row }: { gym: Gym; row: Subscription }) {
  const [action, setAction] = useState<Action>()
  const [plan, setPlan] = useState<Choice | null>(null)
  const navigate = useNavigate()
  const location = useLocation()
  const changed = useSubscriptionChanges(gym.slug)
  const save = useMutation({
    mutationFn: async (input: { action: Action; planId?: number }) => {
      if (input.action === 'renew') return renew(gym.slug, row)
      if (input.action === 'change' && input.planId) return switchPlan(gym.slug, row, input.planId)
      if (input.action === 'cancel') return cancel(gym.slug, row.id)
      throw new Error('Falta seleccionar un plan')
    },
    onSuccess: async (result, input) => {
      setAction(undefined)
      setPlan(null)
      await changed()
      navigate(`${root(gym)}/suscripciones/${result?.id ?? row.id}`, { replace: true,
        state: { success: input.action === 'renew' ? 'Suscripción renovada.'
          : input.action === 'cancel' ? 'Suscripción cancelada.' : 'Plan cambiado.' } })
    },
    onError: error => { if (error instanceof ApiError && error.status === 409) void changed() },
  })
  const chooseAction = (next: Action) => { save.reset(); setAction(next); setPlan(null) }
  return <section>
    <header className="client-heading"><Link to={`${root(gym)}/suscripciones`}>Suscripciones</Link><h1>{row.plan}</h1></header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <dl className="client-facts">
      {canManage(gym) && <div><dt>Socio</dt><dd><Link to={`${root(gym)}/clientes/${row.clienteId}`}>{row.socio}</Link></dd></div>}
      <div><dt>Estado</dt><dd>{stateLabel(row)}</dd></div>
      <div><dt>Inicio</dt><dd>{row.fechaInicio}</dd></div>
      <div><dt>Vencimiento</dt><dd>{row.fechaFin}</dd></div>
      <div><dt>Importe contratado</dt><dd>{cop(row.importeContratado)}</dd></div>
      <div><dt>Acceso a clases contratado</dt><dd>{row.incluyeClases ? 'Incluido' : 'Sin acceso'}</dd></div>
      <div><dt>Beneficios contratados</dt><dd className="plan-benefits">{row.beneficiosRegistrados
        ? row.beneficiosContratados || 'Sin beneficios adicionales' : 'Sin registro histórico'}</dd></div>
    </dl>
    <p className="client-help">El importe contratado no indica que se haya recibido un pago.</p>
    {canManage(gym) && <div className="client-actions">
      {row.estado !== 'CANCELADA' && <button className="secondary" disabled={save.isPending} onClick={() => chooseAction('renew')}>Renovar suscripción</button>}
      {row.vigente && <button className="secondary" disabled={save.isPending} onClick={() => chooseAction('change')}>Cambiar plan</button>}
      {row.estado === 'ACTIVA' && <button className="secondary danger-action" disabled={save.isPending} onClick={() => chooseAction('cancel')}>Cancelar suscripción</button>}
    </div>}
    {action === 'change' && <PlanPicker gym={gym} active selected={plan} choose={setPlan} exclude={row.planId} />}
    {action && (action !== 'change' || plan) && <ActionConfirm {...labels[action]} pending={save.isPending}
      cancel={() => setAction(undefined)} confirm={() => save.mutate({ action, planId: plan?.id })} />}
    {save.isError && <BillingProblem gym={gym} error={save.error} fallback="No pudimos actualizar la suscripción." />}
  </section>
}

function SubscriptionRecord({ gym }: { gym: Gym }) {
  const param = useParams().id ?? ''
  const id = /^[1-9]\d*$/.test(param) && Number(param) <= 2147483647 ? Number(param) : 0
  const row = useQuery({ queryKey: [...subscriptionKeys.all(gym.slug), 'detail', id],
    queryFn: ({ signal }) => getSubscription(gym.slug, id, signal), enabled: !!id })
  if (!id) return <p className="notice" role="alert">Suscripción no disponible.</p>
  if (row.isPending) return <p role="status">Cargando suscripción…</p>
  if (row.isError) return <BillingProblem gym={gym} error={row.error} fallback="Suscripción no disponible en este gimnasio." />
  return <SubscriptionDetail key={id} gym={gym} row={row.data} />
}

function Denied() { return <p className="notice" role="alert">Tu rol no permite gestionar suscripciones.</p> }

export function Subscriptions({ gym }: { gym: Gym }) {
  if (!canManage(gym) && gym.role !== 'MEMBER') return <Denied />
  return <Routes>
    <Route index element={<SubscriptionList gym={gym} />} />
    <Route path="contratar" element={canManage(gym) ? <ContractForm gym={gym} /> : <Denied />} />
    <Route path=":id" element={<SubscriptionRecord gym={gym} />} />
    <Route path="*" element={<p className="notice" role="alert">Suscripción no disponible.</p>} />
  </Routes>
}
