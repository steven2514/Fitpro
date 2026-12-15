export const weekdayNames = ['Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo'] as const
export const methods = { HEAVY_DUTY: 'Heavy Duty', HYPERTROPHY: 'Hipertrofia', STRENGTH: 'Fuerza', CUSTOM: 'Personalizado' } as const
export const dayTypes = { TRAINING: 'Entrenamiento', RECOVERY: 'Recuperación', REST: 'Descanso' } as const

export type Measurement = 'REPS' | 'DURATION'
export type Series = {
  type: 'WARMUP' | 'WORKING'; minReps: number | null; maxReps: number | null; durationSeconds: number | null; loadKg: number | null;
  restSeconds: number; rir: number | null; rpe: number | null
}
export type Exercise = { id?: string; catalogId?: number | null; name: string; notes: string; measurement: Measurement; sets: Series[] }
export type Day = { title: string; type: keyof typeof dayTypes; exercises: Exercise[] }
export type Plan = { name: string; method: keyof typeof methods; days: Day[]; revision?: number }
export type PersonalRoutine = Plan & { id: number; revision: number }
export type PersonalSummary = Pick<PersonalRoutine, 'id' | 'name' | 'method' | 'revision'>

export function newSeries(type: Series['type'] = 'WORKING', measurement: Measurement = 'REPS'): Series {
  return { type, ...setTarget(measurement), loadKg: null, restSeconds: 90, rir: null, rpe: null }
}

export function setTarget(measurement: Measurement) {
  return measurement === 'DURATION'
    ? { minReps: null, maxReps: null, durationSeconds: 30 }
    : { minReps: 8, maxReps: 12, durationSeconds: null }
}

export function newExercise(name: string, catalogId?: number, measurement: Measurement = 'REPS'): Exercise {
  return { name, catalogId, notes: '', measurement, sets: [newSeries('WORKING', measurement)] }
}
export function blankPlan(): Plan {
  return { name: '', method: 'CUSTOM', days: weekdayNames.map(() => ({ title: 'Descanso', type: 'REST', exercises: [] })) }
}
export function torsoPierna(): Plan {
  function training(title: string, ...names: string[]): Day {
    return { title, type: 'TRAINING', exercises: names.map(name => newExercise(name, undefined, name === 'Plancha abdominal' ? 'DURATION' : 'REPS')) }
  }
  return {
    name: 'Torso-Pierna', method: 'HYPERTROPHY', days: [
      training('Torso A', 'Press inclinado con mancuernas', 'Remo con barra', 'Jalón al pecho', 'Elevaciones laterales', 'Tríceps en polea', 'Curl bayesiano'),
      training('Pierna A', 'Prensa', 'Peso muerto rumano', 'Extensión de cuádriceps', 'Curl femoral', 'Gemelos', 'Plancha abdominal'),
      { title: 'Recuperación', type: 'RECOVERY', exercises: [] },
      training('Torso B', 'Press plano con mancuernas', 'Remo sentado', 'Press de hombros', 'Face pull', 'Curl predicador', 'Tríceps con cuerda', 'Curl inverso'),
      training('Pierna B', 'Hip thrust', 'Prensa', 'Curl femoral', 'Extensión de cuádriceps', 'Gemelos', 'Pallof Press'),
      { title: 'Descanso', type: 'REST', exercises: [] },
      { title: 'Descanso', type: 'REST', exercises: [] },
    ],
  }
}
export function moveExercise(exercises: Exercise[], index: number, offset: -1 | 1) {
  const next = [...exercises]
  const target = index + offset
  if (index < 0 || index >= next.length || target < 0 || target >= next.length) return next
  const exercise = next[index]!
  next[index] = next[target]!
  next[target] = exercise
  return next
}
