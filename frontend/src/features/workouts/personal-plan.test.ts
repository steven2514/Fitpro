import { expect, it } from 'vitest'
import { blankPlan, moveExercise, torsoPierna } from './personal-plan'

it('imports an independent seven-day Torso-Pierna draft without prescribing loads or failure', () => {
  const plan = torsoPierna()
  expect(plan.days.map(day => day.exercises.length)).toEqual([6, 6, 0, 7, 6, 0, 0])
  expect(plan.days[2]?.type).toBe('RECOVERY')
  expect(plan.days.flatMap(day => day.exercises.flatMap(exercise => exercise.sets))
    .every(series => series.loadKg === null && series.rir === null && series.rpe === null)).toBe(true)
  plan.days[0]!.exercises[0]!.name = 'Personalizado'
  expect(torsoPierna().days[0]!.exercises[0]!.name).toBe('Press inclinado con mancuernas')
  expect(blankPlan().days.every(day => day.type === 'REST')).toBe(true)
})

it('reorders a copy while retaining exercise notes and sets', () => {
  const exercises = torsoPierna().days[0]!.exercises
  const ordered = moveExercise(exercises, 0, 1)
  expect(ordered[1]).toBe(exercises[0])
  expect(ordered[0]).toBe(exercises[1])
  expect(moveExercise(exercises, 0, -1)).toEqual(exercises)
})

it('configures the plank by duration and leaves the other torso exercises in repetitions', () => {
  const plan = torsoPierna()
  const plank = plan.days[1]?.exercises.find(exercise => exercise.name === 'Plancha abdominal')
  expect(plank).toMatchObject({ measurement: 'DURATION', sets: [{ durationSeconds: 30, minReps: null, maxReps: null }] })
  expect(plan.days[0]?.exercises[0]).toMatchObject({ measurement: 'REPS', sets: [{ durationSeconds: null, minReps: 8 }] })
})
