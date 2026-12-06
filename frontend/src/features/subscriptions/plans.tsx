import { useState, type FormEvent } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, Route, Routes, useLocation, useNavigate, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { Pager } from '../../shared/profiles'
import { deactivatePlan, getPlan, listPlans, savePlan, subscriptionKeys, type Plan, type PlanFields } from './api'
import { ActionConfirm, BillingProblem, canManage, cop, root, useSubscriptionChanges } from './shared'

function PlanList({ gym }: { gym: Gym }) {
  const [active, setActive] = useState(gym.role === 'MEMBER')
  const [page, setPage] = useState(0)
  const plans = useQuery({
    queryKey: [...subscriptionKeys.plans(gym.slug), 'catalog', active, page],
    queryFn: ({ signal }) => listPlans(gym.slug, active, page, signal),
  })
  return <section>
    <header className="client-title"><h1>Planes</h1>
      {canManage(gym) && <Link className="primary action-link" to="nuevo">Crear plan</Link>}
    </header>
    {canManage(gym) && <label className="class-check billing-check"><input type="checkbox" checked={active}
      onChange={event => { setActive(event.target.checked); setPage(0) }} /> Sólo planes activos</label>}
    {plans.isPending && <p role="status">Cargando planes…</p>}
    {plans.isError && <><BillingProblem gym={gym} error={plans.error} fallback="No pudimos cargar el catálogo." />
      <button className="secondary" onClick={() => void plans.refetch()}>Reintentar</button></>}
    {plans.isSuccess && <>
      {plans.data.items.length ? <ul className="plan-grid" aria-label="Catálogo de planes">
        {plans.data.items.map(plan => <li key={plan.id}><Link className="class-card" to={String(plan.id)}>
          <strong>{plan.nombre}</strong>
          <span>{cop(plan.precioContrato)} · {plan.duracionDias} días</span>
          <small>{plan.activo ? 'Activo' : 'Inactivo'} · {plan.incluyeClases ? 'Incluye clases' : 'Sin acceso a clases'}</small>
        </Link></li>)}
      </ul> : <p className="empty-state">No hay planes en esta página.</p>}
      <Pager {...plans.data} change={setPage} />
    </>}
  </section>
}

