
import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { ApiError, globalRequest, platformRequest } from '../../api/http'
import { Pager, type Page } from '../../shared/profiles'
import { ActionConfirm } from '../subscriptions/shared'

type GymStatus = 'ACTIVE' | 'SUSPENDED' | 'ARCHIVED'
type Gym = { id: number; name: string; slug: string; zone: string; status: GymStatus }
type Identity = { id: number; email: string; status: 'ACTIVE' | 'DISABLED'; platformAdmin: boolean }
type Membership = { identityId: number; email: string; role: string; status: string }
type Audit = { id: number; actorId: number; gymId: number | null; identityId: number | null; action: string;
  before: string | null; after: string | null; createdUtc: string }
type Dashboard = { registered: number; active: number; suspended: number; linkedUsers: number }
type Mfa = { administrator: boolean; configured: boolean; verified: boolean }
type Change = { path: `/${string}`; body: unknown; method: 'PUT' | 'POST'; label: string; description: string }

const rootKey = ['platform'] as const
const labels: Record<string, string> = {
  ACTIVE: 'Activo', SUSPENDED: 'Suspendido', ARCHIVED: 'Archivado', DISABLED: 'Desactivada', INVITED: 'Invitada',
  REVOKED: 'Revocada', GYM_OWNER: 'Propietario', GYM_ADMIN: 'Administrador', TRAINER: 'Entrenador', MEMBER: 'Socio',
  GYM_CREATED: 'Gimnasio registrado', GYM_UPDATED: 'Datos del gimnasio actualizados', GYM_STATUS: 'Estado del gimnasio',
  MEMBERSHIP_CREATED: 'Vinculación registrada', MEMBERSHIP_STATUS: 'Estado de la vinculación', IDENTITY_STATUS: 'Estado de identidad',
}
const display = (value: string) => labels[value] ?? value
const count = new Intl.NumberFormat('es-CO')
const status = (error: unknown) => error instanceof ApiError ? error.status : undefined
const message = (error: unknown) => status(error) === 403 ? 'Tu cuenta no tiene acceso a la administración global.'
  : status(error) === 401 ? 'La sesión terminó.' : status(error) === 400 ? 'Revisa los datos del formulario.'
    : status(error) === 409 ? 'La operación entra en conflicto con el estado actual. Revisa la identidad, el rol o los propietarios activos.'
      : status(error) === 404 ? 'No se encontró el registro solicitado.' : 'No pudimos completar la solicitud.'

function usePage<T>(path: `/${string}`) {
  return useQuery({ queryKey: [...rootKey, path], gcTime: 0, retry: false,
    queryFn: ({ signal }) => platformRequest<Page<T>>(path, { signal }) })
}

function Results<T>({ query, change, children }: {
  query: ReturnType<typeof usePage<T>>; change: (page: number) => void; children: (items: T[]) => ReactNode
}) {
  if (query.isPending) return <p role="status">Cargando…</p>
  if (query.isError) return <ErrorState error={query.error} retry={() => void query.refetch()} />
  return <>
    {query.data.items.length ? children(query.data.items) : <p className="empty-state">No hay resultados.</p>}
    <Pager {...query.data} change={change} />
  </>
}

function ErrorState({ error, retry }: { error: unknown; retry?: () => void }) {
  const denied = [401, 403].includes(status(error) ?? 0)
  return <><p role="alert" className="notice">{message(error)}</p>
    {status(error) === 401 && <Link to="/app/acceso">Volver al acceso</Link>}
    {!denied && retry && <button type="button" className="secondary" onClick={retry}>Reintentar</button>}
  </>
}

