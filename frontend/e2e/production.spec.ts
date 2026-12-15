import { test, expect, type BrowserContext, type Page } from '@playwright/test'
import { createHmac, randomUUID } from 'node:crypto'

const emails = {
  platform: 'platform.e2e@example.test', owner: 'owner.e2e@example.test',
  admin: 'admin.e2e@example.test', trainer: 'trainer.e2e@example.test', member: 'member.e2e@example.test',
}
const slug = 'demo-e2e-' + randomUUID().slice(0, 8)
const path = (module: string) => '/app/g/' + slug + '/' + module

async function request(context: BrowserContext, endpoint: string, body?: object, tenant?: string, expected = 200, method = 'POST') {
  const headers: Record<string, string> = {}
  if (tenant) headers['X-Fortiva-Tenant'] = tenant
  if (body !== undefined) {
    const csrf = await context.request.get('/api/v1/auth/csrf')
    const token = await csrf.json()
    headers[token.headerName] = token.token
  }
  const result = await context.request.fetch('/api/v1' + endpoint, {
    method: body !== undefined ? method : 'GET', data: body, headers,
  })
  expect(result.status(), endpoint).toBe(expected)
  if (expected !== 200 && expected !== 201) return undefined
  const response = await result.text()
  return response ? JSON.parse(response) : undefined
}

function totp(seed: string) {
  const counter = Buffer.alloc(8)
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000)))
  const hash = createHmac('sha1', Buffer.from(seed, 'base64')).update(counter).digest()
  return String((hash.readUInt32BE(hash[19]! & 15) & 0x7fffffff) % 1_000_000).padStart(6, '0')
}

