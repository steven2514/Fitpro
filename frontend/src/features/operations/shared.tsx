
import { useEffect, useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { ApiError, tenantFile } from '../../api/http'
import { gymKeys, type Gym } from '../../api/auth'
import { ProfileProblem } from '../../shared/profiles'
import { useTenantAccess } from '../../api/tenant-access'

export const manager = (gym: Gym) => ['GYM_ADMIN', 'GYM_OWNER'].includes(gym.role)
export const key = (gym: Gym, feature: 'payments' | 'attendance') => ['gym', gym.slug, feature] as const
export const money = new Intl.NumberFormat('es-CO', { style: 'currency', currency: 'COP', currencyDisplay: 'code' })
export const methods = { CASH: 'Efectivo', TRANSFER: 'Transferencia bancaria', CARD: 'Tarjeta (registro manual)', OTHER: 'Otro' }
export const today = (gym: Gym) => {
  const parts = new Intl.DateTimeFormat('en', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: gym.timeZone })
    .formatToParts(new Date())
  const part = (kind: string) => parts.find(value => value.type === kind)?.value
  return [part('year'), part('month'), part('day')].join('-')
}

export function useIdempotency() {
  const last = useRef<{ signature: string; key: string }>(null)
  return {
    key(input: object) {
      const signature = JSON.stringify(input)
      if (last.current?.signature !== signature) last.current = { signature, key: crypto.randomUUID() }
      return last.current.key
    },
    clear() { last.current = null },
  }
}

export function useOperation<T, V>(gym: Gym, feature: 'payments' | 'attendance', action: (input: V) => Promise<T>,
  done?: () => void) {
  const query = useQueryClient()
  return useMutation({ mutationFn: action, gcTime: 0, onSuccess: async () => {
    done?.()
    await Promise.all([query.invalidateQueries({ queryKey: key(gym, feature) }),
      query.invalidateQueries({ queryKey: gymKeys.dashboard(gym.slug) })])
  } })
}

export function Problem({ gym, error, fallback }: { gym: Gym; error: unknown; fallback: string }) {
  return <ProfileProblem gym={gym} error={error}
    fallback={error instanceof ApiError && error.status === 409 ? error.problem?.detail || fallback : fallback} />
}

export function Download({ gym, path, format, name, label }: {
  gym: Gym; path: Parameters<typeof tenantFile>[1]; format: 'text/csv' | 'text/plain'; name: string; label: string
}) {
  const active = useRef<AbortController>(null)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<unknown>()
  useTenantAccess(error, gym)
  useEffect(() => () => active.current?.abort(), [])
  async function download() {
    const controller = new AbortController()
    active.current = controller
    setPending(true)
    setError(undefined)
    try {
      const file = await tenantFile(gym.slug, path, format, controller.signal)
      if (controller.signal.aborted) return
      const url = URL.createObjectURL(file)
      const link = document.createElement('a')
      link.href = url
      link.download = name
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 0)
    } catch (cause) {
      if (!controller.signal.aborted) setError(cause)
    } finally {
      if (!controller.signal.aborted) setPending(false)
    }
  }
  return <><button type="button" className="secondary" disabled={pending} onClick={() => void download()}>{label}</button>
    {error != null && <p role="alert" className="notice">No pudimos descargar el archivo.</p>}</>
}
