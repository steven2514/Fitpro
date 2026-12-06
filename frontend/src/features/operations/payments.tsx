
import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import type { Gym } from '../../api/auth'
import { tenantRequest } from '../../api/http'
import { Pager, type Page } from '../../shared/profiles'
import { ProfilePicker, type Choice } from '../classes/shared'
import type { Period } from '../dashboard/dashboard'
import { listSubscriptions } from '../subscriptions/api'
import { ActionConfirm } from '../subscriptions/shared'
import { Download, Problem, key, manager, methods, money, today, useIdempotency, useOperation } from './shared'

type Method = keyof typeof methods
interface Payment { id: number; member: string; subscriptionId: number; amount: number; method: Method;
  receivedOn: string; status: 'RECEIVED' | 'VOIDED'; voidReason: string | null }
interface Ledger { contracted: number; received: number; collectedOnContracts: number; outstanding: number }
type Filters = { from: string; to: string; method: string; status: string }
const empty: Filters = { from: '', to: '', method: '', status: '' }

export function LedgerSummary({ gym, period, csv = false }: { gym: Gym; period?: Period; csv?: boolean }) {
  const params = new URLSearchParams(period ? { from: period.desde, to: period.hastaExclusivo } : {})
  const query = useQuery({ queryKey: [...key(gym, 'payments'), 'summary', period],
    queryFn: ({ signal }) => tenantRequest<Ledger>(gym.slug, `/payments/summary?${params}`, { signal }) })
  return <section className="class-panel">
    <h2>Cobros y saldos</h2>
    {query.isPending && <p role="status">Cargando importes…</p>}
    {query.isError && <Problem error={query.error} gym={gym} fallback="No pudimos consultar los importes." />}
    {query.isSuccess && <>
      <dl className="gym-grid">
        <div className="metric"><dt>Contratado en el periodo</dt><dd>{money.format(query.data.contracted)}</dd></div>
        <div className="metric"><dt>Recibido en el periodo</dt><dd>{money.format(query.data.received)}</dd></div>
        <div className="metric"><dt>Abonos de contratos del periodo</dt><dd>{money.format(query.data.collectedOnContracts)}</dd></div>
        <div className="metric"><dt>Saldo de contratos del periodo</dt><dd>{money.format(query.data.outstanding)}</dd></div>
      </dl>
      <p>Los recibos se cuentan por fecha de recepción. El saldo resta todos los abonos vigentes de los contratos iniciados en el periodo.</p>
      {csv && <Download gym={gym} path={`/payments/export?${params}`} format="text/csv" name="ritunex-pagos.csv" label="Descargar resumen de pagos" />}
    </>}
  </section>
}

function PaymentForm({ gym, client, done }: { gym: Gym; client: Choice; done: () => void }) {
  const [page, setPage] = useState(0)
  const [invalid, setInvalid] = useState(false)
  const [contract, setContract] = useState('')
  const request = useIdempotency()
  const contracts = useQuery({ queryKey: ['gym', gym.slug, 'subscriptions', 'payment-picker', client.id, page],
    queryFn: ({ signal }) => listSubscriptions(gym.slug, { clienteId: client.id }, page, signal) })
  const balance = useQuery({ queryKey: [...key(gym, 'payments'), 'balance', contract], enabled: !!contract,
    queryFn: ({ signal }) => tenantRequest<{ outstanding: number }>(gym.slug, `/payments/subscriptions/${contract}/balance`, { signal }) })
  const save = useOperation(gym, 'payments', async (body: object) => {
    const send = () => tenantRequest<Payment>(gym.slug, '/payments', { method: 'POST', body })
    try {
      return await send()
    } catch (error) {
      if (!(error instanceof TypeError)) throw error
      return send()
    }
  },
    () => { request.clear(); done() })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = new FormData(event.currentTarget)
    const amount = String(value.get('amount'))
    if (!/^\d{1,13}(\.\d{1,2})?$/.test(amount) || Number(amount) <= 0) { setInvalid(true); return }
    setInvalid(false)
    const fields = { subscriptionId: Number(value.get('subscription')), amount, method: String(value.get('method')),
      receivedOn: String(value.get('receivedOn')) }
    save.mutate({ ...fields, requestKey: request.key(fields) })
  }
  return <form className="client-form" onSubmit={submit}>
    <fieldset disabled={save.isPending}>
      <div><label htmlFor="pay-subscription">Suscripción</label><select id="pay-subscription" name="subscription"
        value={contract} onChange={event => setContract(event.target.value)} required>
        <option value="">Selecciona la suscripción</option>
        {(contracts.data?.items ?? []).map(row => <option value={row.id} key={row.id}>
          {row.plan} · {row.fechaInicio} · {money.format(row.importeContratado)}
        </option>)}</select></div>
      {balance.isSuccess && <p>Saldo pendiente · <strong>{money.format(balance.data.outstanding)}</strong></p>}
      {contract && balance.isError && <Problem gym={gym} error={balance.error} fallback="No pudimos consultar el saldo." />}
      <div><label htmlFor="pay-amount">Importe recibido (COP)</label><input id="pay-amount" name="amount" type="number"
        min="0.01" max="9999999999999.99" step="0.01" required /></div>
      <div><label htmlFor="pay-method">Método</label><select id="pay-method" name="method" required>
        {Object.entries(methods).map(([id, value]) => <option key={id} value={id}>{value}</option>)}</select></div>
      <div><label htmlFor="pay-day">Fecha de recepción</label><input id="pay-day" name="receivedOn" type="date"
        min="1000-01-01" max={today(gym)} defaultValue={today(gym)} required /></div>
    </fieldset>
    {contracts.isPending && <p role="status">Cargando suscripciones…</p>}
    {contracts.isError && <Problem gym={gym} error={contracts.error} fallback="No pudimos consultar suscripciones." />}
    {contracts.isSuccess && <Pager {...contracts.data} change={value => { setPage(value); setContract('') }} />}
    {invalid && <p role="alert" className="notice">Escribe un importe positivo con hasta dos decimales.</p>}
    {save.isError && <Problem gym={gym} error={save.error} fallback="No pudimos registrar el pago." />}
    <button className="primary" disabled={save.isPending || !contracts.data?.items.length}>Confirmar pago recibido</button>
  </form>
}

