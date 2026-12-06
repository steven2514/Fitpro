import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import { activeGym, authKeys, type Gym } from './auth'
import { ApiError, resetCsrf } from './http'

export function useTenantAccess(error: unknown, gym: Gym) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const { slug, role } = gym
  const status = error instanceof ApiError ? error.status : undefined

  useEffect(() => {
    const controller = new AbortController()
    const endSession = async () => {
      await client.cancelQueries()
      if (controller.signal.aborted) return
      resetCsrf()
      client.clear()
      navigate('/app/acceso', { replace: true })
    }
    async function reconcile() {
      if (status === 401) {
        await endSession()
      } else if (status === 403 || status === 409) {
        try {
          const current = await activeGym(controller.signal)
          if (controller.signal.aborted || (current?.slug === slug && current.role === role)) return
          await client.cancelQueries({ queryKey: ['gym'] })
          if (controller.signal.aborted) return
          client.removeQueries({ queryKey: ['gym'] })
          client.removeQueries({ queryKey: authKeys.active })
          navigate('/app/gimnasios', { replace: true, state: { gymChanged: true } })
          void client.invalidateQueries({ queryKey: authKeys.gyms })
        } catch (cause) {
          if (cause instanceof ApiError && cause.status === 401) await endSession()
        }
      }
    }
    void reconcile()
    return () => controller.abort()
  }, [client, navigate, role, slug, status])

  return status
}
