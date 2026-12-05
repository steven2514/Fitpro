import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, Route, Routes, useLocation, useNavigate, useParams } from 'react-router'
import { activeGym, authKeys, gymKeys, type Gym } from '../../api/auth'
import { ApiError, resetCsrf } from '../../api/http'
import { clientKeys, createClient, deleteClient, editClient, getClient, getSubscriptions, inviteClient,
  listClients, membershipLabels, type Client, type ClientFields, type Membership } from './api'

const base = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/clientes`

function Problem({ error, gym, fallback }: { error: unknown; gym: Gym; fallback: string }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const status = error instanceof ApiError ? error.status : undefined
  useEffect(() => {
    if (status === 401) {
      resetCsrf()
      client.removeQueries({ queryKey: ['gym'] })
      navigate('/app/acceso', { replace: true })
    }
    if (status !== 409 && status !== 403) return
    const controller = new AbortController()
    void activeGym(controller.signal).then(current => {
      if (!controller.signal.aborted && (current?.slug !== gym.slug || current.role !== gym.role)) {
        client.removeQueries({ queryKey: ['gym'] })
        client.removeQueries({ queryKey: authKeys.active })
        void client.invalidateQueries({ queryKey: authKeys.gyms })
        navigate('/app/gimnasios', { replace: true, state: { gymChanged: true } })
      }
    }).catch(() => {})
    return () => controller.abort()
  }, [client, gym.role, gym.slug, navigate, status])
  return <p role="alert" className="notice">{status === 403 ? 'Tu rol no permite esta operación.'
    : status === 429 ? 'Demasiados intentos. Inténtalo más tarde.' : fallback}</p>
}

function Heading({ gym, title, children }: { gym: Gym; title: string; children?: ReactNode }) {
  return <header className="client-heading">
    <Link to={base(gym)}>Socios</Link><h1>{title}</h1>{children}
  </header>
}

function Pager({ page, size, total, change }: { page: number; size: number; total: number; change: (page: number) => void }) {
  return <nav className="report-pager" aria-label="Paginación">
    <button className="secondary" disabled={page === 0} onClick={() => change(page - 1)}>Anterior</button>
    <span>Página {page + 1} de {Math.max(1, Math.ceil(total / size))}</span>
    <button className="secondary" disabled={(page + 1) * size >= total} onClick={() => change(page + 1)}>Siguiente</button>
  </nav>
}

function ClientList({ gym }: { gym: Gym }) {
  const location = useLocation()
  const [filter, setFilter] = useState<{ q: string; status: Membership | ''; page: number }>({ q: '', status: '', page: 0 })
  const clients = useQuery({
    queryKey: [...clientKeys.all(gym.slug), 'list', filter],
    queryFn: ({ signal }) => listClients(gym.slug, filter.q, filter.status, filter.page, signal),
  })
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setFilter({ q: String(fields.get('q')).trim(), status: String(fields.get('status')) as Membership | '', page: 0 })
  }
  return <section>
    <div className="client-title"><h1>Socios</h1><div className="client-actions">
      <Link className="secondary action-link" to="invitar">Invitar socio</Link>
      <Link className="primary action-link" to="nuevo">Registrar perfil</Link>
    </div></div>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    <form className="client-filters" onSubmit={search}>
      <div><label htmlFor="client-search">Buscar socio</label>
        <input id="client-search" name="q" type="search" placeholder="Nombre, correo o documento" maxLength={100} /></div>
      <div><label htmlFor="membership-status">Membresía</label><select id="membership-status" name="status">
        <option value="">Todas</option>
        {Object.entries(membershipLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></div>
      <button className="secondary">Aplicar filtros</button>
    </form>
    {clients.isPending && <p role="status">Cargando socios…</p>}
    {clients.isError && <Problem error={clients.error} gym={gym} fallback="No pudimos cargar los socios." />}
    {clients.isError && <button className="secondary" onClick={() => void clients.refetch()}>Reintentar</button>}
    {clients.isSuccess && <>
      <p className="client-count">{clients.data.total} {clients.data.total === 1 ? 'socio' : 'socios'}</p>
      {clients.data.items.length === 0 ? <p className="empty-state">No hay socios en esta página.</p> :
        <ul className="client-list" aria-label="Listado de socios">
          {clients.data.items.map(row => <li key={row.id}>
            <Link to={String(row.id)}><strong>{row.nombre} {row.apellido}</strong><span>{row.email}</span>
              <span className="member-status">{membershipLabels[row.estadoMembresia]}</span></Link>
          </li>)}
        </ul>}
      <Pager {...clients.data} change={page => setFilter({ ...filter, page })} />
    </>}
  </section>
}

function useProfileChanges(gym: Gym) {
  const client = useQueryClient()
  return async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: clientKeys.all(gym.slug) }),
      client.invalidateQueries({ queryKey: gymKeys.dashboard(gym.slug) }),
      client.invalidateQueries({ queryKey: ['gym', gym.slug, 'charts'] }),
    ])
  }
}

function ClientDetail({ gym, profile }: { gym: Gym; profile: Client }) {
  const [page, setPage] = useState(0)
  const [confirm, setConfirm] = useState(false)
  const navigate = useNavigate()
  const location = useLocation()
  const changes = useProfileChanges(gym)
  const subscriptions = useQuery({
    queryKey: [...clientKeys.detail(gym.slug, profile.id), 'subscriptions', page],
    queryFn: ({ signal }) => getSubscriptions(gym.slug, profile.id, page, signal),
  })
  const removal = useMutation({
    mutationFn: () => deleteClient(gym.slug, profile.id),
    onSuccess: () => {
      navigate(base(gym), { replace: true, state: { success: 'Perfil eliminado.' } })
      void changes()
    },
  })
  return <section>
    <Heading gym={gym} title={`${profile.nombre} ${profile.apellido}`}>
      <div className="client-actions">
        <Link className="secondary action-link" to="editar">Editar perfil</Link>
        <button className="secondary danger-action" onClick={() => setConfirm(true)}>Eliminar perfil</button>
      </div>
    </Heading>
    {location.state?.success && <p className="success-state" role="status">{location.state.success}</p>}
    {confirm && <section className="client-confirm" role="alertdialog" aria-labelledby="delete-title" aria-describedby="delete-help">
      <h2 id="delete-title">¿Eliminar este perfil?</h2>
      <p id="delete-help">Se eliminará el perfil de este gimnasio. La identidad global y su membresía se conservan.</p>
      <div className="client-actions">
        <button className="secondary" disabled={removal.isPending} onClick={() => { removal.reset(); setConfirm(false) }}>Cancelar</button>
        <button className="secondary danger-action" disabled={removal.isPending} onClick={() => removal.mutate()}>
          {removal.isPending ? 'Eliminando…' : 'Confirmar eliminación'}
        </button>
      </div>
      {removal.isError && <Problem error={removal.error} gym={gym}
        fallback="No se pudo eliminar el perfil. Comprueba si tiene registros relacionados o si cambió el gimnasio activo." />}
    </section>}
    <dl className="client-facts">
      <div><dt>Membresía del gimnasio</dt><dd>{membershipLabels[profile.estadoMembresia]}</dd></div>
      <div><dt>Correo electrónico</dt><dd>{profile.email}</dd></div>
      <div><dt>Fecha de registro</dt><dd><time dateTime={profile.fechaRegistro}>{profile.fechaRegistro}</time></dd></div>
      <div><dt>Documento</dt><dd>{profile.documento || 'Sin registrar'}</dd></div>
      <div><dt>Teléfono</dt><dd>{profile.telefono || 'Sin registrar'}</dd></div>
      <div><dt>Dirección</dt><dd>{profile.direccion || 'Sin registrar'}</dd></div>
    </dl>
    <h2>Suscripciones vigentes</h2>
    {subscriptions.isPending && <p role="status">Cargando suscripciones…</p>}
    {subscriptions.isError && <Problem error={subscriptions.error} gym={gym} fallback="No pudimos cargar las suscripciones." />}
    {subscriptions.isSuccess && (subscriptions.data.items.length ? <>
      <ul className="client-list">{subscriptions.data.items.map(plan => <li key={plan.id}>
        <div><strong>{plan.plan}</strong><span>Desde {plan.fechaInicio} · vence el {plan.fechaFin}</span></div>
      </li>)}</ul>
      <Pager {...subscriptions.data} change={setPage} />
    </> : <p className="empty-state">No hay suscripciones vigentes.</p>)}
  </section>
}

const profileFields = [
  ['nombre', 'Nombre', 50], ['apellido', 'Apellido', 50], ['documento', 'Documento', 30],
  ['telefono', 'Teléfono', 20], ['direccion', 'Dirección', 100],
] as const

function ClientForm({ gym, profile, invitation = false }: { gym: Gym; profile?: Client; invitation?: boolean }) {
  const changed = useProfileChanges(gym)
  const navigate = useNavigate()
  const [validation, setValidation] = useState('')
  const mutation = useMutation({
    gcTime: 0,
    mutationFn: async ({ email, fields }: { email: string; fields: ClientFields }) => {
      if (invitation) return inviteClient(gym.slug, email)
      return profile ? editClient(gym.slug, profile.id, fields) : createClient(gym.slug, email, fields)
    },
    onSuccess: result => {
      if (invitation) {
        navigate(base(gym), { replace: true, state: { success: 'Solicitud de invitación aceptada. El socio debe aceptar el correo antes de que puedas crear el perfil.' } })
        return
      }
      if (result) navigate(`${base(gym)}/${result.id}`, {
        replace: true, state: { success: profile ? 'Perfil actualizado.' : 'Perfil registrado.' },
      })
      void changed()
    },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const read = (key: string) => String(data.get(key) ?? '').trim()
    const fields: ClientFields = {
      nombre: read('nombre'), apellido: read('apellido'), documento: read('documento') || null,
      telefono: read('telefono') || null, direccion: read('direccion') || null,
    }
    if (!invitation && (!fields.nombre || !fields.apellido)) { setValidation('Escribe el nombre y el apellido.'); return }
    setValidation('')
    mutation.mutate({ email: read('email'), fields })
  }
  const status = mutation.error instanceof ApiError ? mutation.error.status : undefined
  return <section>
    <Heading gym={gym} title={invitation ? 'Invitar socio' : profile ? 'Editar perfil' : 'Registrar perfil'} />
    {!profile && <p className="client-help">{invitation
      ? 'La invitación concede el rol de socio cuando el destinatario la acepta.'
      : 'El correo debe tener una membresía activa como socio en este gimnasio.'}</p>}
    <form className="client-form" onSubmit={submit}>
      <fieldset disabled={mutation.isPending}>
      {profile ? <p>Correo de acceso · {profile.email}</p> :
        <div><label htmlFor="profile-email">Correo electrónico</label>
          <input id="profile-email" name="email" type="email" required maxLength={254} /></div>}
      {!invitation && profileFields.map(([key, label, length]) => <div key={key}>
        <label htmlFor={`profile-${key}`}>{label}</label>
        <input id={`profile-${key}`} name={key} maxLength={length} defaultValue={profile?.[key] ?? ''}
          required={key === 'nombre' || key === 'apellido'} />
      </div>)}
      </fieldset>
      {validation && <p className="notice" role="alert">{validation}</p>}
      {mutation.isError && <Problem gym={gym} error={mutation.error} fallback={status === 404
        ? profile ? 'El perfil ya no está disponible.' : 'No se encontró una membresía activa de socio para este correo.'
        : status === 409 ? 'El registro entra en conflicto con el estado actual. Comprueba la membresía y si el perfil ya existe.'
        : status === 400 ? 'Revisa los datos del formulario.' : 'No pudimos guardar los cambios.'} />}
      <div className="client-actions">
        <button className="primary" disabled={mutation.isPending}>
          {mutation.isPending ? 'Guardando…' : invitation ? 'Enviar invitación' : 'Guardar perfil'}
        </button>
        <Link className="secondary action-link" to={profile ? `${base(gym)}/${profile.id}` : base(gym)}>Cancelar</Link>
      </div>
    </form>
  </section>
}

function ClientRecord({ gym, editing = false }: { gym: Gym; editing?: boolean }) {
  const rawId = useParams().id ?? ''
  const id = Number(rawId)
  const valid = /^[1-9][0-9]*$/.test(rawId) && id <= 2147483647
  const profile = useQuery({
    queryKey: clientKeys.detail(gym.slug, valid ? id : 0),
    queryFn: ({ signal }) => getClient(gym.slug, id, signal),
    enabled: valid,
  })
  if (!valid) return <Heading gym={gym} title="Perfil no disponible" />
  if (profile.isPending) return <p role="status">Cargando ficha…</p>
  if (profile.isError) return <><Heading gym={gym} title="Perfil no disponible" />
    <Problem error={profile.error} gym={gym} fallback="No pudimos abrir el perfil en este gimnasio." /></>
  return editing ? <ClientForm key={id} gym={gym} profile={profile.data} />
    : <ClientDetail key={id} gym={gym} profile={profile.data} />
}

export function Clients({ gym }: { gym: Gym }) {
  if (gym.role !== 'GYM_OWNER' && gym.role !== 'GYM_ADMIN') return <p className="notice" role="alert">Tu rol no permite gestionar socios.</p>
  return <Routes>
    <Route index element={<ClientList gym={gym} />} />
    <Route path="nuevo" element={<ClientForm gym={gym} />} />
    <Route path="invitar" element={<ClientForm gym={gym} invitation />} />
    <Route path=":id" element={<ClientRecord gym={gym} />} />
    <Route path=":id/editar" element={<ClientRecord gym={gym} editing />} />
    <Route path="*" element={<Heading gym={gym} title="Perfil no disponible" />} />
  </Routes>
}
