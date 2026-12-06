import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Gym } from '../../api/auth'
import { ProfilePicker, type Choice } from '../classes/shared'
import { ActionConfirm } from '../subscriptions/shared'
import { Pager, ProfileProblem } from '../../shared/profiles'
import { deleteFood, foodList, key, saveFood, type Food, type FoodFields } from './api'

const nutrientInputs = [
  ['calorias', 'Calorías (kcal)', 10000, 1], ['proteinasGramos', 'Proteínas (g)', 1000, 0.01],
  ['carbohidratosGramos', 'Carbohidratos (g)', 1000, 0.01], ['grasasGramos', 'Grasas (g)', 1000, 0.01],
] as const

function FoodEditor({ gym, client, row, close }: { gym: Gym; client: number; row?: Food; close: (saved?: boolean) => void }) {
  const query = useQueryClient()
  const [invalid, setInvalid] = useState(false)
  const save = useMutation({
    gcTime: 0,
    mutationFn: (data: FoodFields) => saveFood(gym.slug, client, data, row?.id),
    onSuccess: async () => { await query.invalidateQueries({ queryKey: [...key(gym.slug), 'nutrition'] }); close(true) },
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const read = (field: string) => String(form.get(field) ?? '').trim()
    const tipoComida = read('tipo')
    const valid = !!tipoComida && nutrientInputs.every(([field, , max, step]) => {
      const value = read(field)
      return (step === 1 ? /^\d+$/ : /^\d+(\.\d{1,2})?$/).test(value) && Number(value) <= max
    })
    setInvalid(!valid)
    if (valid) save.mutate({ tipoComida, descripcion: read('descripcion') || null,
      calorias: Number(read('calorias')), proteinasGramos: Number(read('proteinasGramos')),
      carbohidratosGramos: Number(read('carbohidratosGramos')), grasasGramos: Number(read('grasasGramos')) })
  }
  return <section className="class-panel">
    <h2>{row ? 'Editar recomendación' : 'Registrar recomendación'}</h2>
    <form className="client-form class-form" onSubmit={submit}>
      <fieldset disabled={save.isPending}>
        <div><label htmlFor="food-type">Comida</label><input name="tipo" id="food-type" required maxLength={50} defaultValue={row?.tipoComida} /></div>
        <div className="billing-pair">{nutrientInputs.map(([field, label, max, step]) => <div key={field}>
          <label htmlFor={field}>{label}</label><input id={field} name={field} type="number" min={0} max={max} step={step} defaultValue={row?.[field]} required />
        </div>)}</div>
        <div><label htmlFor="food-description">Recomendaciones y objetivos nutricionales</label>
          <textarea name="descripcion" id="food-description" maxLength={4000} defaultValue={row?.descripcion ?? ''} rows={4} /></div>
      </fieldset>
      {invalid && <p className="notice" role="alert">Revisa la comida, las calorías y los macronutrientes.</p>}
      {save.isError && <ProfileProblem error={save.error} gym={gym} fallback="No pudimos guardar la recomendación." />}
      <div className="client-actions"><button className="primary" disabled={save.isPending}>Guardar recomendación</button>
        <button className="secondary" type="button" disabled={save.isPending} onClick={() => close()}>Volver</button></div>
    </form>
  </section>
}

function FoodRecords({ gym, scope }: { gym: Gym; scope?: Choice }) {
  const [page, setPage] = useState(0)
  const [editor, setEditor] = useState<Food | 'new'>()
  const [confirm, setConfirm] = useState<Food>()
  const [saved, setSaved] = useState(false)
  const query = useQueryClient()
  const list = useQuery({ queryKey: [...key(gym.slug), 'nutrition', scope?.id, page], gcTime: 0,
    queryFn: ({ signal }) => foodList(gym.slug, page, signal, scope?.id) })
  const removal = useMutation({
    gcTime: 0,
    mutationFn: (id: number) => deleteFood(gym.slug, id),
    onSuccess: async () => { setConfirm(undefined); setPage(0); await query.invalidateQueries({ queryKey: [...key(gym.slug), 'nutrition'] }) },
  })
  return <section>
    {scope && <div className="client-title"><h2>{scope.label}</h2>
      {!editor && <button className="primary" onClick={() => { setSaved(false); removal.reset(); setEditor('new') }}>Registrar recomendación</button>}</div>}
    {saved && <p role="status" className="success-state">Recomendación guardada.</p>}
    {removal.isSuccess && <p role="status" className="success-state">Recomendación eliminada.</p>}
    {editor && scope && <FoodEditor key={editor === 'new' ? 'new' : editor.id} gym={gym} client={scope.id}
      row={editor === 'new' ? undefined : editor} close={ok => { setSaved(!!ok); setEditor(undefined) }} />}
    {list.isPending && <p role="status">Cargando recomendaciones…</p>}
    {list.isError && <><ProfileProblem error={list.error} gym={gym} fallback="No pudimos cargar las recomendaciones." />
      <button className="secondary" onClick={() => void list.refetch()}>Reintentar</button></>}
    {list.isSuccess && <>
      {list.data.items.length ? <ul className="routine-exercises">{list.data.items.map(row => <li className="class-panel" key={row.id}>
        <h3>{row.tipoComida}</h3>
        <dl className="client-facts">{nutrientInputs.map(([field, label]) => <div key={field}><dt>{label}</dt><dd>{row[field]}</dd></div>)}</dl>
        {row.descripcion && <p className="plan-benefits">{row.descripcion}</p>}
        {scope && <div className="client-actions">
          <button className="secondary" onClick={() => { setSaved(false); removal.reset(); setEditor(row) }}>Editar recomendación</button>
          <button className="secondary danger-action" onClick={() => { setSaved(false); removal.reset(); setConfirm(row) }}>Eliminar recomendación</button>
        </div>}
      </li>)}</ul> : <p className="empty-state">No hay recomendaciones en esta página.</p>}
      <Pager {...list.data} change={setPage} />
    </>}
    {confirm && <ActionConfirm title="¿Eliminar recomendación?" description="Se eliminará la recomendación de este socio."
      pending={removal.isPending} cancel={() => setConfirm(undefined)} confirm={() => removal.mutate(confirm.id)} />}
    {removal.isError && <ProfileProblem error={removal.error} gym={gym} fallback="No pudimos eliminar la recomendación." />}
  </section>
}

export function Nutrition({ gym }: { gym: Gym }) {
  const [selected, setSelected] = useState<Choice | null>(null)
  if (gym.role === 'TRAINER') return <p className="notice" role="alert">Tu rol no permite consultar recomendaciones nutricionales.</p>
  return <section><h1>{gym.role === 'MEMBER' ? 'Mi alimentación' : 'Nutrición'}</h1>
    {gym.role === 'MEMBER' ? <FoodRecords gym={gym} /> : <>
      <ProfilePicker gym={gym} kind="client" selected={selected} onChange={setSelected} legend="Socio del plan nutricional" includeInactive />
      {selected ? <FoodRecords key={selected.id} gym={gym} scope={selected} /> : <p className="empty-state">Selecciona un socio para abrir su plan nutricional.</p>}
    </>}
  </section>
}
