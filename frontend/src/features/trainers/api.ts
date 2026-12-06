import { tenantRequest } from '../../api/http'
import type { Membership, Page } from '../../shared/profiles'
import type { Scheduled } from '../classes/api'

export interface TrainerFields { nombre: string; especialidad: string | null; horario: string | null; telefono: string | null }
export interface Trainer extends TrainerFields { id: number; email: string; estadoMembresia: Membership }
type TrainerSummary = Pick<Trainer, 'id' | 'nombre' | 'especialidad' | 'estadoMembresia'>
export interface AssignedClass { id: number; nombre: string; diaSemana: string; hora: string; inscritos: number; capacidad: number }
export interface Student { id: number; nombre: string; apellido: string }
export interface TrainerDashboardData {
  fechaLocal: string
  alumnos: number
  clases: number
  inscripciones: number
  rutinas: number
  proximas: { fecha: string; clase: Scheduled }[]
}

export const trainerKeys = {
  all: (gym: string) => ['gym', gym, 'trainers'] as const,
  detail: (gym: string, id: number | 'me') => [...trainerKeys.all(gym), 'detail', id] as const,
}

export function listTrainers(gym: string, q: string, status: Membership | '', page: number, signal: AbortSignal) {
  const params = new URLSearchParams({ q, page: String(page), size: '10' })
  if (status) params.set('estadoMembresia', status)
  return tenantRequest<Page<TrainerSummary>>(gym, `/trainers?${params}`, { signal })
}

export function getTrainer(gym: string, id: number | 'me', signal: AbortSignal) {
  return tenantRequest<Trainer>(gym, `/trainers/${id}`, { signal })
}

export function getTrainerDashboard(gym: string, signal: AbortSignal) {
  return tenantRequest<TrainerDashboardData>(gym, '/trainers/me/dashboard', { signal })
}

export function getClasses(gym: string, id: number, page: number, signal: AbortSignal) {
  return tenantRequest<Page<AssignedClass>>(gym, `/trainers/${id}/classes?page=${page}&size=10`, { signal })
}

export function getStudents(gym: string, id: number, page: number, signal: AbortSignal) {
  return tenantRequest<Page<Student>>(gym, `/trainers/${id}/students?page=${page}&size=10`, { signal })
}

export function createTrainer(gym: string, email: string, profile: TrainerFields) {
  return tenantRequest<Trainer>(gym, '/trainers', { method: 'POST', body: { email, profile } })
}
export function editTrainer(gym: string, id: number, profile: TrainerFields) {
  return tenantRequest<Trainer>(gym, `/trainers/${id}`, { method: 'PUT', body: profile })
}
export function deleteTrainer(gym: string, id: number) {
  return tenantRequest<void>(gym, `/trainers/${id}`, { method: 'DELETE' })
}
export function inviteTrainer(gym: string, email: string) {
  return tenantRequest<void>(gym, '/auth/invitations', { method: 'POST', body: { email, role: 'TRAINER' } })
}
