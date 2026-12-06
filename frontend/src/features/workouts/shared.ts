import { useQueryClient } from '@tanstack/react-query'
import { gymKeys, type Gym } from '../../api/auth'
import { workoutKeys } from './api'

export const workoutPath = (gym: Gym) => `/app/g/${encodeURIComponent(gym.slug)}/rutinas`
export const canEdit = (gym: Gym) => gym.role !== 'MEMBER'
export const canManage = (gym: Gym) => gym.role === 'GYM_ADMIN' || gym.role === 'GYM_OWNER'

export function useWorkoutChanges(gym: string) {
  const client = useQueryClient()
  return async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: workoutKeys.all(gym) }),
      client.invalidateQueries({ queryKey: [...gymKeys.dashboard(gym), 'trainer'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'clients', 'detail'] }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'trainers', 'detail'] }),
    ])
  }
}

export function positiveId(text: string | undefined) {
  return text && /^[1-9]\d*$/.test(text) && Number.isSafeInteger(Number(text)) ? Number(text) : 0
}