function PlanForm({ gym, plan }: { gym: Gym; plan?: Plan }) {
  const [invalid, setInvalid] = useState(false)
  const navigate = useNavigate()
  const changed = useSubscriptionChanges(gym.slug)
  const save = useMutation({
    mutationFn: (fields: PlanFields) => savePlan(gym.slug, fields, plan?.id),
    onSuccess: async row => {
      await changed()
      navigate(`${root(gym)}/planes/${row.id}`, { replace: true, state: { success: plan ? 'Plan actualizado.' : 'Plan creado.' } })
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const read = (key: string) => String(form.get(key) ?? '').trim()
    const nombre = read('nombre')
    const price = read('precio')
    const precioContrato = Number(price)
    const duracionDias = Number(read('duracion'))
    const valid = !!nombre && !!price && Number.isInteger(precioContrato) && precioContrato >= 0 && precioContrato <= 2147483647
      && Number.isInteger(duracionDias) && duracionDias >= 1 && duracionDias <= 3650
    setInvalid(!valid)
    if (valid) save.mutate({
      nombre, descripcion: read('descripcion') || null, precioContrato, duracionDias, beneficios: read('beneficios') || null,
      incluyeClases: form.has('clases'), destacado: form.has('destacado'),
    })
  }
  return <section>
    <header className="client-heading"><Link to={`${root(gym)}/planes`}>Planes</Link><h1>{plan ? 'Editar plan' : 'Crear plan'}</h1></header>
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}>
        <div><label htmlFor="plan-name">Nombre</label><input id="plan-name" name="nombre" maxLength={50} required defaultValue={plan?.nombre} /></div>
        <div><label htmlFor="plan-description">Descripción</label><textarea id="plan-description" name="descripcion" maxLength={255}
          defaultValue={plan?.descripcion ?? ''} rows={2} /></div>
        <div className="billing-pair">
          <div><label htmlFor="plan-price">Precio por periodo (COP)</label><input id="plan-price" name="precio" type="number"
            min={0} max={2147483647} required defaultValue={plan?.precioContrato} /></div>
          <div><label htmlFor="plan-duration">Duración (días)</label><input id="plan-duration" name="duracion" type="number"
            min={1} max={3650} required defaultValue={plan?.duracionDias} /></div>
        </div>
        <div><label htmlFor="plan-benefits">Beneficios</label><textarea id="plan-benefits" name="beneficios" maxLength={4000}
          defaultValue={plan?.beneficios ?? ''} rows={4} /></div>
        <label className="class-check billing-check"><input name="clases" type="checkbox" defaultChecked={plan?.incluyeClases} /> Incluye acceso a clases</label>
        <label className="class-check billing-check"><input name="destacado" type="checkbox" defaultChecked={plan?.destacado} /> Plan destacado</label>
      </fieldset>
      {invalid && <p role="alert" className="notice">Revisa el nombre, el precio en pesos enteros y la duración.</p>}
      {save.isError && <BillingProblem gym={gym} error={save.error} fallback="No pudimos guardar el plan." />}
      <div className="client-actions"><button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar plan'}</button>
        <Link className="secondary action-link" to={plan ? `${root(gym)}/planes/${plan.id}` : `${root(gym)}/planes`}>Cancelar</Link>
      </div>
    </form>
  </section>
}

function PlanDetails({ gym, plan }: { gym: Gym; plan: Plan }) {
  const [confirm, setConfirm] = useState(false)
  const location = useLocation()
  const changed = useSubscriptionChanges(gym.slug)
  const action = useMutation({
    mutationFn: () => deactivatePlan(gym.slug, plan.id),
    onSuccess: async () => { setConfirm(false); await changed() },
  })
  return <section>
    <header className="client-heading"><Link to={`${root(gym)}/planes`}>Planes</Link><h1>{plan.nombre}</h1></header>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    {action.isSuccess && <p className="success-state" role="status">Plan desactivado.</p>}
    <dl className="client-facts">
      <div><dt>Precio por periodo</dt><dd>{cop(plan.precioContrato)}</dd></div>
      <div><dt>Duración</dt><dd>{plan.duracionDias} días</dd></div>
      <div><dt>Estado</dt><dd>{plan.activo ? 'Activo' : 'Inactivo'}</dd></div>
      <div><dt>Acceso a clases</dt><dd>{plan.incluyeClases ? 'Incluido' : 'Sin acceso'}</dd></div>
    </dl>
    {plan.descripcion && <p>{plan.descripcion}</p>}
    <h2>Beneficios</h2><p className="plan-benefits">{plan.beneficios || 'Sin beneficios adicionales registrados.'}</p>
    {canManage(gym) && <div className="client-actions">
      <Link className="secondary action-link" to="editar">Editar plan</Link>
      {plan.activo && <button className="secondary danger-action" disabled={action.isPending} onClick={() => setConfirm(true)}>Desactivar plan</button>}
    </div>}
    {confirm && <ActionConfirm title="¿Desactivar este plan?" description="El plan dejará de estar disponible para nuevas contrataciones y renovaciones. Los contratos existentes conservan sus condiciones."
      pending={action.isPending} cancel={() => setConfirm(false)} confirm={() => action.mutate()} />}
    {action.isError && <BillingProblem gym={gym} error={action.error} fallback="No pudimos desactivar el plan." />}
  </section>
}

function PlanRecord({ gym, edit }: { gym: Gym; edit?: boolean }) {
  const param = useParams().id ?? ''
  const id = /^[1-9]\d*$/.test(param) && Number(param) <= 2147483647 ? Number(param) : 0
  const plan = useQuery({ queryKey: [...subscriptionKeys.plans(gym.slug), 'detail', id],
    queryFn: ({ signal }) => getPlan(gym.slug, id, signal), enabled: !!id })
  if (!id) return <p role="alert" className="notice">Plan no disponible.</p>
  if (plan.isPending) return <p role="status">Cargando plan…</p>
  if (plan.isError) return <BillingProblem gym={gym} error={plan.error} fallback="Plan no disponible en este gimnasio." />
  return edit ? <PlanForm key={id} gym={gym} plan={plan.data} /> : <PlanDetails key={id} gym={gym} plan={plan.data} />
}

function Denied() { return <p className="notice" role="alert">Tu rol no permite gestionar planes.</p> }

export function Plans({ gym }: { gym: Gym }) {
  if (!canManage(gym) && gym.role !== 'MEMBER') return <Denied />
  return <Routes>
    <Route index element={<PlanList gym={gym} />} />
    <Route path="nuevo" element={canManage(gym) ? <PlanForm gym={gym} /> : <Denied />} />
    <Route path=":id" element={<PlanRecord gym={gym} />} />
    <Route path=":id/editar" element={canManage(gym) ? <PlanRecord gym={gym} edit /> : <Denied />} />
    <Route path="*" element={<p className="notice" role="alert">Plan no disponible.</p>} />
  </Routes>
}
