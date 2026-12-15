import { tenantRequest } from '../../api/http'
import type { Measurement } from './personal-plan'

export type Status = 'ACTIVE' | 'PAUSED' | 'FINISHED' | 'ENDED_EARLY' | 'CANCELLED'
export type Source = 'PERSONAL' | 'ASSIGNED' | 'FREE'
export type Action = 'SAVE' | 'PAUSE' | 'RESUME' | 'FINISH' | 'END_EARLY' | 'CANCEL'
type SetType = 'WARMUP' | 'WORKING'
export type ActualSet = {
  id: string; type: SetType; completed: boolean; reps: number | null; durationSeconds: number | null
  loadKg: number | null; rir: number | null; rpe: number | null
}
export type Entry = {
  id: string; catalogId: number | null; name: string; measurement: Measurement
  notes: string; sets: ActualSet[]
}
export type Journal = { exercises: Entry[]; notes: string; symptoms: string }
type Target = {
  type: SetType; count: number; minReps: number | null; maxReps: number | null
  durationSeconds: number | null; loadKg: number | null; restSeconds: number; rir: number | null; rpe: number | null
}
export type PlannedExercise = { id: string; name: string; measurement: Measurement; notes: string; sets: Target[] }
export type Summary = {
  exercises: number; warmups: number; workingSets: number; warmupReps: number; workingReps: number
  warmupVolume: number; workingVolume: number
}
export type Session = {
  id: number; status: Status; revision: number; startedAt: string; endedAt: string | null; asOf: string
  totalMillis: number; effectiveMillis: number; journal: Journal; summary: Summary | null
  planned: { title: string; source: Source; day: number | null; exercises: PlannedExercise[] }
}
export type Listing = { id: number; title: string; status: Status; startedAt: string; endedAt: string }
export type Start = { requestKey: string; source: Source; routineId: number | null; day: number | null }
export type Command = { requestKey: string; revision: number; action: Action; journal: Journal }
export type Previous = { endedAt: string; occurrences: ActualSet[][] }

const api = '/workout-sessions'
export const sessionKeys = (gym: string) => ['gym', gym, 'workout-sessions'] as const
export const currentSession = (gym: string, signal?: AbortSignal) =>
  tenantRequest<Session | undefined>(gym, `${api}/current`, { signal })
export const workoutHistory = (gym: string, signal?: AbortSignal) =>
  tenantRequest<Listing[]>(gym, api, { signal })
export const savedSession = (gym: string, id: number, signal?: AbortSignal) =>
  tenantRequest<Session>(gym, `${api}/${id}`, { signal })
export const startSession = (gym: string, body: Start) => tenantRequest<Session>(gym, api, { method: 'POST', body })
export const sessionCommand = (gym: string, id: number, body: Command) =>
  tenantRequest<Session>(gym, `${api}/${id}/commands`, { method: 'POST', body })
export const previousExercise = (gym: string, session: number, exercise: string, signal?: AbortSignal) =>
  tenantRequest<Previous | undefined>(gym, `${api}/${session}/previous/${exercise}`, { signal })
export const isOpen = (status: Status) => status === 'ACTIVE' || status === 'PAUSED'

export function elapsed(millis: number) {
  const total = Math.max(0, Math.floor(millis / 1000))
  const hours = Math.floor(total / 3600)
  const minutes = Math.floor(total / 60) % 60
  const seconds = total % 60
  return [hours, minutes, seconds].map(value => String(value).padStart(2, '0')).join(':')
}

export function newActualSet(type: SetType = 'WORKING'): ActualSet {
  return { id: crypto.randomUUID(), type, completed: false, reps: null, durationSeconds: null, loadKg: null, rir: null, rpe: null }
}

export function setLabel(set: ActualSet, measure?: Measurement) {
  const output = measure === 'DURATION' || (measure === undefined && set.durationSeconds !== null)
    ? `${set.durationSeconds ?? 0} s` : `${set.reps ?? 0} rep`
  return `${set.type === 'WARMUP' ? 'Aproximación' : 'Efectiva'} · ${output}${set.loadKg === null ? '' : ` · ${set.loadKg} kg`}`
}

export function canComplete(set: ActualSet, measurement: Measurement) {
  const amount = measurement === 'DURATION' ? set.durationSeconds : set.reps
  return amount !== null && Number.isInteger(amount) && amount >= 1 && amount <= (measurement === 'DURATION' ? 86400 : 10000)
}
