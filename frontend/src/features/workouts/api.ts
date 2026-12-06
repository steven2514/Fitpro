import { tenantRequest } from '../../api/http'
import type { Page } from '../../shared/profiles'

export interface WorkoutFields { nombre: string; objetivo: string | null; nivel: string | null }
export interface Workout extends WorkoutFields { id: number; clienteId: number; entrenadorId: number | null; socio: string; entrenador: string | null }
export interface CatalogFields { nombre: string; grupoMuscular: string; descripcion: string | null; instrucciones: string | null }
export interface CatalogEntry extends CatalogFields { id: number }
export interface ExerciseFields extends Omit<CatalogFields, 'grupoMuscular'> {
  grupoMuscular: string | null; series: number; repeticiones: number; descansoSegundos: number; orden: number | null; catalogoId?: number
}
export interface Exercise extends ExerciseFields { id: number; rutinaId: number }

export const workoutKeys = {
  all: (gym: string) => ['gym', gym, 'workouts'] as const,
  detail: (gym: string, id: number) => [...workoutKeys.all(gym), 'detail', id] as const,
  catalog: (gym: string) => [...workoutKeys.all(gym), 'catalog'] as const,
}
export function workouts(gym: string, q: string, nivel: string, page: number, signal: AbortSignal, client?: number, trainer?: number) {
  const params = new URLSearchParams({ q, nivel, page: String(page), size: '10' })
  if (client) params.set('clienteId', String(client))
  if (trainer) params.set('entrenadorId', String(trainer))
  return tenantRequest<Page<Workout>>(gym, `/workouts?${params}`, { signal })
}
export const workout = (gym: string, id: number, signal: AbortSignal) =>
  tenantRequest<Workout>(gym, `/workouts/${id}`, { signal })
export const createWorkout = (gym: string, rutina: WorkoutFields, clienteId: number, entrenadorId: number | null) =>
  tenantRequest<Workout>(gym, '/workouts', { method: 'POST', body: { rutina, clienteId, entrenadorId } })
export const editWorkout = (gym: string, id: number, data: WorkoutFields) =>
  tenantRequest<Workout>(gym, `/workouts/${id}`, { method: 'PUT', body: data })
export const removeWorkout = (gym: string, id: number) =>
  tenantRequest<void>(gym, `/workouts/${id}`, { method: 'DELETE' })
export const exercises = (gym: string, id: number, page: number, signal: AbortSignal) =>
  tenantRequest<Page<Exercise>>(gym, `/workouts/${id}/exercises?page=${page}&size=10`, { signal })
export const saveExercise = (gym: string, workoutId: number, data: ExerciseFields, id?: number) => id === undefined
  ? tenantRequest<Exercise>(gym, `/workouts/${workoutId}/exercises`, { method: 'POST', body: data })
  : tenantRequest<Exercise>(gym, `/workouts/${workoutId}/exercises/${id}`, { method: 'PUT', body: data })
export const removeExercise = (gym: string, workoutId: number, id: number) =>
  tenantRequest<void>(gym, `/workouts/${workoutId}/exercises/${id}`, { method: 'DELETE' })
export const catalog = (gym: string, q: string, group: string, page: number, signal: AbortSignal) => {
  const params = new URLSearchParams({ q, grupo: group, page: String(page), size: '10' })
  return tenantRequest<Page<CatalogEntry>>(gym, `/workouts/catalog?${params}`, { signal })
}
export const catalogEntry = (gym: string, id: number, signal: AbortSignal) =>
  tenantRequest<CatalogEntry>(gym, `/workouts/catalog/${id}`, { signal })
export const saveCatalog = (gym: string, data: CatalogFields, id?: number) => id === undefined
  ? tenantRequest<CatalogEntry>(gym, '/workouts/catalog', { method: 'POST', body: data })
  : tenantRequest<CatalogEntry>(gym, `/workouts/catalog/${id}`, { method: 'PUT', body: data })
export const removeCatalog = (gym: string, id: number) =>
  tenantRequest<void>(gym, `/workouts/catalog/${id}`, { method: 'DELETE' })
