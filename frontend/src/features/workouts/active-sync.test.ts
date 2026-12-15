import { beforeEach, expect, it, vi } from 'vitest'
import { ApiError } from '../../api/http'
import { savedSession, sessionCommand, type Session } from './active-model'
import { workoutSync } from './active-sync'

vi.mock('./active-model', async importOriginal => {
  const original = await importOriginal<typeof import('./active-model')>()
  return { ...original, savedSession: vi.fn(), sessionCommand: vi.fn() }
})

const journal = { notes: '', symptoms: '', exercises: [] }
const session: Session = {
  id: 1, status: 'ACTIVE', revision: 1, startedAt: '2026-12-20T10:00:00Z',
  endedAt: null, asOf: '2026-12-20T10:00:00Z', totalMillis: 0, effectiveMillis: 0, journal, summary: null,
  planned: { title: 'Libre', source: 'FREE', day: null, exercises: [] },
}

beforeEach(() => vi.resetAllMocks())

it('retries a lost response using the exact same idempotency key and payload', async () => {
  const sync = workoutSync('norte', session, vi.fn())
  const draft = { ...journal, notes: 'Serie registrada' }
  sync.edit(draft)
  vi.mocked(sessionCommand).mockRejectedValueOnce(new TypeError('offline'))
    .mockResolvedValueOnce({ ...session, revision: 2, journal: draft })
  await sync.flush()
  expect(sync.state().pending).toBe(true)
  await sync.flush()
  expect(vi.mocked(sessionCommand).mock.calls[0]?.[2]).toEqual(vi.mocked(sessionCommand).mock.calls[1]?.[2])
  expect(sync.state()).toMatchObject({ pending: false, journal: draft, session: { revision: 2 } })
})

it('keeps the draft visible after a conflict until the member explicitly reloads', async () => {
  const sync = workoutSync('norte', session, vi.fn())
  sync.edit({ ...journal, notes: 'Local' })
  vi.mocked(sessionCommand).mockRejectedValueOnce(new ApiError(409))
  await sync.flush()
  await sync.flush()
  expect(sessionCommand).toHaveBeenCalledTimes(1)
  expect(sync.state().journal.notes).toBe('Local')
  vi.mocked(savedSession).mockResolvedValueOnce({ ...session, revision: 2, journal: { ...journal, notes: 'Otro dispositivo' } })
  await sync.loadServer()
  expect(sync.state()).toMatchObject({ pending: false, journal: { notes: 'Otro dispositivo' } })
})
