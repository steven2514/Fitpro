import { useTenantAccess } from './api/tenant-access'
import { lazy, Suspense, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Building2, CalendarDays, ClipboardList, CreditCard, Dumbbell, LayoutDashboard, LogOut, Menu, Moon, Sun, Eye, EyeOff, Users } from 'lucide-react'
import { Link, NavLink, Navigate, Outlet, Route, Routes, useLocation, useNavigate, useParams } from 'react-router'
import { activeGym, authKeys, gymKeys, gyms, login, logout, roles, selectGym, type Gym } from './api/auth'
import { ApiError, resetCsrf, tenantRequest } from './api/http'
import { AcceptInvitation } from './features/clients/accept-invitation'
import { Plans } from './features/subscriptions/plans'
import { Subscriptions } from './features/subscriptions/subscriptions'
import { Nutrition } from './features/wellness/nutrition'
import { Reports } from './features/reports/reports'
import { TrainerHome, TrainerStudents } from './features/trainers/dashboard'
import { MemberHome, MemberProfile } from './features/members/dashboard'
import { Platform, PlatformLink } from './features/platform/platform'
import { LedgerSummary, Payments } from './features/operations/payments'
import { Attendance } from './features/operations/attendance'
import { Progress } from './features/wellness/progress'

import { Workouts } from './features/workouts/workouts'
import { Classes } from './features/classes/classes'
import { Trainers } from './features/trainers/trainers'
import { Clients } from './features/clients/clients'
import { Recovery } from './features/recovery/recovery'
import { DashboardCharts, reportCharts, useChartPages } from './features/dashboard/charts'
import { DashboardMetrics, DashboardPeriod, type DashboardData, type Period } from './features/dashboard/dashboard'

const ActiveWorkout = lazy(() => import('./features/workouts/active').then(module => ({ default: module.ActiveWorkout })))

function ThemeToggle() {
  const [theme, setTheme] = useState(() =>
    localStorage.getItem('ritunex-theme') === 'dark' ||
    (localStorage.getItem('ritunex-theme') !== 'light' && matchMedia('(prefers-color-scheme: dark)').matches)
      ? 'dark' : 'light',
  )

  useEffect(() => {
    document.documentElement.dataset.theme = theme
  }, [theme])

  function toggle() {
    const next = theme === 'light' ? 'dark' : 'light'
    localStorage.setItem('ritunex-theme', next)
    setTheme(next)
  }

  return <button type="button" className="icon-button" onClick={toggle}
    aria-label={theme === 'dark' ? 'Activar modo claro' : 'Activar modo oscuro'}>
    {theme === 'dark' ? <Sun size={20} /> : <Moon size={20} />}
  </button>
}

function PublicLayout() {
  return <div className="access-layout">
    <a className="skip-content" href="#workspace-content">Saltar al contenido</a>
    <aside className="brand-panel">
      <div className="brand-lockup">
        <img src="/brand/ritunex-logo-4-dark.svg" alt="RITUNEX" width="700" height="220" />
        <p>Your gym. Connected.</p>
      </div>
    </aside>
    <main className="access-main" id="workspace-content" tabIndex={-1}><div className="access-actions"><ThemeToggle /></div><Outlet /></main>
  </div>
}

function Notice({ children }: { children: string }) {
  return <p className="notice" role="alert">{children}</p>
}

