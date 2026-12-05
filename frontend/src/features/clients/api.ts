import { tenantRequest } from '../../api/http'

export type Membership = 'INVITED' | 'ACTIVE' | 'SUSPENDED' | 'REVOKED'
export const membershipLabels: Record<Membership, string> = {
  INVITED: 'Invitada', ACTIVE: 'Activa', SUSPENDED: 'Suspendida', REVOKED: 'Revocada',
}
export interface ClientFields {
  nombre: string
  apellido: string
  documento: string | null
  telefono: string | null
  direccion: string | null
}
export interface Client extends ClientFields {
  id: number
  email: string
  fechaRegistro: string
  estadoMembresia: Membership
}
interface Page<T> { items: T[]; page: number; size: number; total: number }
interface Subscription { id: number; plan: string; fechaInicio: string; fechaFin: string }

export const clientKeys = {
  all: (gym: string) => ['gym', gym, 'clients'] as const,
  detail: (gym: string, id: number) => [...clientKeys.all(gym), 'detail', id] as const,
}

export function listClients(gym: string, q: string, status: Membership | '', page: number, signal: AbortSignal) {
  const params = new URLSearchParams({ q, page: String(page), size: '10' })
  if (status) params.set('estadoMembresia', status)
  return tenantRequest<Page<Client>>(gym, `/clients?${params}`, { signal })
}

export function getClient(gym: string, id: number, signal: AbortSignal) {
  return tenantRequest<Client>(gym, `/clients/${id}`, { signal })
}

export function getSubscriptions(gym: string, id: number, page: number, signal: AbortSignal) {
  return tenantRequest<Page<Subscription>>(gym, `/subscriptions?clienteId=${id}&vigente=true&page=${page}&size=10`, { signal })
}

export function createClient(gym: string, email: string, profile: ClientFields) {
  return tenantRequest<Client>(gym, '/clients', { method: 'POST', body: { email, profile } })
}
export function editClient(gym: string, id: number, profile: ClientFields) {
  return tenantRequest<Client>(gym, `/clients/${id}`, { method: 'PUT', body: profile })
}
export function deleteClient(gym: string, id: number) {
  return tenantRequest<void>(gym, `/clients/${id}`, { method: 'DELETE' })
}
export function inviteClient(gym: string, email: string) {
  return tenantRequest<void>(gym, '/auth/invitations', { method: 'POST', body: { email, role: 'MEMBER' } })
}
