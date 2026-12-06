
import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import type { Gym } from '../../api/auth'
import { ApiError, tenantRequest } from '../../api/http'
import { Pager, type Page } from '../../shared/profiles'
import { ProfilePicker, type Choice } from '../classes/shared'
import { ActionConfirm } from '../subscriptions/shared'
import { Problem, key, manager, useIdempotency, useOperation } from './shared'

interface Visit { id: number; member: string; day: string; entryUtc: string; exitUtc: string | null;
  status: 'OPEN' | 'CLOSED' | 'VOIDED'; voidReason: string | null }
interface Counts { daily: number; weekly: number; monthly: number }
interface Token { token: string; seconds: number }
const labels = { OPEN: 'Ingreso abierto', CLOSED: 'Salida registrada', VOIDED: 'Anulado' }

function ShowQr({ gym, token, close }: { gym: Gym; token: Token; close: () => void }) {
  const [image, setImage] = useState('')
  const [failed, setFailed] = useState(false)
  const link = new URL(`/app/g/${encodeURIComponent(gym.slug)}/asistencia#${token.token}`, window.location.origin).toString()
  useEffect(() => {
    let current = true
    void import('qrcode').then(({ default: qr }) => qr.toDataURL(link, { width: 232, margin: 3 }))
      .then(data => { if (current) setImage(data) },
      () => { if (current) setFailed(true) })
    return () => { current = false }
  }, [link])
  useEffect(() => { const timer = window.setTimeout(close, token.seconds * 1000); return () => window.clearTimeout(timer) },
    [token.seconds, close])
  return <section className="class-panel qr-code">
    <h2>QR temporal</h2>
    {image && <img src={image} width="232" height="232" alt="QR privado de ingreso del socio seleccionado" />}
    {failed && <p role="alert" className="notice">No pudimos dibujar el QR. Usa el código manual.</p>}
    <p>El socio debe abrirlo en un navegador con su sesión iniciada. Vence en dos minutos y solo admite un ingreso.</p>
    <label htmlFor="attendance-copy">Código para ingreso manual</label><input id="attendance-copy" readOnly value={token.token} />
    <button type="button" className="secondary" onClick={close}>Ocultar código</button>
  </section>
}