function Access() {
  const [visible, setVisible] = useState(false)
  const client = useQueryClient()
  const navigate = useNavigate()
  const returnToInvitation = new URLSearchParams(useLocation().search).get('continuar') === 'invitacion'
  const signIn = useMutation({
    mutationFn: ({ email, password }: { email: string; password: string }) => login(email, password),
    onSuccess: async () => {
      await client.cancelQueries()
      client.clear()
      navigate(returnToInvitation ? '/app/invitacion?cuenta=existente' : '/app/gimnasios', { replace: true })
    },
    onError: error => {
      if (error instanceof ApiError && error.status === 403) resetCsrf()
    },
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    signIn.mutate({ email: String(form.get('email')).trim(), password: String(form.get('password')) })
  }

  const problem = signIn.error instanceof ApiError ? signIn.error.status : undefined
  return <section className="access-form">
    <h1>Inicia sesión</h1>
    <p className="access-intro">Accede a tu espacio de entrenamiento y gestión.</p>
    <form onSubmit={submit}>
      <label htmlFor="email">Correo electrónico</label>
      <input id="email" name="email" type="email" placeholder="nombre@ejemplo.com" autoComplete="username"
        required maxLength={254} />
      <label htmlFor="password">Contraseña</label>
      <div className="password-input">
        <input id="password" name="password" type={visible ? 'text' : 'password'}
          autoComplete="current-password" required maxLength={72} />
        <button type="button" className="icon-button" onClick={() => setVisible(!visible)}
          aria-label={visible ? 'Ocultar contraseña' : 'Mostrar contraseña'}>
          {visible ? <EyeOff size={20} /> : <Eye size={20} />}
        </button>
      </div>
      <Link className="access-link forgot-link" to="/app/recuperar">¿Olvidaste tu contraseña?</Link>
      <Link className="access-link" to="/app/invitacion">Tengo un código de invitación</Link>
      {signIn.isError && <Notice>{problem === 401 ? 'Revisa el correo y la contraseña.'
        : problem === 403 ? 'La sesión de acceso cambió. Vuelve a intentarlo.'
        : problem === 429 ? 'Demasiados intentos. Inténtalo más tarde.'
        : 'No pudimos iniciar sesión. Inténtalo de nuevo.'}</Notice>}
      <button className="primary" disabled={signIn.isPending}>
        {signIn.isPending ? 'Iniciando sesión…' : 'Entrar'}
      </button>
    </form>
  </section>
}

function SessionLayout() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const session = useQuery({ queryKey: authKeys.gyms, queryFn: ({ signal }) => gyms(signal) })
  const signOut = useMutation({
    mutationFn: logout,
    onSuccess: async () => {
      await client.cancelQueries()
      client.clear()
      navigate('/app/acceso', { replace: true })
    },
  })
  if (session.error instanceof ApiError && session.error.status === 401) {
    return <SessionEnded />
  }

  return <div className="session-layout">
    <a className="skip-content" href="#workspace-content">Saltar al contenido</a>
    <header className="app-header">
      <img src="/brand/ritunex-logo-4-dark.svg" alt="RITUNEX" width="700" height="220" />
      <div>
        <ThemeToggle />
        {session.isSuccess && <button className="icon-button" type="button" aria-label="Cerrar sesión"
          disabled={signOut.isPending} onClick={() => signOut.mutate()}><LogOut size={20} /></button>}
      </div>
    </header>
    <main className="workspace" id="workspace-content" tabIndex={-1}>
      {(signOut.isError && <Notice>No pudimos cerrar la sesión. Inténtalo de nuevo.</Notice>)}
      {session.isPending ? <p role="status">Comprobando sesión…</p>
        : session.isError ? <Notice>No pudimos comprobar la sesión.</Notice>
        : <Outlet />}
    </main>
  </div>
}

function SessionEnded() {
  const navigate = useNavigate()
  const client = useQueryClient()
  useEffect(() => {
    resetCsrf()
    client.removeQueries({ queryKey: ['gym'] })
  }, [client])
  return <main className="workspace">
    <h1>La sesión terminó</h1>
    <button className="primary" onClick={async () => {
      resetCsrf()
      await client.cancelQueries()
      client.clear()
      navigate('/app/acceso', { replace: true })
    }}>Volver al acceso</button>
  </main>
}