function IdentityPicker({ value, change }: { value: string; change: (id: string) => void }) {
  const [query, setQuery] = useState('')
  const [term, find] = useState('')
  const data = usePage<Identity>(`/identities?q=${encodeURIComponent(term)}`)
  const options = data.isSuccess ? data.data.items.filter(row => row.status === 'ACTIVE' && !row.platformAdmin) : []
  return <fieldset className="platform-picker">
    <legend>Identidad existente</legend>
    <label htmlFor="platform-lookup">Buscar por correo</label>
    <div className="client-actions">
      <input id="platform-lookup" type="search" maxLength={254} value={query} onChange={event => setQuery(event.target.value)}
        onKeyDown={event => {
          if (event.key === 'Enter') { event.preventDefault(); find(query.trim()); change('') }
        }} />
      <button type="button" className="secondary" onClick={() => { find(query.trim()); change('') }}>Buscar identidad</button>
    </div>
    <label htmlFor="platform-person">Cuenta</label>
    <select id="platform-person" value={value} required onChange={event => change(event.target.value)}>
      <option value="">Selecciona una cuenta</option>
      {options.map(row => <option key={row.id} value={row.id}>{row.email}</option>)}
    </select>
    {data.isPending && <p role="status">Cargando identidades…</p>}
    {data.isSuccess && !options.length && <p>No se encontraron identidades elegibles. Busca por correo.</p>}
    {data.isError && <ErrorState error={data.error} retry={() => void data.refetch()} />}
  </fieldset>
}

function GymForm({ gym, submit }: { gym?: Gym; submit: (change: Change) => void }) {
  const [owner, setOwner] = useState('')
  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const info = { name: String(data.get('name')).trim(), zone: String(data.get('zone')).trim() }
    if (gym) submit({ path: `/gyms/${gym.id}`, method: 'PUT', body: info, label: 'Guardar gimnasio',
      description: 'La información operativa del gimnasio se actualizará.' })
    else if (owner) submit({ path: '/gyms', method: 'POST',
      body: { gym: info, slug: String(data.get('slug')).trim(), ownerId: Number(owner) },
      label: 'Registrar gimnasio', description: 'Se registrará el gimnasio y se asignará el propietario seleccionado.' })
  }
  return <form className="client-form" onSubmit={save}>
    <div><label htmlFor="platform-name">Nombre del gimnasio</label>
      <input name="name" id="platform-name" defaultValue={gym?.name} maxLength={120} required /></div>
    {!gym && <div><label htmlFor="platform-slug">Identificador URL</label>
      <input name="slug" id="platform-slug" pattern="[a-z0-9]+(?:-[a-z0-9]+)*" maxLength={63} required /></div>}
    <div><label htmlFor="platform-zone">Zona horaria (IANA)</label>
      <input name="zone" id="platform-zone" defaultValue={gym?.zone ?? 'America/Bogota'} maxLength={64} required /></div>
    {!gym && <IdentityPicker value={owner} change={setOwner} />}
    <button type="submit" className="primary">{gym ? 'Guardar datos' : 'Registrar gimnasio'}</button>
  </form>
}