async function logIn(page: Page, email: string, password: string) {
  await page.goto('/app/acceso')
  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Saltar al contenido' })).toBeFocused()
  await page.getByLabel('Correo electrónico').fill(email)
  await page.locator('#password').fill(password)
  await page.getByRole('button', { name: 'Entrar', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Selecciona un gimnasio' })).toBeVisible()
}

async function selectGym(page: Page) {
  await page.getByRole('button', { name: new RegExp(slug) }).click()
  await expect(page).toHaveURL(new RegExp('/app/g/' + slug + '$'))
}

async function noOverflow(page: Page) {
  for (const width of [320, 375, 768, 1440]) {
    await page.setViewportSize({ width, height: 900 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
  }
}

async function checkScreens(page: Page, modules: string[]) {
  await page.setViewportSize({ width: 320, height: 860 })
  for (const module of modules) {
    await page.goto(path(module))
    await expect(page.locator('main .gym-content h1').first()).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), module).toBe(true)
  }
}

async function checkTheme(page: Page) {
  const before = await page.locator('html').getAttribute('data-theme')
  await page.getByRole('button', { name: /Activar modo/ }).click()
  await expect(page.locator('html')).not.toHaveAttribute('data-theme', before ?? '')
}

test('operational lifecycle, five roles, MFA, failures and revocation on a real MySQL database', async ({ browser }) => {
  const password = process.env.RITUNEX_E2E_PASSWORD
  const seed = process.env.RITUNEX_E2E_TOTP
  if (!password || !seed) throw new Error('Proporciona las credenciales de prueba desechables del entorno E2E.')
  const contexts = await Promise.all(Object.keys(emails).map(() => browser.newContext()))
  const [global, owner, admin, trainer, member] = contexts as [BrowserContext, BrowserContext, BrowserContext, BrowserContext, BrowserContext]
  try {
    const platformPage = await global.newPage()
    await logIn(platformPage, emails.platform, password)
    await request(global, '/platform/dashboard', undefined, undefined, 403)
    await platformPage.getByRole('link', { name: 'Administrar plataforma' }).click()
    await expect(platformPage.getByRole('heading', { name: 'Verifica tu acceso a plataforma' })).toBeVisible()
    await platformPage.getByLabel('Código de tu autenticador').fill(totp(seed))
    await platformPage.getByRole('button', { name: 'Verificar acceso' }).click()
    await expect(platformPage.getByRole('heading', { name: 'Administración de plataforma' })).toBeVisible()
    await noOverflow(platformPage)
    await checkTheme(platformPage)
    const findIdentity = async (email: string) =>
      (await request(global, '/platform/identities?q=' + encodeURIComponent(email))).items[0].id as number
    const ownerId = await findIdentity(emails.owner)
    const gym = await request(global, '/platform/gyms', { slug, gym: { name: 'Gimnasio E2E', zone: 'UTC' }, ownerId })
    for (const [email, role] of [[emails.admin, 'GYM_ADMIN'], [emails.trainer, 'TRAINER'], [emails.member, 'MEMBER']] as const) {
      const id = await findIdentity(email)
      await request(global, '/platform/gyms/' + gym.id + '/memberships/' + id, { role, status: 'ACTIVE' }, undefined, 200, 'PUT')
    }
    await request(global, '/auth/gym', { slug }, undefined, 403)

    const ownerPage = await owner.newPage()
    await logIn(ownerPage, emails.owner, password)
    await selectGym(ownerPage)
    await expect(ownerPage.getByRole('heading', { name: 'Operación del gimnasio' })).toBeVisible()
    await noOverflow(ownerPage)
    await checkTheme(ownerPage)
    const profile = await request(owner, '/clients', { email: emails.member, profile: { nombre: 'Socia', apellido: 'E2E' } }, slug, 201)
    const trainerProfile = await request(owner, '/trainers', { email: emails.trainer, profile: { nombre: 'Entrenador E2E' } }, slug, 201)
    const plan = await request(owner, '/plans', { nombre: 'Plan E2E', precioContrato: 60000, duracionDias: 30, incluyeClases: true }, slug, 201)
    const subscription = await request(owner, '/subscriptions', { clienteId: profile.id, planId: plan.id }, slug, 201)
    const today = await request(owner, '/reports/dashboard', undefined, slug)
    const paymentFields = { requestKey: randomUUID(), subscriptionId: subscription.id, amount: '20000.25',
      method: 'CASH', receivedOn: today.fechaLocal }
    const payment = await request(owner, '/payments', paymentFields, slug)
    expect((await request(owner, '/payments', paymentFields, slug)).id).toBe(payment.id)
    const cls = await request(owner, '/classes', { nombre: 'Clase E2E', capacidad: 5, diaSemana: 'MONDAY',
      hora: '08:00', duracionMinutos: 40, entrenadorId: trainerProfile.id }, slug, 201)
    await request(owner, '/classes/' + cls.id + '/enrollments', { clienteId: profile.id }, slug, 201)
    await request(owner, '/nutrition', { clienteId: profile.id, recomendacion: { tipoComida: 'Almuerzo E2E',
      calorias: 540, proteinasGramos: 30, carbohidratosGramos: 70, grasasGramos: 15 } }, slug, 201)

    const adminPage = await admin.newPage()
    await logIn(adminPage, emails.admin, password)
    await selectGym(adminPage)
    await adminPage.goto(path('pagos'))
    await expect(adminPage.getByRole('button', { name: 'Comprobante' })).toBeVisible()
    await noOverflow(adminPage)
    await checkTheme(adminPage)
    const code = (await request(admin, '/attendance/tokens', { clientId: profile.id }, slug)).token

    const trainerPage = await trainer.newPage()
    await logIn(trainerPage, emails.trainer, password)
    await selectGym(trainerPage)
    await expect(trainerPage.getByRole('heading', { name: 'Panel del entrenador' })).toBeVisible()
    await noOverflow(trainerPage)
    await checkTheme(trainerPage)
    await request(trainer, '/payments', undefined, slug, 403)
    await request(trainer, '/progress/clients/' + profile.id, undefined, slug, 404)
    const routine = await request(trainer, '/workouts', { clienteId: profile.id, rutina: { nombre: 'Rutina E2E' } }, slug, 201)

    const memberPage = await member.newPage()
    await logIn(memberPage, emails.member, password)
    await selectGym(memberPage)
    await expect(memberPage.getByRole('heading', { name: 'Hola, Socia' })).toBeVisible()
    await expect(memberPage.getByText('Almuerzo E2E', { exact: false })).toBeVisible()
    await expect(memberPage.getByRole('link', { name: /Rutina E2E/ })).toHaveAttribute('href', path('rutinas/' + routine.id) + '#ejercicios')
    await noOverflow(memberPage)
    await checkTheme(memberPage)
    await request(member, '/reports/dashboard', undefined, slug, 403)

    await memberPage.goto(path('rutinas'))
    await expect(memberPage.getByRole('heading', { name: 'Rutinas asignadas por entrenadores' })).toBeVisible()
    await memberPage.getByRole('link', { name: 'Importar Torso-Pierna' }).click()
    await noOverflow(memberPage)
    await memberPage.getByLabel('Nombre de la rutina').fill('Plan privado E2E')
    await memberPage.getByRole('button', { name: 'Guardar rutina' }).click()
    await expect(memberPage).toHaveURL(/\/personales\/\d+$/)
    const privateId = Number(memberPage.url().split('/').pop())
    const saved = await request(member, '/personal-workouts/' + privateId, undefined, slug)
    expect(saved.days[0].exercises[0].sets[0].loadKg).toBeNull()
    expect(saved.days[6].type).toBe('REST')
    const plank = saved.days[1].exercises.find((exercise: { name: string }) => exercise.name === 'Plancha abdominal')
    expect(plank.id).toMatch(/^[0-9a-f-]{36}$/)
    expect(plank).toMatchObject({ measurement: 'DURATION', sets: [{ durationSeconds: 30, minReps: null, maxReps: null }] })
    await memberPage.reload()
    await expect(memberPage.getByLabel('Nombre de la rutina')).toHaveValue('Plan privado E2E')
    await memberPage.getByRole('button', { name: /Martes/ }).click()
    await expect(memberPage.getByLabel('Nombre del día')).toHaveValue('Pierna A')
    await request(member, '/personal-workouts/' + privateId, { ...saved, name: 'Plan editado E2E' }, slug, 200, 'PUT')
    await request(member, '/personal-workouts/' + privateId, { ...saved, name: 'Cambio obsoleto' }, slug, 409, 'PUT')
    for (const staff of [owner, admin, trainer]) {
      await request(staff, '/personal-workouts/' + privateId, undefined, slug, 403)
    }
    await request(global, '/personal-workouts/' + privateId, undefined, undefined, 409)
    const copied = await request(member, '/personal-workouts/' + privateId + '/duplicate', {}, slug, 201)
    expect(copied.name).toBe('Copia de Plan editado E2E')
    expect(copied.days).toEqual(saved.days)
    await request(member, '/personal-workouts/' + copied.id, {}, slug, 204, 'DELETE')
    await request(member, '/personal-workouts/' + copied.id, undefined, slug, 404)

    const secondSlug = slug + '-sur'
    const secondGym = await request(global, '/platform/gyms', {
      slug: secondSlug, gym: { name: 'Gimnasio Sur E2E', zone: 'UTC' }, ownerId,
    })
    const memberIdentity = await findIdentity(emails.member)
    await request(global, '/platform/gyms/' + secondGym.id + '/memberships/' + memberIdentity,
      { role: 'MEMBER', status: 'ACTIVE' }, undefined, 200, 'PUT')
    await request(member, '/auth/gym', { slug: secondSlug })
    await request(member, '/personal-workouts/' + privateId, undefined, secondSlug, 404)
    await request(member, '/personal-workouts/' + privateId, undefined, slug, 409)
    await request(member, '/auth/gym', { slug })
    await memberPage.goto(path('entrenar?source=PERSONAL&routine=' + privateId))
    await memberPage.getByLabel('Día de la rutina').selectOption('1')
    await memberPage.getByRole('button', { name: 'Iniciar entrenamiento' }).click()
    await expect(memberPage).toHaveURL(/\/entrenar\/\d+$/)
    const trainingSession = Number(memberPage.url().split('/').pop())
    const trainingPath = '/workout-sessions/' + trainingSession
    const workoutPagePath = 'entrenar/' + trainingSession
    const initialSession = await request(member, trainingPath, undefined, slug)
    expect(initialSession.planned.routineId).toBe(privateId)
    expect(initialSession.planned.day).toBe(1)
    await noOverflow(memberPage)
    const plankCard = memberPage.locator('section.active-card').filter({ has: memberPage.getByRole('heading', { name: /Plancha abdominal/ }) })
    await memberPage.route('**/workout-sessions/*/commands', route => route.abort())
    await plankCard.getByLabel('Duración real (s)').fill('31')
    await plankCard.getByRole('button', { name: 'Completar serie' }).click()
    await expect(memberPage.getByText('Error al sincronizar', { exact: true })).toBeVisible()
    await memberPage.unroute('**/workout-sessions/*/commands')
    await memberPage.getByRole('button', { name: 'Reintentar sincronización' }).click()
    await expect(memberPage.getByText('Guardado', { exact: true })).toBeVisible()
    await memberPage.reload()
    await expect(plankCard.getByRole('button', { name: 'Desmarcar serie' })).toBeVisible()
    await request(member, '/personal-workouts/' + privateId, {}, slug, 204, 'DELETE')
    const preserved = await request(member, trainingPath, undefined, slug)
    expect(preserved.planned).toEqual(initialSession.planned)
    for (const staff of [owner, admin, trainer]) await request(staff, trainingPath, undefined, slug, 403)
    await request(member, '/auth/gym', { slug: secondSlug })
    await request(member, trainingPath, undefined, secondSlug, 404)
    await request(member, '/auth/gym', { slug })
    await memberPage.goto(path(workoutPagePath))
    await memberPage.getByLabel('Molestias, dolor u otros síntomas').fill('Molestia ficticia')
    await expect(memberPage.getByText('Guardado', { exact: true })).toBeVisible()
    await memberPage.getByRole('button', { name: 'Finalizar antes de tiempo', exact: true }).click()
    await memberPage.getByRole('alertdialog', { name: 'Finalizar antes de tiempo' }).getByRole('button', { name: 'Confirmar' }).click()
    await expect(memberPage.getByRole('heading', { name: 'Resumen', exact: true })).toBeVisible()
    await expect(memberPage.getByText(/31 s/)).toBeVisible()
    const finished = await request(member, trainingPath, undefined, slug)
    expect(finished.summary).toMatchObject({ exercises: 1, workingSets: 1, warmups: 0, workingVolume: 0 })
    expect(finished.status).toBe('ENDED_EARLY')
    await request(member, '/attendance/redeem', { token: code }, slug)
    await request(member, '/attendance/redeem', { token: code }, slug, 409)
    const visit = await request(member, '/attendance/reconcile', { token: code }, slug)
    await request(admin, '/attendance/' + visit.id + '/checkout', {}, slug)
    await expect.poll(async () => (await request(member, '/attendance', undefined, slug)).items[0].status).toBe('CLOSED')

    await memberPage.route('**/api/v1/payments?*', route => route.abort())
    await memberPage.goto(path('pagos'))
    await expect(memberPage.getByText('No pudimos consultar el historial.')).toBeVisible({ timeout: 15_000 })
    await memberPage.unroute('**/api/v1/payments?*')
    await memberPage.reload()
    await expect(memberPage.getByRole('button', { name: 'Comprobante' })).toBeVisible()

    await checkScreens(ownerPage, ['clientes', 'clientes/nuevo', 'clientes/invitar', 'clientes/' + profile.id,
      'clientes/' + profile.id + '/editar', 'entrenadores', 'entrenadores/nuevo', 'entrenadores/invitar',
      'entrenadores/' + trainerProfile.id, 'clases', 'clases/nueva', 'clases/' + cls.id + '/editar',
      'planes', 'planes/nuevo', 'planes/' + plan.id, 'suscripciones', 'suscripciones/' + subscription.id,
      'rutinas', 'rutinas/catalogo', 'nutricion', 'reportes', 'pagos', 'asistencia'])
    await checkScreens(trainerPage, ['alumnos', 'clases', 'clases/' + cls.id, 'rutinas',
      'rutinas/' + routine.id + '/editar', 'entrenadores/mi-perfil'])
    await checkScreens(memberPage, ['clases', 'clases/' + cls.id, 'rutinas', 'rutinas/' + routine.id,
      'nutricion', 'progreso', 'mi-perfil', 'progreso/consentimiento', 'suscripciones', 'planes'])

    await request(global, '/platform/gyms/' + gym.id + '/status', { status: 'SUSPENDED' }, undefined, 200, 'PUT')
    await request(owner, '/reports/dashboard', undefined, slug, 403)
    await memberPage.goto(path('pagos'))
    await expect(memberPage.getByRole('heading', { name: 'Selecciona un gimnasio' })).toBeVisible()
    await expect(memberPage.getByRole('button', { name: 'Comprobante' })).toHaveCount(0)
  } finally {
    await Promise.all(contexts.map(context => context.close()))
  }
})