function GymPicker() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const memberships = useQuery({ queryKey: authKeys.gyms, queryFn: ({ signal }) => gyms(signal), enabled: false })
  const selection = useMutation({
    mutationFn: selectGym,
    onMutate: async () => {
      await client.cancelQueries({ queryKey: ['gym'] })
      await client.cancelQueries({ queryKey: authKeys.active })
      client.removeQueries({ queryKey: ['gym'] })
      client.removeQueries({ queryKey: authKeys.active })
    },
    onSuccess: gym => navigate(`/app/g/${encodeURIComponent(gym.slug)}`),
    onError: () => client.invalidateQueries({ queryKey: authKeys.gyms }),
  })
  return <section>
    <h1>Selecciona un gimnasio</h1>
    <PlatformLink />
    {location.state?.gymChanged === true && <Notice>El gimnasio activo cambió. Confirma con cuál quieres continuar.</Notice>}
    {selection.isError && <Notice>No pudimos activar ese gimnasio. Comprueba que aún tienes acceso.</Notice>}
    {memberships.data?.length === 0 && <p>No tienes membresías activas.</p>}
    <div className="gym-grid">
      {memberships.data?.map(gym => <button key={gym.id} className="gym-card" disabled={selection.isPending}
        onClick={() => selection.mutate(gym.slug)}>
        <Building2 size={22} />
        <span><strong>{gym.slug}</strong><small>{roles[gym.role]}</small></span>
      </button>)}
    </div>
  </section>
}

function GymWorkspace() {
  const { slug } = useParams()
  const confirmed = useQuery({ queryKey: [...authKeys.active, slug], queryFn: ({ signal }) => activeGym(signal) })
  const gymMismatch = confirmed.isSuccess && confirmed.data?.slug !== slug
  const client = useQueryClient()
  useEffect(() => {
    if (gymMismatch) client.removeQueries({ queryKey: ['gym'] })
  }, [client, gymMismatch])
  if (confirmed.isFetching && !confirmed.isFetchedAfterMount) return <p role="status">Confirmando gimnasio…</p>
  if (confirmed.error instanceof ApiError && confirmed.error.status === 401) return <SessionEnded />
  if (confirmed.isError) return <Notice>No pudimos confirmar el gimnasio.</Notice>
  if (!confirmed.data || confirmed.data.slug !== slug) {
    return <Navigate to="/app/gimnasios" replace state={{ gymChanged: true }} />
  }
  const gym = confirmed.data
  return <GymShell key={gym.slug} gym={gym}>
    <Routes>
      <Route index element={gym.role === 'TRAINER' ? <TrainerHome gym={gym} />
        : gym.role === 'MEMBER' ? <MemberHome gym={gym} /> : <GymHome gym={gym} />} />
      <Route path="mi-perfil" element={gym.role === 'MEMBER' ? <MemberProfile gym={gym} />
        : <p role="alert" className="notice">Esta sección está reservada al socio.</p>} />
      <Route path="alumnos" element={gym.role === 'TRAINER' ? <TrainerStudents gym={gym} />
        : <p className="notice" role="alert">Esta sección está reservada al entrenador.</p>} />
      <Route path="clientes/*" element={<Clients gym={gym} />} />
      <Route path="entrenadores/*" element={<Trainers gym={gym} />} />
      <Route path="clases/*" element={<Classes gym={gym} />} />
      {gym.role === 'MEMBER' && <><Route path="entrenar" element={<Suspense fallback={<p role="status">Cargando entrenamiento…</p>}><ActiveWorkout key={gym.slug} gym={gym} /></Suspense>} />
        <Route path="entrenar/:sessionId" element={<Suspense fallback={<p role="status">Cargando entrenamiento…</p>}><ActiveWorkout key={gym.slug} gym={gym} /></Suspense>} /></>}
      <Route path="rutinas/*" element={<Workouts gym={gym} />} />
      <Route path="nutricion" element={<Nutrition gym={gym} />} />
      <Route path="reportes" element={<Reports gym={gym} />} />
      <Route path="pagos" element={<Payments gym={gym} />} />
      <Route path="asistencia" element={<Attendance gym={gym} />} />
      <Route path="progreso/*" element={<Progress gym={gym} />} />
      <Route path="planes/*" element={<Plans gym={gym} />} />
      <Route path="suscripciones/*" element={<Subscriptions gym={gym} />} />
      <Route path="*" element={<Navigate to={`/app/g/${encodeURIComponent(gym.slug)}`} replace />} />
    </Routes>
  </GymShell>
}



