import { useEffect, useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, Route, Routes, useParams } from 'react-router'
import type { Gym } from '../../api/auth'
import { Pager, ProfileProblem } from '../../shared/profiles'
import { ActionConfirm } from '../subscriptions/shared'
import { positiveId } from '../workouts/shared'
import { grant, grants, key, measure, measurements, revoke, type Grant, type Measurement, type MeasurementFields, type Purpose } from './api'

const localRoot = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/progreso`
const number = new Intl.NumberFormat('es-CO', { maximumFractionDigits: 3 })
const localDate = (zone: string) => new Intl.DateTimeFormat('en-CA', {
  timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit',
}).format(new Date())

function MeasurementForm({ gym, row, saved }: { gym: Gym; row?: Measurement; saved: () => void }) {
  const [invalid, setInvalid] = useState(false)
  const query = useQueryClient()
  const today = localDate(gym.timeZone)
  const save = useMutation({
    gcTime: 0,
    mutationFn: ({ date, fields }: { date: string; fields: MeasurementFields }) => measure(gym.slug, date, fields),
    onSuccess: async () => { await query.invalidateQueries({ queryKey: [...key(gym.slug), 'measurements'] }); saved() },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const date = String(values.get('fecha'))
    const weight = String(values.get('peso'))
    const height = String(values.get('estatura'))
    const pesoKg = Number(weight)
    const estaturaMetros = Number(height)
    const valid = date >= '1000-01-01' && date <= today &&
      /^\d+(\.\d{1,2})?$/.test(weight) && pesoKg > 0 && pesoKg <= 700 &&
      /^\d+(\.\d{1,3})?$/.test(height) && estaturaMetros >= 0.4 && estaturaMetros <= 2.8
    setInvalid(!valid)
    if (valid) save.mutate({ date, fields: { pesoKg, estaturaMetros } })
  }
  return <form className="client-form class-form" onSubmit={submit}>
    <fieldset disabled={save.isPending}>
      <div><label htmlFor="measure-date">Fecha</label><input id="measure-date" name="fecha" type="date" min="1000-01-01"
        max={today} defaultValue={row?.fecha ?? today} readOnly={!!row} required /></div>
      <div className="billing-pair">
        <div><label htmlFor="measure-weight">Peso (kg)</label><input id="measure-weight" name="peso" type="number" min={0.01}
          max={700} step={0.01} defaultValue={row?.pesoKg} required /></div>
        <div><label htmlFor="measure-height">Estatura (m)</label><input id="measure-height" name="estatura" type="number" min={0.4}
          max={2.8} step={0.001} defaultValue={row?.estaturaMetros} required /></div>
      </div>
    </fieldset>
    {invalid && <p role="alert" className="notice">Revisa la fecha, el peso y la estatura.</p>}
    {save.isError && <ProfileProblem gym={gym} error={save.error} fallback="No pudimos guardar la medición." />}
    <button className="primary" disabled={save.isPending}>{save.isPending ? 'Guardando…' : 'Guardar medición'}</button>
  </form>
}

function Evolution({ rows }: { rows: Measurement[] }) {
  const [metric, setMetric] = useState<'pesoKg' | 'imc'>('pesoKg')
  const max = Math.max(1, ...rows.map(row => row[metric]))
  return <section className="class-panel">
    <h2>Evolución en esta página</h2>
    <div className="class-views" role="group" aria-label="Indicador de evolución">
      <button className="secondary" aria-pressed={metric === 'pesoKg'} onClick={() => setMetric('pesoKg')}>Peso</button>
      <button className="secondary" aria-pressed={metric === 'imc'} onClick={() => setMetric('imc')}>IMC</button>
    </div>
    <ul className="chart-bars" aria-label={metric === 'pesoKg' ? 'Evolución del peso' : 'Evolución del IMC'}>
      {[...rows].reverse().map(row => <li key={row.fecha}>
        <div className="bar-label"><time dateTime={row.fecha}>{row.fecha}</time>
          <strong>{number.format(row[metric])}{metric === 'pesoKg' ? ' kg' : ''}</strong></div>
        <div className="bar-track" aria-hidden="true"><div style={{ width: `${row[metric] / max * 100}%` }} /></div>
      </li>)}
    </ul>
  </section>
}

function broadcastRevocation(gym: string) {
  if (!('BroadcastChannel' in window)) return
  const channel = new BroadcastChannel('ritunex-progress-access')
  channel.postMessage(gym)
  channel.close()
}

function Measurements({ gym, client }: { gym: Gym; client?: number }) {
  const [page, setPage] = useState(0)
  const [editor, setEditor] = useState<Measurement | 'new'>()
  const [success, setSuccess] = useState(false)
  const query = useQueryClient()
  const shared = client !== undefined
  const prefix = [...key(gym.slug), 'measurements', client ?? 'own']
  const list = useQuery({
    queryKey: [...prefix, page], gcTime: 0,
    refetchInterval: shared ? 5000 : false,
    refetchOnWindowFocus: 'always',
    queryFn: async ({ signal }) => {
      try {
        return { data: await measurements(gym.slug, page, signal, client) }
      } catch (error) {
        if (signal.aborted) throw error
        return { error }
      }
    },
  })
  useEffect(() => {
    if (!shared || !('BroadcastChannel' in window)) return
    const channel = new BroadcastChannel('ritunex-progress-access')
    channel.onmessage = event => {
      if (event.data === gym.slug) {
        void query.resetQueries({ queryKey: [...key(gym.slug), 'measurements'] })
      }
    }
    return () => channel.close()
  }, [gym.slug, query, shared])
  const data = list.data?.data
  const error = list.data?.error ?? list.error
  return <section>
    {shared && gym.role === 'TRAINER' && <Link to={`/app/g/${encodeURIComponent(gym.slug)}/alumnos`}>Mis alumnos</Link>}
    <div className="client-title"><h1>{shared ? 'Progreso compartido' : 'Mi progreso'}</h1>
      {!shared && <div className="client-actions">
        <Link className="secondary action-link" to={`${localRoot(gym)}/consentimiento`}>Gestionar consentimiento</Link>
        <button className="primary" onClick={() => { setSuccess(false); setEditor('new') }}>Registrar medición</button>
      </div>}
    </div>
    {success && <p role="status" className="success-state">Medición guardada.</p>}
    {editor && <section className="class-panel"><h2>{editor === 'new' ? 'Registrar peso y estatura' : 'Editar medición'}</h2>
      <p>Guardar en una fecha existente actualiza esa medición.</p>
      <MeasurementForm key={editor === 'new' ? 'new' : editor.fecha} gym={gym}
        row={editor === 'new' ? undefined : editor} saved={() => { setEditor(undefined); setPage(0); setSuccess(true) }} />
      <button className="secondary" onClick={() => setEditor(undefined)}>Cerrar formulario</button>
    </section>}
    {list.isPending && <p role="status">Comprobando acceso y cargando mediciones…</p>}
    {error != null && <><ProfileProblem error={error} gym={gym} fallback={shared
      ? 'El progreso compartido no está disponible. Comprueba que exista consentimiento vigente.'
      : 'No pudimos consultar las mediciones.'} />
      <button className="secondary" onClick={() => void list.refetch()}>Reintentar</button></>}
    {data && <>
      {data.items.length ? <>
        <Evolution rows={data.items} />
        <h2>Historial de mediciones</h2>
        <ul className="client-list">{data.items.map(row => <li key={row.fecha}><div>
          <strong><time dateTime={row.fecha}>{row.fecha}</time></strong>
          <span>{number.format(row.pesoKg)} kg · {number.format(row.estaturaMetros)} m · IMC {number.format(row.imc)}</span>
          <span>{row.cambioPesoKg != null && <small>Variación {number.format(row.cambioPesoKg)} kg </small>}
            {!shared && <button className="secondary" onClick={() => { setSuccess(false); setEditor(row) }}>Editar</button>}
          </span>
        </div></li>)}</ul>
      </> : <p className="empty-state">No hay mediciones en esta página.</p>}
      <Pager {...data} change={setPage} />
    </>}
  </section>
}

function Consent({ gym }: { gym: Gym }) {
  const [page, setPage] = useState(0)
  const [target, setTarget] = useState<Grant>()
  const [message, setMessage] = useState('')
  const [invalid, setInvalid] = useState(false)
  const query = useQueryClient()
  const prefix = [...key(gym.slug), 'consent']
  const list = useQuery({ queryKey: [...prefix, page], gcTime: 0, queryFn: ({ signal }) => grants(gym.slug, page, signal) })
  const create = useMutation({
    gcTime: 0,
    mutationFn: (data: { email: string; dias: number; proposito: Purpose }) => grant(gym.slug, data),
    onSuccess: async () => { setMessage('Consentimiento registrado.'); setPage(0); await query.invalidateQueries({ queryKey: prefix }) },
  })
  const removal = useMutation({
    mutationFn: (id: number) => revoke(gym.slug, id),
    onSuccess: async () => {
      broadcastRevocation(gym.slug)
      query.removeQueries({ queryKey: [...key(gym.slug), 'measurements'], type: 'inactive' })
      setTarget(undefined); setMessage('Consentimiento revocado.'); setPage(0)
      await query.invalidateQueries({ queryKey: prefix })
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const dias = Number(form.get('dias'))
    const valid = Number.isInteger(dias) && dias >= 1 && dias <= 30
    setInvalid(!valid)
    if (!valid) return
    setMessage('')
    create.mutate({ email: String(form.get('email')).trim(), proposito: String(form.get('proposito')) as Purpose, dias })
  }
  return <section>
    <header className="client-heading"><Link to={localRoot(gym)}>Mi progreso</Link><h1>Consentimiento de progreso</h1></header>
    <p>El acceso se concede a una persona, para un propósito y durante un plazo concreto.</p>
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={create.isPending}>
        <div><label htmlFor="consent-email">Correo de la persona autorizada</label><input name="email" id="consent-email" type="email" required maxLength={254} /></div>
        <div><label htmlFor="consent-purpose">Propósito</label><select name="proposito" id="consent-purpose">
          <option value="COACHING">Entrenamiento</option><option value="OPERATIONAL_SUPPORT">Soporte operativo</option>
        </select></div>
        <div><label htmlFor="consent-days">Vigencia (días)</label><input name="dias" id="consent-days" type="number"
          min={1} max={30} defaultValue={7} required /></div>
      </fieldset>
      <button className="primary" disabled={create.isPending}>Autorizar acceso</button>
    </form>
    {invalid && <p role="alert" className="notice">Elige una vigencia de 1 a 30 días.</p>}
    {create.isError && <ProfileProblem error={create.error} gym={gym} fallback="No pudimos conceder el acceso. Comprueba el correo y el propósito." />}
    {message && <p role="status" className="success-state">{message}</p>}
    <h2>Accesos concedidos</h2>
    {list.isPending && <p role="status">Cargando consentimientos…</p>}
    {list.isError && <ProfileProblem error={list.error} gym={gym} fallback="No pudimos consultar el consentimiento." />}
    {list.isSuccess && <>
      {list.data.items.length ? <ul className="class-participants">{list.data.items.map(row => <li key={row.id}>
        <div><strong>{row.email}</strong><br /><small>{row.proposito === 'COACHING' ? 'Entrenamiento' : 'Soporte operativo'} · Vence {row.venceUtc.replace('T', ' ')} UTC</small></div>
        <button className="secondary danger-action" onClick={() => { setMessage(''); removal.reset(); setTarget(row) }}>Revocar</button>
      </li>)}</ul> : <p className="empty-state">No hay accesos concedidos en esta página.</p>}
      <Pager {...list.data} change={setPage} />
    </>}
    {target && <ActionConfirm title="¿Revocar el acceso?" description="La persona dejará de poder consultar tu progreso."
      pending={removal.isPending} cancel={() => setTarget(undefined)} confirm={() => removal.mutate(target.id)} />}
    {removal.isError && <ProfileProblem error={removal.error} gym={gym} fallback="No pudimos revocar el acceso." />}
  </section>
}

function SharedProgress({ gym }: { gym: Gym }) {
  const client = positiveId(useParams().id)
  return client && gym.role !== 'MEMBER' ? <Measurements key={client} gym={gym} client={client} />
    : <p className="notice" role="alert">Progreso compartido no disponible.</p>
}
export function Progress({ gym }: { gym: Gym }) {
  return <Routes>
    <Route index element={gym.role === 'MEMBER' ? <Measurements gym={gym} /> : <p className="notice" role="alert">Abre una ficha autorizada para consultar progreso.</p>} />
    <Route path="consentimiento" element={gym.role === 'MEMBER' ? <Consent gym={gym} /> : <p className="notice" role="alert">Sólo el socio gestiona su consentimiento.</p>} />
    <Route path="compartido/:id" element={<SharedProgress gym={gym} />} />
  </Routes>
}
