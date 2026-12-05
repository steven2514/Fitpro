import { useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router'
import { ApiError, globalRequest, resetCsrf } from '../../api/http'

export function AcceptInvitation() {
  const [params] = useSearchParams()
  const [existing, setExisting] = useState(() => params.get('cuenta') === 'existente')
  const [invalid, setInvalid] = useState(false)
  const accept = useMutation({
    gcTime: 0,
    mutationFn: (body: { token: string; password: string | null }) =>
      globalRequest<void>('/auth/invitations/accept', { method: 'POST', body }),
    onError: error => { if (error instanceof ApiError && error.status === 403) resetCsrf() },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const password = existing ? null : String(values.get('password'))
    const invalidPassword = password !== null && ([...password].length < 12 || !password.trim()
      || new TextEncoder().encode(password).length > 72 || password !== values.get('confirmation'))
    setInvalid(invalidPassword)
    if (!invalidPassword) accept.mutate({ token: String(values.get('token')).trim(), password })
  }
  return <section className="access-form">
    <h1>Acepta tu invitación</h1>
    {accept.isSuccess ? <><p role="status">Invitación aceptada.</p>
      <Link className="access-link" to={existing ? '/app/gimnasios' : '/app/acceso'}>{existing ? 'Seleccionar gimnasio' : 'Iniciar sesión'}</Link></> :
      <form onSubmit={submit} className="invite-accept">
        <p className="access-intro">Introduce el código recibido por correo. Caduca en 24 horas.</p>
        <label className="invite-option"><input type="checkbox" checked={existing} disabled={accept.isPending}
          onChange={event => { setExisting(event.target.checked); accept.reset(); setInvalid(false) }} /> Ya tengo una cuenta</label>
        {existing && <Link className="access-link" to="/app/acceso?continuar=invitacion">Iniciar sesión con el correo invitado</Link>}
        <label htmlFor="invite-code">Código de invitación</label>
        <input id="invite-code" name="token" maxLength={43} pattern="[A-Za-z0-9_\-]{43}" autoComplete="one-time-code" required />
        {!existing && <>
          <label htmlFor="invite-password">Contraseña</label>
          <input id="invite-password" name="password" type="password" autoComplete="new-password" maxLength={72} required />
          <label htmlFor="invite-confirmation">Confirma la contraseña</label>
          <input id="invite-confirmation" name="confirmation" type="password" autoComplete="new-password" maxLength={72} required />
        </>}
        {invalid && <p className="notice" role="alert">Usa contraseñas iguales, con al menos 12 caracteres y un máximo de 72 bytes.</p>}
        {accept.isError && <p className="notice" role="alert">{accept.error instanceof ApiError && accept.error.status === 403
          ? 'Si ya tienes cuenta, inicia sesión con el correo invitado y vuelve a intentar.'
          : 'No pudimos aceptar la invitación. Comprueba el código o solicita otro al gimnasio.'}</p>}
        <button className="primary" disabled={accept.isPending}>{accept.isPending ? 'Confirmando…' : 'Aceptar invitación'}</button>
      </form>}
  </section>
}