function GymDirectory({ submit }: { submit: (change: Change) => void }) {
  const [filter, setFilter] = useState({ q: '', status: '', page: 0 })
  const [mode, setMode] = useState<'list' | 'create' | number>('list')
  const params = new URLSearchParams({ q: filter.q, page: String(filter.page) })
  if (filter.status) params.set('status', filter.status)
  const data = usePage<Gym>(`/gyms?${params}`)
  const details = useQuery({ queryKey: [...rootKey, 'gym', mode], enabled: typeof mode === 'number', gcTime: 0,
    queryFn: ({ signal }) => platformRequest<Gym>(`/gyms/${mode}`, { signal }), retry: false })
  const selected = details.isSuccess ? details.data : null
  if (mode === 'create') return <section><h2>Registrar gimnasio</h2>
    <GymForm submit={submit} /><button className="secondary" onClick={() => setMode('list')}>Volver al directorio</button>
  </section>
  if (typeof mode === 'number' && !selected) return <section>
    <button className="secondary" onClick={() => setMode('list')}>Volver al directorio</button>
    {details.isError ? <ErrorState error={details.error} retry={() => void details.refetch()} /> : <p role="status">Cargando gimnasio…</p>}
  </section>
  if (selected) return <section>
    <button className="secondary" onClick={() => setMode('list')}>Volver al directorio</button>
    <h2>{selected.name}</h2><p>{selected.slug} · {display(selected.status)}</p>
    {selected.status !== 'ARCHIVED' && <>
      <GymForm key={`${selected.id}/${selected.name}/${selected.zone}`} gym={selected} submit={submit} />
      <button className="secondary" onClick={() => submit({ path: `/gyms/${selected.id}/status`, method: 'PUT',
        body: { status: selected.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE' },
        label: selected.status === 'ACTIVE' ? 'Suspender gimnasio' : 'Activar gimnasio',
        description: selected.status === 'ACTIVE' ? 'Se bloqueará el acceso operativo, incluidas las sesiones activas.'
          : 'Las membresías autorizadas podrán acceder al gimnasio de nuevo.' })}>
        {selected.status === 'ACTIVE' ? 'Suspender gimnasio' : 'Activar gimnasio'}
      </button>
    </>}
    <Memberships key={selected.id} gym={selected} submit={submit} />
  </section>
  return <section>
    <div className="client-title"><h2>Directorio de gimnasios</h2>
      <button className="primary" onClick={() => setMode('create')}>Registrar gimnasio</button></div>
    <form className="client-filters" onSubmit={event => {
      event.preventDefault()
      const fields = new FormData(event.currentTarget)
      setFilter({ q: String(fields.get('q')).trim(), status: String(fields.get('status')), page: 0 })
    }}>
      <div><label htmlFor="platform-gym-search">Buscar gimnasio</label>
        <input id="platform-gym-search" type="search" name="q" maxLength={120} defaultValue={filter.q} /></div>
      <div><label htmlFor="platform-gym-status">Estado</label>
        <select id="platform-gym-status" name="status" defaultValue={filter.status}>
          <option value="">Todos</option>{['ACTIVE', 'SUSPENDED', 'ARCHIVED'].map(value =>
            <option key={value} value={value}>{display(value)}</option>)}
        </select></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    <Results query={data} change={page => setFilter({ ...filter, page })}>{items => <ul className="client-list">
      {items.map(row => <li key={row.id}><div><strong>{row.name}</strong><span>{row.slug} · {row.zone}</span>
        <span>{display(row.status)}</span></div><button className="secondary" onClick={() => setMode(row.id)}>Gestionar</button></li>)}
    </ul>}</Results>
  </section>
}

function Memberships({ gym, submit }: { gym: Gym; submit: (change: Change) => void }) {
  const [page, setPage] = useState(0)
  const [identity, setIdentity] = useState('')
  const [open, show] = useState(false)
  const query = usePage<Membership>(`/gyms/${gym.id}/memberships?page=${page}`)
  const archived = gym.status === 'ARCHIVED'
  return <section>
    <h2>Vinculaciones</h2>
    {!archived && <button className="secondary" aria-expanded={open} onClick={() => show(!open)}>
      {open ? 'Cerrar formulario' : 'Vincular identidad'}
    </button>}
    {!archived && open && <form className="client-form" onSubmit={event => {
      event.preventDefault()
      const role = new FormData(event.currentTarget).get('role')
      if (identity) submit({ path: `/gyms/${gym.id}/memberships/${identity}`, method: 'PUT', body: { role, status: 'ACTIVE' },
        label: 'Confirmar vinculación', description: 'La identidad recibirá el rol seleccionado en este gimnasio.' })
    }}>
      <IdentityPicker value={identity} change={setIdentity} />
      <div><label htmlFor="platform-gym-role">Rol del gimnasio</label><select id="platform-gym-role" name="role" required>
        <option value="">Selecciona un rol</option>
        {['GYM_OWNER', 'GYM_ADMIN', 'TRAINER', 'MEMBER'].map(role => <option key={role} value={role}>{display(role)}</option>)}
      </select></div>
      <button className="primary">Vincular</button>
    </form>}
    <Results query={query} change={setPage}>{items => <ul className="client-list">
      {items.map(row => <li key={row.identityId}><div><strong>{row.email}</strong>
        <span>{display(row.role)} · {display(row.status)}</span></div>
        {!archived && ['ACTIVE', 'SUSPENDED'].includes(row.status) && <button className="secondary" onClick={() => {
          const active = row.status === 'ACTIVE'
          submit({ path: `/gyms/${gym.id}/memberships/${row.identityId}`, method: 'PUT',
            body: { role: row.role, status: active ? 'SUSPENDED' : 'ACTIVE' }, label: active ? 'Suspender acceso' : 'Activar acceso',
            description: 'El cambio se aplica a la membresía en este gimnasio.' })
        }}>{row.status === 'ACTIVE' ? 'Suspender acceso' : 'Activar acceso'}</button>}
      </li>)}
    </ul>}</Results>
  </section>
}

function Identities({ submit }: { submit: (change: Change) => void }) {
  const [filter, setFilter] = useState({ q: '', page: 0 })
  const query = usePage<Identity>(`/identities?q=${encodeURIComponent(filter.q)}&page=${filter.page}`)
  return <section><h2>Identidades globales</h2>
    <form className="client-filters" onSubmit={event => {
      event.preventDefault(); setFilter({ q: String(new FormData(event.currentTarget).get('q')).trim(), page: 0 })
    }}><div><label htmlFor="platform-email">Correo electrónico</label><input id="platform-email" name="q" type="search" maxLength={254} /></div>
      <button className="secondary">Buscar</button></form>
    <Results query={query} change={page => setFilter({ ...filter, page })}>{items => <ul className="client-list">
      {items.map(row => <li key={row.id}><div><strong>{row.email}</strong><span>{display(row.status)}</span>
        {row.platformAdmin && <span>Administración de plataforma</span>}</div>
        {!row.platformAdmin && <button className="secondary" onClick={() => submit({
          path: `/identities/${row.id}/status`, method: 'PUT', body: { status: row.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE' },
          label: row.status === 'ACTIVE' ? 'Desactivar identidad' : 'Activar identidad',
          description: 'Este cambio afecta al acceso de la identidad en toda la plataforma.',
        })}>{row.status === 'ACTIVE' ? 'Desactivar identidad' : 'Activar identidad'}</button>}
      </li>)}
    </ul>}</Results>
  </section>
}

function AuditLog() {
  const [page, setPage] = useState(0)
  const query = usePage<Audit>(`/audit?page=${page}`)
  return <section><h2>Historial de auditoría</h2>
    <Results query={query} change={setPage}>{items => <ul className="client-list">
      {items.map(row => <li key={row.id}><div><strong>{display(row.action)}</strong>
        <span>{row.createdUtc.replace('T', ' ')} UTC · Operador #{row.actorId}</span>
        <span>{row.gymId != null && `Gimnasio #${row.gymId} `}{row.identityId != null && `Identidad #${row.identityId}`}</span>
        {(row.before || row.after) && <span>{row.before && display(row.before) + ' → '}{row.after && display(row.after)}</span>}
      </div></li>)}
    </ul>}</Results>
  </section>
}

export function PlatformLink() {
  const access = useMfaStatus()
  return access.data?.administrator ? <Link className="secondary action-link" to="/app/plataforma">Administrar plataforma</Link> : null
}

function useMfaStatus() {
  return useQuery({ queryKey: ['session', 'platform-mfa'], gcTime: 0, retry: false,
    refetchInterval: 30_000,
    queryFn: ({ signal }) => globalRequest<Mfa>('/auth/platform-mfa', { signal }) })
}

export function Platform() {
  const access = useMfaStatus()
  const client = useQueryClient()
  const verify = useMutation({ gcTime: 0,
    mutationFn: (code: string) => globalRequest<void>('/auth/platform-mfa', { method: 'POST', body: { code } }),
    onSuccess: () => client.invalidateQueries({ queryKey: ['session', 'platform-mfa'] }),
  })
  if (access.isPending) return <p role="status">Comprobando acceso…</p>
  if (access.isError) return <ErrorState error={access.error} retry={() => void access.refetch()} />
  if (!access.data.administrator) return <p role="alert" className="notice">Tu cuenta no tiene acceso a la administración global.</p>
  if (!access.data.configured) return <p role="alert" className="notice">Tu cuenta necesita aprovisionar MFA antes de acceder.</p>
  if (!access.data.verified) return <section className="class-panel">
    <h1>Verifica tu acceso a plataforma</h1>
    <form className="client-form" onSubmit={event => {
      event.preventDefault()
      verify.mutate(String(new FormData(event.currentTarget).get('code')).trim())
    }}>
      <div><label htmlFor="platform-otp">Código de tu autenticador</label>
        <input id="platform-otp" name="code" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} required /></div>
      <button className="primary" disabled={verify.isPending}>Verificar acceso</button>
    </form>
    {verify.isError && <p role="alert" className="notice">{status(verify.error) === 429
      ? 'Demasiados intentos. Espera un minuto.' : 'No pudimos verificar el código. Comprueba tu autenticador.'}</p>}
    <Link to="/app/gimnasios">Mis gimnasios</Link>
  </section>
  return <PlatformDashboard revalidate={() => void access.refetch()} />
}

function PlatformDashboard({ revalidate }: { revalidate: () => void }) {
  const [view, setView] = useState('Gimnasios')
  const [draft, setDraft] = useState<Change>()
  const [saved, setSaved] = useState(false)
  const query = useQueryClient()
  const dashboard = useQuery({ queryKey: [...rootKey, 'dashboard'], gcTime: 0, retry: false,
    queryFn: ({ signal }) => platformRequest<Dashboard>('/dashboard', { signal }) })
  const write = useMutation({
    gcTime: 0,
    mutationFn: (entry: Change) => platformRequest(entry.path, { method: entry.method, body: entry.body }),
    onSuccess: async () => {
      setDraft(undefined); setSaved(true)
      await Promise.all([query.invalidateQueries({ queryKey: rootKey }), query.invalidateQueries({ queryKey: ['session'] })])
    },
    onError: error => { if ([401, 403].includes(status(error) ?? 0)) revalidate() },
  })
  const authorization = status(dashboard.error)
  useEffect(() => {
    if (authorization === 401 || authorization === 403) revalidate()
  }, [authorization, revalidate])
  function confirm(entry: Change) { write.reset(); setSaved(false); setDraft(entry) }
  return <section className="platform">
    <header className="client-heading"><Link to="/app/gimnasios">Mis gimnasios</Link><h1>Administración de plataforma</h1></header>
    {dashboard.isPending && <p role="status">Comprobando acceso…</p>}
    {dashboard.isError && <ErrorState error={dashboard.error} retry={() => void dashboard.refetch()} />}
    {dashboard.isSuccess && <>
      <dl className="gym-grid" aria-label="Indicadores globales">
        {([['registered', 'Gimnasios registrados'], ['active', 'Activos'], ['suspended', 'Suspendidos'],
          ['linkedUsers', 'Usuarios vinculados']] as const).map(([key, label]) =>
          <div className="metric" key={key}><dt>{label}</dt><dd>{count.format(dashboard.data[key])}</dd></div>)}
      </dl>
      <nav className="class-views" aria-label="Secciones de plataforma">
        {['Gimnasios', 'Identidades', 'Auditoría'].map(tab => <button key={tab} type="button" className="secondary"
          aria-pressed={view === tab} onClick={() => { setSaved(false); setView(tab) }}>{tab}</button>)}
      </nav>
      {saved && <p role="status" className="success-state">Cambio guardado.</p>}
      {view === 'Gimnasios' ? <GymDirectory submit={confirm} /> : view === 'Identidades' ? <Identities submit={confirm} /> : <AuditLog />}
      {write.isError && <ErrorState error={write.error} />}
      {draft && <ActionConfirm title={draft.label} description={draft.description} pending={write.isPending}
        cancel={() => setDraft(undefined)} confirm={() => write.mutate(draft)} />}
    </>}
  </section>
}
