import { tenantRequest } from '../../api/http'
import type { Page } from '../../shared/profiles'
export interface FoodFields { tipoComida: string; calorias: number; proteinasGramos: number; carbohidratosGramos: number; grasasGramos: number; descripcion: string | null }
export interface Food extends FoodFields { id: number; clienteId: number }
export interface Measurement { fecha: string; pesoKg: number; estaturaMetros: number; imc: number; cambioPesoKg: number | null }
export interface MeasurementFields { pesoKg: number; estaturaMetros: number }
export type Purpose = 'COACHING' | 'OPERATIONAL_SUPPORT'
export interface Grant { id: number; email: string; proposito: Purpose; venceUtc: string }
const pageSize = 10
export const key = (gym: string) => ['gym', gym, 'wellness'] as const
export const foodList = (gym: string, page: number, signal: AbortSignal, client?: number) =>
  tenantRequest<Page<Food>>(gym, `/nutrition?page=${page}&size=${pageSize}${client ? '&clienteId=' + client : ''}`, { signal })
export const saveFood = (gym: string, client: number, fields: FoodFields, id?: number) => id === undefined
  ? tenantRequest<Food>(gym, '/nutrition', { method: 'POST', body: { clienteId: client, recomendacion: fields } })
  : tenantRequest<Food>(gym, `/nutrition/${id}`, { method: 'PUT', body: fields })
export const deleteFood = (gym: string, id: number) => tenantRequest<void>(gym, `/nutrition/${id}`, { method: 'DELETE' })
export const measurements = (gym: string, page: number, signal: AbortSignal, client?: number) =>
  tenantRequest<Page<Measurement>>(gym, `/progress/${client ? 'clients/' + client : 'measurements'}?page=${page}&size=${pageSize}`, { signal })
export const measure = (gym: string, date: string, fields: MeasurementFields) =>
  tenantRequest<Measurement>(gym, `/progress/measurements/${date}`, { method: 'PUT', body: fields })
export const grants = (gym: string, page: number, signal: AbortSignal) =>
  tenantRequest<Page<Grant>>(gym, `/progress/access?page=${page}&size=${pageSize}`, { signal })
export const grant = (gym: string, body: { email: string; proposito: Purpose; dias: number }) =>
  tenantRequest<Grant>(gym, '/progress/access', { method: 'POST', body })
export const revoke = (gym: string, id: number) => tenantRequest<void>(gym, `/progress/access/${id}`, { method: 'DELETE' })
