import { useQueryClient } from '@tanstack/react-query'
import { gymKeys, type Gym } from '../api/auth'
import { useTenantAccess } from '../api/tenant-access'

export interface Page<T> { items: T[]; page: number; size: number; total: number }

export const membershipLabels = {
  INVITED: 'Invitada', ACTIVE: 'Activa', SUSPENDED: 'Suspendida', REVOKED: 'Revocada',
} as const
export type Membership = keyof typeof membershipLabels

export function ProfileProblem({ error, gym, fallback }: { error: unknown; gym: Gym; fallback: string }) {
  const status = useTenantAccess(error, gym)
  return <p role="alert" className="notice">{status === 403 ? 'Tu rol no permite esta operación.'
    : status === 429 ? 'Demasiados intentos. Inténtalo más tarde.' : fallback}</p>
}

export function Pager({ page, size, total, change }: { page: number; size: number; total: number; change: (page: number) => void }) {
  return <nav className="report-pager" aria-label="Paginación">
    <button type="button" className="secondary" disabled={page === 0} onClick={() => change(page - 1)}>Anterior</button>
    <span>Página {page + 1} de {Math.max(1, Math.ceil(total / size))}</span>
    <button type="button" className="secondary" disabled={(page + 1) * size >= total} onClick={() => change(page + 1)}>Siguiente</button>
  </nav>
}

export function useProfileChanges(gym: string, scope: 'clients' | 'trainers') {
  const client = useQueryClient()
  return async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: ['gym', gym, scope] }),
      client.invalidateQueries({ queryKey: gymKeys.dashboard(gym) }),
      client.invalidateQueries({ queryKey: ['gym', gym, 'charts'] }),
    ])
  }
}

export function ConfirmProfileRemoval({ pending, cancel, confirm, label, gym, error }: {
  pending: boolean; cancel: () => void; confirm: () => void; label: string; gym: Gym; error: unknown
}) {
  return <section className="client-confirm" role="alertdialog" aria-labelledby="delete-title" aria-describedby="delete-help">
    <h2 id="delete-title">¿Eliminar este perfil?</h2>
    <p id="delete-help">Se eliminará el perfil de {label} de este gimnasio. La identidad global y su membresía se conservan.</p>
    <div className="client-actions">
      <button className="secondary" disabled={pending} onClick={cancel}>Cancelar</button>
      <button className="secondary danger-action" disabled={pending} onClick={confirm}>
        {pending ? 'Eliminando…' : 'Confirmar eliminación'}
      </button>
    </div>
    {error != null && <ProfileProblem error={error} gym={gym}
      fallback="No se pudo eliminar el perfil. Comprueba si tiene registros relacionados o si cambió el gimnasio activo." />}
  </section>
}
