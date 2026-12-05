import { ApiError, globalRequest, resetCsrf } from './http'

export type GymRole = 'GYM_OWNER' | 'GYM_ADMIN' | 'TRAINER' | 'MEMBER'
export interface Gym {
  id: number
  slug: string
  timeZone: string
  role: GymRole
}

export const roles: Record<GymRole, string> = {
  GYM_OWNER: 'Propietario',
  GYM_ADMIN: 'Administrador',
  TRAINER: 'Entrenador',
  MEMBER: 'Socio',
}

export const authKeys = {
  gyms: ['session', 'gyms'] as const,
  active: ['session', 'active-gym'] as const,
}

export const gymKeys = {
  dashboard: (slug: string) => ['gym', slug, 'dashboard'] as const,
}

export function gyms(signal?: AbortSignal) {
  return globalRequest<Gym[]>('/auth/gyms', { signal })
}

export async function activeGym(signal?: AbortSignal): Promise<Gym | null> {
  try {
    return await globalRequest<Gym>('/auth/gym', { signal })
  } catch (error) {
    if (error instanceof ApiError && [403, 409].includes(error.status)) return null
    throw error
  }
}

export async function login(email: string, password: string) {
  await globalRequest<void>('/auth/login', { method: 'POST', body: { email, password } })
  resetCsrf()
}

export async function logout() {
  await globalRequest<void>('/auth/logout', { method: 'POST' })
  resetCsrf()
}

export function selectGym(slug: string) {
  return globalRequest<Gym>('/auth/gym', { method: 'POST', body: { slug } })
}