export function Payments({ gym }: { gym: Gym }) {
  const management = manager(gym)
  const [client, choose] = useState<Choice | null>(null)
  const [filter, apply] = useState(empty)
  const [page, setPage] = useState(0)
  const [entry, setEntry] = useState(false)
  const [action, setAction] = useState<Payment>()
  const [reason, setReason] = useState('')
  const [notice, setNotice] = useState('')
  const params = new URLSearchParams({ page: String(page) })
  for (const [name, value] of Object.entries(filter)) if (value) params.set(name, value)
  if (client) params.set('clientId', String(client.id))
  const records = useQuery({ queryKey: [...key(gym, 'payments'), 'list', params.toString()],
    enabled: management || gym.role === 'MEMBER',
    queryFn: ({ signal }) => tenantRequest<Page<Payment>>(gym.slug, `/payments?${params}`, { signal }) })
  const undo = useOperation(gym, 'payments', (row: Payment) => tenantRequest<Payment>(gym.slug, `/payments/${row.id}/void`,
    { method: 'POST', body: { reason } }), () => { setAction(undefined); setNotice('Pago anulado.') })
  if (!management && gym.role !== 'MEMBER') return <p role="alert" className="notice">Tu rol no permite consultar pagos.</p>
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    apply({ from: String(data.get('from')), to: String(data.get('to')), method: String(data.get('method')), status: String(data.get('status')) })
    setPage(0)
  }
  return <section>
    <header className="client-title"><h1>{management ? 'Pagos' : 'Mis pagos'}</h1>
      {management && <button className="primary" onClick={() => setEntry(!entry)}>{entry ? 'Cerrar registro' : 'Registrar pago'}</button>}</header>
    {management && <ProfilePicker gym={gym} kind="client" selected={client} includeInactive
      onChange={choice => { choose(choice); setPage(0) }} legend="Filtrar o registrar por socio" />}
    {entry && management && (client ? <PaymentForm key={client.id} gym={gym} client={client}
      done={() => { setEntry(false); setNotice('Pago registrado.') }} /> : <p>Selecciona el socio del pago.</p>)}
    {notice && <p role="status" className="success-state">{notice}</p>}
    {management && <LedgerSummary gym={gym} csv />}
    <h2>Historial de pagos</h2>
    <form className="client-filters" onSubmit={submit}>
      <div><label htmlFor="pay-from">Desde</label><input name="from" id="pay-from" type="date" /></div>
      <div><label htmlFor="pay-to">Hasta</label><input name="to" id="pay-to" type="date" /></div>
      <div><label htmlFor="pay-filter-method">Método de pago</label><select id="pay-filter-method" name="method">
        <option value="">Todos</option>{Object.entries(methods).map(([id, value]) => <option key={id} value={id}>{value}</option>)}
      </select></div>
      <div><label htmlFor="pay-status">Estado</label><select id="pay-status" name="status">
        <option value="">Todos</option><option value="RECEIVED">Recibido</option><option value="VOIDED">Anulado</option>
      </select></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    {records.isPending && <p role="status">Cargando pagos…</p>}
    {records.isError && <Problem error={records.error} gym={gym} fallback="No pudimos consultar el historial." />}
    {records.isSuccess && <>
      {records.data.items.length ? <ul className="client-list operations-list">{records.data.items.map(row => <li key={row.id}>
        <div><strong>{money.format(row.amount)} · {row.status === 'VOIDED' ? 'Anulado' : 'Recibido'}</strong>
          <span>{row.receivedOn} · {methods[row.method]}</span><span>{row.member} · Suscripción #{row.subscriptionId}</span>
          {row.voidReason && <span>Motivo: {row.voidReason}</span>}</div>
        <div className="client-actions"><Download gym={gym} path={`/payments/${row.id}/receipt`} format="text/plain"
          name={`comprobante-${row.id}.txt`} label="Comprobante" />
          {management && row.status === 'RECEIVED' && <button className="secondary danger-action"
            onClick={() => { setAction(row); setReason(''); undo.reset() }}>Anular</button>}</div>
      </li>)}</ul> : <p className="empty-state">No hay pagos con estos filtros.</p>}
      <Pager {...records.data} change={setPage} />
    </>}
    {action && <section>
      <label htmlFor="pay-reason">Motivo de anulación</label>
      <input id="pay-reason" maxLength={200} value={reason} onChange={event => setReason(event.target.value)} />
      <ActionConfirm title="Anular pago" description="El comprobante y el registro seguirán disponibles como anulados."
        pending={undo.isPending} cancel={() => setAction(undefined)} confirm={() => { if (reason.trim()) undo.mutate(action) }} />
      {undo.isError && <Problem error={undo.error} gym={gym} fallback="No pudimos anular el pago." />}
    </section>}
  </section>
}