function GymShell({ gym, children }: { gym: Gym; children: ReactNode }) {
  const management = gym.role === 'GYM_OWNER' || gym.role === 'GYM_ADMIN'
  const gymPath = `/app/g/${encodeURIComponent(gym.slug)}`
  const [sidebarOpen, setSidebarOpen] = useState(() => matchMedia('(min-width: 64rem)').matches)
  return <div className="gym-shell">
    <aside className="gym-sidebar">
      <button type="button" className="icon-button" aria-label="Menú del gimnasio" aria-controls="gym-navigation"
        aria-expanded={sidebarOpen} onClick={() => setSidebarOpen(!sidebarOpen)}><Menu size={21} /></button>
      <nav id="gym-navigation" aria-label="Navegación del gimnasio" hidden={!sidebarOpen}>
        <NavLink to={gymPath} end><LayoutDashboard size={18} />{management ? 'Dashboard' : gym.role === 'TRAINER' ? 'Mi panel' : 'Mi inicio'}</NavLink>
        {management && <NavLink to={`${gymPath}/clientes`}><Users size={18} />Socios</NavLink>}
        {management && <NavLink to={`${gymPath}/entrenadores`}><Users size={18} />Entrenadores</NavLink>}
        {management && <NavLink to={`${gymPath}/reportes`}><LayoutDashboard size={18} />Reportes</NavLink>}
        {(management || gym.role === 'MEMBER') && <>
          <NavLink to={`${gymPath}/pagos`}><CreditCard size={18} />{management ? 'Pagos' : 'Mis pagos'}</NavLink>
          <NavLink to={`${gymPath}/asistencia`}><CalendarDays size={18} />{management ? 'Asistencia' : 'Mi asistencia'}</NavLink>
        </>}
        {gym.role === 'TRAINER' && <>
          <NavLink to={`${gymPath}/alumnos`}><Users size={18} />Mis alumnos</NavLink>
          <NavLink to={`${gymPath}/entrenadores/mi-perfil`}><Users size={18} />Mi ficha de entrenador</NavLink>
        </>}
        <NavLink to={`${gymPath}/clases`}><CalendarDays size={18} />{gym.role === 'TRAINER' ? 'Mis clases' : 'Clases'}</NavLink>
        {gym.role !== 'TRAINER' && <NavLink to={`${gymPath}/planes`}><CreditCard size={18} />Planes</NavLink>}
        {gym.role !== 'TRAINER' && <NavLink to={`${gymPath}/suscripciones`}><ClipboardList size={18} />
          {management ? 'Suscripciones' : 'Mis suscripciones'}</NavLink>}
        {gym.role === 'MEMBER' && <NavLink to={`${gymPath}/entrenar`}><Dumbbell size={18} />Entrenar</NavLink>}
        <NavLink to={`${gymPath}/rutinas`}><Dumbbell size={18} />{gym.role === 'MEMBER' ? 'Mis rutinas' : 'Rutinas'}</NavLink>
        {gym.role !== 'TRAINER' && <NavLink to={`${gymPath}/nutricion`}>{management ? 'Nutrición' : 'Mi alimentación'}</NavLink>}
        {gym.role === 'MEMBER' && <>
          <NavLink to={`${gymPath}/progreso`}>Mi progreso</NavLink>
          <NavLink to={`${gymPath}/mi-perfil`}><Users size={18} />Mi perfil</NavLink>
        </>}
        <Link to="/app/gimnasios"><Building2 size={18} />Seleccionar gimnasio</Link>
      </nav>
    </aside>
    <div className="gym-content">{children}</div>
  </div>
}

