import { useEffect, useRef, useState } from 'react'
import { ApiError } from '../../api/http'
import { isOpen, savedSession, sessionCommand, type Action, type Command, type Journal, type Session } from './active-model'

type State = { session: Session; journal: Journal; pending: boolean; sending: boolean; action?: Action; error?: unknown }
const retryable = (error: unknown) => !(error instanceof ApiError) || error.status >= 500 || error.status === 429
const requiresRevision = (error: unknown) => error instanceof ApiError && [401, 403, 409].includes(error.status)

export function workoutSync(gym: string, initial: Session, publish: (state: State) => void) {
  let session = initial
  let journal = initial.journal
  let generation = 0
  let durable = 0
  let sending = false
  let actionInFlight: Action | undefined
  let retry: { body: Command; generation: number } | undefined
  let error: unknown
  const state = (): State => ({ session, journal, pending: durable !== generation || retry !== undefined,
    sending, action: actionInFlight ?? retry?.body.action, error })

  async function flush(action: Action = 'SAVE') {
    if (sending || !isOpen(session.status) || (requiresRevision(error) && retry === undefined)) return
    if (!retry && action === 'SAVE' && generation === durable) return
    const attempt = retry ?? { body: { requestKey: crypto.randomUUID(), revision: session.revision, action, journal }, generation }
    sending = true
    actionInFlight = attempt.body.action
    error = undefined
    publish(state())
    try {
      session = await sessionCommand(gym, session.id, attempt.body)
      durable = attempt.generation
      if (generation === durable) journal = session.journal
      retry = undefined
    } catch (failure) {
      error = failure
      retry = retryable(failure) ? attempt : undefined
    } finally {
      sending = false
      actionInFlight = undefined
      publish(state())
    }
    if (!error && durable !== generation && isOpen(session.status)) void flush()
  }

  return {
    state, flush,
    edit(next: Journal) {
      journal = next
      generation++
      if (!requiresRevision(error) && !retry) error = undefined
      publish(state())
    },
    async loadServer() {
      if (sending) return
      sending = true
      publish(state())
      try {
        session = await savedSession(gym, session.id)
        journal = session.journal
        durable = ++generation
        error = undefined
        retry = undefined
      } catch (failure) {
        error = failure
      } finally {
        sending = false
        publish(state())
      }
    },
  }
}

export function useWorkoutSync(gym: string, initial: Session) {
  const [state, setState] = useState<State>({ session: initial, journal: initial.journal, sending: false, pending: false })
  const mounted = useRef(true)
  const [sync] = useState(() => workoutSync(gym, initial, set => { if (mounted.current) setState(set) }))

  useEffect(() => {
    mounted.current = true
    function connected() { if (retryable(sync.state().error)) void sync.flush() }
    function beforeUnload(event: BeforeUnloadEvent) {
      if (!sync.state().pending && !sync.state().sending) return
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('online', connected)
    window.addEventListener('beforeunload', beforeUnload)
    return () => {
      mounted.current = false
      window.removeEventListener('online', connected)
      window.removeEventListener('beforeunload', beforeUnload)
      if (!sync.state().error) void sync.flush()
    }
  }, [sync])

  useEffect(() => {
    if (!state.pending || state.sending || state.error) return
    const timer = window.setTimeout(() => void sync.flush(), 650)
    return () => window.clearTimeout(timer)
  }, [state, sync])

  return { state, sync }
}
