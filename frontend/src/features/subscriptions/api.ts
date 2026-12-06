import { tenantRequest } from '../../api/http'
import type { Page } from '../../shared/profiles'

export interface PlanFields {
  nombre: string; descripcion: string | null; precioContrato: number; duracionDias: number;
  beneficios: string | null; incluyeClases: boolean; destacado: boolean
}
export interface Plan extends PlanFields { id: number; activo: boolean; moneda: 'COP' }
export interface Subscription {
  id: number; clienteId: number; planId: number; plan: string; socio: string;
  fechaInicio: string; fechaFin: string; estado: 'ACTIVA' | 'VENCIDA' | 'CANCELADA';
  importeContratado: number; incluyeClases: boolean; moneda: 'COP'; vigente: boolean; proximaAVencer: boolean
  beneficiosContratados?: string | null; beneficiosRegistrados?: boolean
}
export const filterStates = [
  ['VIGENTE', 'Vigentes'], ['PROXIMA', 'Próximas a vencer'], ['VENCIDA', 'Vencidas'], ['CANCELADA', 'Canceladas'],
] as const
export interface SubscriptionFilter {
  clienteId?: number; planId?: number; estado?: typeof filterStates[number][0]; venceDesde?: string; venceHasta?: string
}
export const subscriptionKeys = {
  plans: (gym: string) => ['gym', gym, 'plans'] as const,
  all: (gym: string) => ['gym', gym, 'subscriptions'] as const,
}

export function listPlans(gym: string, active: boolean, page: number, signal: AbortSignal) {
  return tenantRequest<Page<Plan>>(gym, `/plans?soloActivos=${active}&page=${page}&size=10`, { signal })
}

export function getPlan(gym: string, id: number, signal: AbortSignal) {
  return tenantRequest<Plan>(gym, `/plans/${id}`, { signal })
}

export function savePlan(gym: string, fields: PlanFields, id?: number) {
  return id === undefined ? tenantRequest<Plan>(gym, '/plans', { method: 'POST', body: fields })
    : tenantRequest<Plan>(gym, `/plans/${id}`, { method: 'PUT', body: fields })
}

export function deactivatePlan(gym: string, id: number) {
  return tenantRequest<Plan>(gym, `/plans/${id}/deactivate`, { method: 'POST' })
}

export function listSubscriptions(gym: string, filter: SubscriptionFilter, page: number, signal: AbortSignal) {
  const params = new URLSearchParams({ page: String(page), size: '10' })
  for (const [name, value] of Object.entries(filter)) if (value != null && value !== '') params.set(name, String(value))
  return tenantRequest<Page<Subscription>>(gym, `/subscriptions?${params}`, { signal })
}

export function getSubscription(gym: string, id: number, signal: AbortSignal) {
  return tenantRequest<Subscription>(gym, `/subscriptions/${id}`, { signal })
}

export function contract(gym: string, client: number, plan: number) {
  return tenantRequest<Subscription>(gym, '/subscriptions', { method: 'POST', body: { clienteId: client, planId: plan } })
}

export function renew(gym: string, row: Subscription) {
  return tenantRequest<Subscription>(gym, `/subscriptions/${row.id}/renew`,
    { method: 'POST', body: { fechaFinEsperada: row.fechaFin } })
}

export function switchPlan(gym: string, row: Subscription, plan: number) {
  return tenantRequest<Subscription>(gym, `/subscriptions/${row.id}/change`, { method: 'POST', body: { planId: plan } })
}

export function cancel(gym: string, id: number) {
  return tenantRequest<void>(gym, `/subscriptions/${id}/cancel`, { method: 'POST' })
}
