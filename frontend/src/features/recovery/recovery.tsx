import { useState, type FormEvent } from 'react'
import { useMutation } from '@tanstack/react-query'
import { Link } from 'react-router'
import { ApiError, globalRequest, resetCsrf } from '../../api/http'

export function Recovery() {
  const [step, setStep] = useState<'request' | 'reset' | 'done'>('request')
  const [validation, setValidation] = useState('')
  const request = useMutation({
    mutationFn: (email: string) => globalRequest<void>('/auth/password/forgot', { method: 'POST', body: { email } }),
    onSuccess: () => setStep('reset'),
    onError: error => { if (error instanceof ApiError && error.status === 403) resetCsrf() },
  })
  const reset = useMutation({
    gcTime: 0,
    mutationFn: (body: { token: string; password: string }) =>
      globalRequest<void>('/auth/password/reset', { method: 'POST', body }),
    onSuccess: () => { resetCsrf(); setStep('done') },
    onError: error => { if (error instanceof ApiError && error.status === 403) resetCsrf() },
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    setValidation('')
    if (step === 'request') {
      request.mutate(String(fields.get('email')).trim())
      return
    }
    const password = String(fields.get('password'))
    if (password !== fields.get('confirmation')) {
      setValidation('Las contraseñas deben coincidir.')
      return
    }
    if ([...password].length < 12 || new TextEncoder().encode(password).length > 72 || !password.trim()) {
      setValidation('Usa al menos 12 caracteres y un máximo de 72 bytes.')
      return
    }
    reset.mutate({ token: String(fields.get('token')).trim(), password })
  }

  const pending = request.isPending || reset.isPending
  const error = step === 'request' ? request.error : reset.error
  const status = error instanceof ApiError ? error.status : undefined
  return <section className="access-form">
    <h1>{step === 'done' ? 'Contraseña actualizada' : step === 'reset' ? 'Crea una nueva contraseña' : 'Recupera tu acceso'}</h1>
    {step === 'done' ? <p role="status">Ya puedes iniciar sesión con tu nueva contraseña.</p> :
      <form key={step} onSubmit={submit}>
        {step === 'request' ? <>
          <p className="access-intro">Solicita un código para restablecer tu contraseña.</p>
          <label htmlFor="recovery-email">Correo electrónico</label>
          <input id="recovery-email" name="email" type="email" autoComplete="username" required maxLength={254} />
          <button className="primary" disabled={pending}>{pending ? 'Enviando…' : 'Solicitar código'}</button>
          <button className="secondary recovery-secondary" type="button" disabled={pending} onClick={() => setStep('reset')}>Ya tengo un código</button>
        </> : <>
          <p className="access-intro">Si existe una cuenta para ese correo, recibirás un código que caduca en 30 minutos.</p>
          <label htmlFor="recovery-token">Código de recuperación</label>
          <input id="recovery-token" name="token" autoComplete="one-time-code" autoCapitalize="none" required maxLength={43}
            pattern="[A-Za-z0-9_\-]{43}" />
          <label htmlFor="recovery-password">Nueva contraseña</label>
          <input id="recovery-password" name="password" type="password" autoComplete="new-password" required maxLength={72} />
          <label htmlFor="recovery-confirmation">Confirma la contraseña</label>
          <input id="recovery-confirmation" name="confirmation" type="password" autoComplete="new-password" required maxLength={72} />
          <button className="primary" disabled={pending}>{pending ? 'Guardando…' : 'Actualizar contraseña'}</button>
          <button className="secondary recovery-secondary" type="button" disabled={pending} onClick={() => { setValidation(''); request.reset(); reset.reset(); setStep('request') }}>Solicitar otro código</button>
        </>}
        {validation && <p className="notice" role="alert">{validation}</p>}
        {error && <p className="notice" role="alert">{status === 429 ? 'Demasiados intentos. Inténtalo más tarde.'
          : status === 403 ? 'La sesión cambió. Vuelve a intentarlo.'
          : step === 'reset' && (status === 400 || status === 401) ? 'El código o la contraseña no son válidos. Puedes solicitar otro código.'
          : 'No pudimos completar la solicitud. Inténtalo de nuevo.'}</p>}
      </form>}
    <Link className="access-link" to="/app/acceso">Volver al acceso</Link>
  </section>
}