function GymHome({ gym }: { gym: Gym }) {
  const navigate = useNavigate()
  const management = gym.role === 'GYM_OWNER' || gym.role === 'GYM_ADMIN'
  const [period, setPeriod] = useState<Period>()
  const dashboardKey = gymKeys.dashboard(gym.slug)
  const dashboard = useQuery({
    queryKey: period ? [...dashboardKey, period] : dashboardKey,
    queryFn: ({ signal }) => {
      const params = period ? new URLSearchParams({ desde: period.desde, hasta: period.hastaExclusivo }) : null
      const path = params ? `/reports/dashboard?${params}` as const : '/reports/dashboard'
      return tenantRequest<DashboardData>(gym.slug, path, { signal })
    },
    enabled: management,
  })

  const pages = useChartPages()
  const chartPeriod = dashboard.data?.periodo
  const charts = useQuery({
    queryKey: ['gym', gym.slug, 'charts', chartPeriod, pages.plansPage, pages.classesPage],
    queryFn: ({ signal }) => {
      if (!chartPeriod) throw new Error('No hay un periodo confirmado')
      return reportCharts(gym.slug, chartPeriod, pages.plansPage, pages.classesPage, signal)
    },
    enabled: management && dashboard.isSuccess && !!chartPeriod,
  })
  const error = dashboard.error ?? charts.error
  const status = useTenantAccess(error, gym)
  const scopeError = status === 403 || status === 409
  if (status === 401) return <p role="status">La sesión terminó.</p>
  return <section>
    <div className="workspace-heading">
      <div><p>{roles[gym.role]}</p><h1>{gym.slug}</h1></div>
      <button className="secondary" onClick={() => navigate('/app/gimnasios')}>Cambiar gimnasio</button>
    </div>
    {dashboard.isPending && management && <p role="status">Cargando indicadores…</p>}
    {(dashboard.isError || scopeError) && <Notice>{status === 409 ? 'El gimnasio activo cambió. Confirma la selección de nuevo.'
      : status === 403 ? 'El acceso cambió. Comprueba tus membresías.' : 'No pudimos cargar los indicadores.'}</Notice>}
    {dashboard.isError && !scopeError && status !== 400 &&
      <button className="secondary" onClick={() => void dashboard.refetch()}>Reintentar indicadores</button>}
    {management && dashboard.data && !dashboard.isError && !scopeError && <>
      <DashboardMetrics data={dashboard.data} />
      <LedgerSummary gym={gym} period={dashboard.data.periodo} />
      <DashboardPeriod key={dashboard.data.periodo.desde + '/' + dashboard.data.periodo.hastaExclusivo}
        data={dashboard.data} apply={setPeriod} reset={() => setPeriod(undefined)} />
      {charts.isPending && <p role="status">Cargando gráficos…</p>}
      {charts.isError && <div><Notice>No pudimos cargar los gráficos.</Notice>
        <button className="secondary" onClick={() => void charts.refetch()}>Reintentar gráficos</button></div>}
      {charts.isSuccess && <DashboardCharts charts={charts.data} pages={pages} />}
    </>}
    {dashboard.isError && dashboard.error instanceof ApiError && dashboard.error.status === 400 &&
      <button className="secondary" onClick={() => setPeriod(undefined)}>Restablecer periodo</button>}
  </section>
}

export function App() {
  return <Routes>
    <Route element={<PublicLayout />}>
      <Route path="/app/acceso" element={<Access />} />
      <Route path="/app/recuperar" element={<Recovery />} />
      <Route path="/app/invitacion" element={<AcceptInvitation />} />
    </Route>
    <Route element={<SessionLayout />}>
      <Route path="/app/gimnasios" element={<GymPicker />} />
      <Route path="/app/plataforma" element={<Platform />} />
      <Route path="/app/g/:slug/*" element={<GymWorkspace />} />
    </Route>
    <Route path="*" element={<Navigate to="/app/acceso" replace />} />
  </Routes>
}
