import { Route, Routes } from 'react-router'
import type { Gym } from '../../api/auth'
import { ClassRecord } from './detail'
import { ClassForm } from './form'
import { Schedule } from './schedule'
import { managesClasses } from './shared'

function Denied() { return <p className="notice" role="alert">Tu rol no permite gestionar clases.</p> }

export function Classes({ gym }: { gym: Gym }) {
  const management = managesClasses(gym)
  return <Routes>
    <Route index element={<Schedule gym={gym} />} />
    <Route path="nueva" element={management ? <ClassForm gym={gym} /> : <Denied />} />
    <Route path=":id" element={<ClassRecord gym={gym} />} />
    <Route path=":id/editar" element={management ? <ClassRecord gym={gym} edit /> : <Denied />} />
    <Route path="*" element={<p className="notice" role="alert">Clase no disponible.</p>} />
  </Routes>
}
