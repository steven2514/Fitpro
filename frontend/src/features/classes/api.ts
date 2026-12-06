import { tenantRequest } from '../../api/http'
import type { Page } from '../../shared/profiles'

export const days = [
  ['MONDAY', 'Lunes'], ['TUESDAY', 'Martes'], ['WEDNESDAY', 'Miércoles'],
  ['THURSDAY', 'Jueves'], ['FRIDAY', 'Viernes'], ['SATURDAY', 'Sábado'], ['SUNDAY', 'Domingo'],
] as const
export type Day = typeof days[number][0]
export interface ClassFields {
  nombre: string; descripcion: string | null; capacidad: number; diaSemana: Day;
  hora: string; duracionMinutos: number; entrenadorId: number | null
}
export interface Scheduled extends ClassFields { id: number; entrenador: string | null; inscritos: number; cuposDisponibles: number }
export interface Participant { clienteId: number; nombre: string; apellido: string }
export interface OwnEnrollment { inscrito: boolean; elegible: boolean }
export interface ClassFilter { q: string; day: Day | ''; available: boolean; page: number; size: number }

export const classKeys = {
  all: (gym: string) => ['gym', gym, 'classes'] as const,
  detail: (gym: string, id: number) => [...classKeys.all(gym), 'detail', id] as const,
}

export function listClasses(gym: string, filter: ClassFilter, signal: AbortSignal) {
  const params = new URLSearchParams({
    q: filter.q, disponibles: String(filter.available), page: String(filter.page), size: String(filter.size),
  })
  if (filter.day) params.set('diaSemana', filter.day)
  return tenantRequest<Page<Scheduled>>(gym, `/classes?${params}`, { signal })
}
export function getClass(gym: string, id: number, signal: AbortSignal) {
  return tenantRequest<Scheduled>(gym, `/classes/${id}`, { signal })
}
export function saveClass(gym: string, data: ClassFields, id?: number) {
  return id === undefined ? tenantRequest<Scheduled>(gym, '/classes', { method: 'POST', body: data })
    : tenantRequest<Scheduled>(gym, `/classes/${id}`, { method: 'PUT', body: data })
}
export function deleteClass(gym: string, id: number) {
  return tenantRequest<void>(gym, `/classes/${id}`, { method: 'DELETE' })
}
export function getParticipants(gym: string, id: number, page: number, signal: AbortSignal) {
  return tenantRequest<Page<Participant>>(gym, `/classes/${id}/enrollments?page=${page}&size=10`, { signal })
}
export function getOwnEnrollment(gym: string, id: number, signal: AbortSignal) {
  return tenantRequest<OwnEnrollment>(gym, `/classes/${id}/enrollment`, { signal })
}
export function changeEnrollment(gym: string, id: number, action: 'enroll' | 'cancel', client?: number) {
  if (client === undefined) {
    return tenantRequest<void>(gym, `/classes/${id}/enrollment`, { method: action === 'enroll' ? 'POST' : 'DELETE' })
  }
  return action === 'enroll'
    ? tenantRequest<void>(gym, `/classes/${id}/enrollments`, { method: 'POST', body: { clienteId: client } })
    : tenantRequest<void>(gym, `/classes/${id}/enrollments/${client}`, { method: 'DELETE' })
}