function Redeem({ gym, done }: { gym: Gym; done: () => void }) {
  const [token, setToken] = useState(() => /^#[A-Za-z0-9_-]{43}$/.test(window.location.hash) ? window.location.hash.slice(1) : '')
  useEffect(() => {
    if (/^#[A-Za-z0-9_-]{43}$/.test(window.location.hash)) window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  }, [])
  const save = useOperation(gym, 'attendance', async (value: string) => {
    const options = { method: 'POST' as const, body: { token: value } }
    try {
      return await tenantRequest<Visit>(gym.slug, '/attendance/redeem', options)
    } catch (error) {
      if (!(error instanceof TypeError) && !(error instanceof ApiError && error.status === 409)) throw error
      try {
        return await tenantRequest<Visit>(gym.slug, '/attendance/reconcile', options)
      } catch {
        throw error
      }
    }
  },
  () => { setToken(''); done() })
  return <form className="client-form" onSubmit={event => { event.preventDefault(); save.mutate(token.trim()) }}>
    <div><label htmlFor="attendance-token">Código de ingreso</label><input id="attendance-token" autoComplete="off" spellCheck={false}
      value={token} onChange={event => setToken(event.target.value)} required minLength={43} maxLength={43} /></div>
    <button className="primary" disabled={save.isPending}>Registrar mi ingreso</button>
    {save.isError && <Problem error={save.error} gym={gym} fallback="No pudimos registrar el ingreso." />}
  </form>
}

export function Attendance({ gym }: { gym: Gym }) {
  const management = manager(gym)
  const [client, choose] = useState<Choice | null>(null)
  const [page, setPage] = useState(0)
  const [range, setRange] = useState({ from: '', to: '' })
  const [token, setToken] = useState<Token>()
  const [notice, setNotice] = useState('')
  const [correction, setCorrection] = useState<Visit>()
  const [reason, setReason] = useState('')
  const request = useIdempotency()
  const params = new URLSearchParams({ page: String(page) })
  if (client) params.set('clientId', String(client.id))
  if (range.from) params.set('from', range.from)
  if (range.to) params.set('to', range.to)
  const visits = useQuery({ queryKey: [...key(gym, 'attendance'), 'history', params.toString()],
    enabled: management || gym.role === 'MEMBER',
    queryFn: ({ signal }) => tenantRequest<Page<Visit>>(gym.slug, `/attendance?${params}`, { signal }) })
  const counts = useQuery({ queryKey: [...key(gym, 'attendance'), 'summary'], enabled: management,
    queryFn: ({ signal }) => tenantRequest<Counts>(gym.slug, '/attendance/summary', { signal }) })
  const checkIn = useOperation(gym, 'attendance', (clientId: number) =>
    tenantRequest<Visit>(gym.slug, '/attendance/check-ins', { method: 'POST', body: {
      clientId, requestKey: request.key({ clientId }),
    } }), () => { request.clear(); setNotice('Ingreso registrado.') })
  const issue = useOperation(gym, 'attendance', async (clientId: number) => {
    const result = await tenantRequest<Token>(gym.slug, '/attendance/tokens', { method: 'POST', body: { clientId } })
    setToken(result)
    return result
  })
  const checkout = useOperation(gym, 'attendance', (id: number) =>
    tenantRequest<Visit>(gym.slug, `/attendance/${id}/checkout`, { method: 'POST' }), () => setNotice('Salida registrada.'))
  const voidVisit = useOperation(gym, 'attendance', (id: number) =>
    tenantRequest<Visit>(gym.slug, `/attendance/${id}/void`, { method: 'POST', body: { reason } }),
  () => { setCorrection(undefined); setNotice('Registro de asistencia anulado.') })
  const hideQr = useCallback(() => setToken(undefined), [])
  const time = new Intl.DateTimeFormat('es-CO', { dateStyle: 'short', timeStyle: 'short', timeZone: gym.timeZone })
  if (!management && gym.role !== 'MEMBER') return <p className="notice" role="alert">Tu rol no permite consultar asistencia.</p>
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    setRange({ from: String(values.get('from')), to: String(values.get('to')) }); setPage(0)
  }
  return <section>
    <header className="client-heading"><h1>{management ? 'Asistencia' : 'Mi asistencia'}</h1></header>
    {management ? <>
      {counts.isPending && <p role="status">Cargando indicadores…</p>}
      {counts.isError && <Problem gym={gym} error={counts.error} fallback="No pudimos consultar los indicadores." />}
      {counts.isSuccess && <dl className="gym-grid">
        <div className="metric"><dt>Ingresos de hoy</dt><dd>{counts.data.daily}</dd></div>
        <div className="metric"><dt>Esta semana</dt><dd>{counts.data.weekly}</dd></div>
        <div className="metric"><dt>Este mes</dt><dd>{counts.data.monthly}</dd></div>
      </dl>}
      <ProfilePicker gym={gym} kind="client" selected={client} includeInactive legend="Socio de la asistencia"
        onChange={choice => { choose(choice); setPage(0); setToken(undefined) }} />
      {client && <div className="client-actions">
        <button className="primary" disabled={checkIn.isPending} onClick={() => checkIn.mutate(client.id)}>Registrar ingreso</button>
        <button className="secondary" disabled={issue.isPending} onClick={() => issue.mutate(client.id)}>Generar QR temporal</button>
      </div>}
      {token && <ShowQr gym={gym} token={token} close={hideQr} />}
    </> : <Redeem gym={gym} done={() => setNotice('Ingreso registrado.')} />}
    {notice && <p role="status" className="success-state">{notice}</p>}
    {[checkIn, issue, checkout, voidVisit].map((mutation, index) => mutation.isError &&
      <Problem key={index} gym={gym} error={mutation.error} fallback="No pudimos completar la operación de asistencia." />)}
    <h2>Historial de asistencia</h2>
    <form className="client-filters" onSubmit={search}>
      <div><label htmlFor="attendance-from">Desde</label><input id="attendance-from" name="from" type="date" /></div>
      <div><label htmlFor="attendance-to">Hasta</label><input id="attendance-to" name="to" type="date" /></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    {visits.isPending && <p role="status">Cargando asistencia…</p>}
    {visits.isError && <Problem gym={gym} error={visits.error} fallback="No pudimos cargar el historial." />}
    {visits.isSuccess && <>
      {visits.data.items.length ? <ul className="client-list operations-list">{visits.data.items.map(row => <li key={row.id}>
        <div><strong>{row.member} · {labels[row.status]}</strong>
          <span>Ingreso {time.format(new Date(row.entryUtc + 'Z'))}</span>
          {row.exitUtc && <span>Salida {time.format(new Date(row.exitUtc + 'Z'))}</span>}
          {row.voidReason && <span>Motivo: {row.voidReason}</span>}</div>
        {management && row.status !== 'VOIDED' && <div className="client-actions">
          {row.status === 'OPEN' && <button className="secondary" disabled={checkout.isPending} onClick={() => checkout.mutate(row.id)}>Registrar salida</button>}
          <button className="secondary danger-action" onClick={() => { setCorrection(row); setReason(''); voidVisit.reset() }}>Corregir</button>
        </div>}
      </li>)}</ul> : <p className="empty-state">No hay registros de asistencia.</p>}
      <Pager {...visits.data} change={setPage} />
    </>}
    {correction && <section>
      <label htmlFor="attendance-reason">Motivo de la corrección</label>
      <input id="attendance-reason" maxLength={200} value={reason} onChange={event => setReason(event.target.value)} />
      <ActionConfirm title="Anular registro de asistencia" description="El registro se conservará como anulado. Puedes registrar un nuevo ingreso si corresponde."
        pending={voidVisit.isPending} cancel={() => setCorrection(undefined)}
        confirm={() => { if (reason.trim()) voidVisit.mutate(correction.id) }} />
    </section>}
  </section>
}
