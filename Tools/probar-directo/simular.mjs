// Simula una montería para probar la app en el emulador: un organizador, un postor y un perrero
// (clientes anónimos), con una armada de dos puestos cerca de (39.2, -4.1). La app entra con el
// código y es cazadora: debe ver a los cazadores y al postor de su armada, pero no al perrero.
//
//   node simular.mjs preparar          → crea la montería y escribe su código y su estado en simulacion.json
//   node simular.mjs empezar           → la empieza y mueve al postor y al perrero cada 5 s (Ctrl+C para)
//   node simular.mjs mirar             → lo que el organizador sabe de la app (rol, puesto, posición)
//   node simular.mjs limpiar           → borra la montería y los usuarios (lo hace probar-directo.sh limpiar)
import { createClient } from '@supabase/supabase-js'
import { readFileSync, writeFileSync } from 'node:fs'

const URL = 'https://dsspbupsjjnubznmonrn.supabase.co'
const KEY = 'sb_publishable_W1i4fTKQCtBUtM-epE9N4g_tMnXPNd4'
const FICHERO = new globalThis.URL('./simulacion.json', import.meta.url)
const espera = ms => new Promise(r => setTimeout(r, ms))

async function cliente(sesion) {
  const sb = createClient(URL, KEY, { auth: { persistSession: false, autoRefreshToken: false } })
  if (sesion) await sb.auth.setSession(sesion)
  else { const { error } = await sb.auth.signInAnonymously(); if (error) throw error }
  const { data } = await sb.auth.getSession()
  return { sb, sesion: data.session }
}
const rpc = async (c, f, a) => { const { data, error } = await c.sb.rpc(f, a); if (error) throw new Error(`${f}: ${error.message}`); return data }

const orden = process.argv[2]
if (orden === 'preparar') {
  const org = await cliente(), pos = await cliente(), per = await cliente()
  const k = await rpc(org, 'crear_monteria', { nombre: 'Prueba en el emulador', mi_nombre: 'Organizador' })
  await rpc(pos, 'unirse', { codigo: k.codigo, mi_nombre: 'Postor Juan' })
  await rpc(per, 'unirse', { codigo: k.codigo, mi_nombre: 'Perrero Luis' })
  const { data: parts } = await org.sb.from('participantes').select('id,nombre')
  const id = Object.fromEntries(parts.map(p => [p.nombre, p.id]))
  await rpc(org, 'asignar_rol', { participante: id['Postor Juan'], rol: 'postor' })
  await rpc(org, 'asignar_rol', { participante: id['Perrero Luis'], rol: 'perrero' })
  const { data: ar, error } = await org.sb.from('armadas').insert({ monteria_id: k.id, nombre: 'Armada del Collado' }).select('id').single()
  if (error) throw error
  await rpc(org, 'nombrar_postor', { armada: ar.id, participante: id['Postor Juan'] })
  for (const [n, lon] of [[1, -4.100], [2, -4.096]]) {
    const { error: e } = await org.sb.from('marcas').insert({ monteria_id: k.id, tipo: 'puesto', numero: n, armada_id: ar.id,
      geometria: { type: 'Point', coordinates: [lon, 39.200] } })
    if (e) throw e
  }
  await org.sb.from('marcas').insert({ monteria_id: k.id, tipo: 'linde',
    geometria: { type: 'LineString', coordinates: [[-4.105, 39.195], [-4.090, 39.195], [-4.090, 39.208], [-4.105, 39.208], [-4.105, 39.195]] } })
  writeFileSync(FICHERO, JSON.stringify({ id: k.id, codigo: k.codigo, org: org.sesion, pos: pos.sesion, per: per.sesion,
    usuarios: [org.sesion.user.id, pos.sesion.user.id, per.sesion.user.id] }, null, 1))
  console.log(`CODIGO ${k.codigo}`)
  process.exit(0)
}

const s = JSON.parse(readFileSync(FICHERO))
if (orden === 'colocar') {
  // Pone a la app (el cazador que haya entrado) en el puesto 1 y empieza la montería.
  const org = await cliente(s.org)
  const { data: parts } = await org.sb.from('participantes').select('id,nombre,rol')
  const app = parts.find(p => p.rol === 'cazador')
  if (!app) { console.log('la app aún no ha entrado'); process.exit(1) }
  const { data: p1 } = await org.sb.from('marcas').select('id').eq('numero', 1).single()
  await rpc(org, 'asignar_puesto', { participante: app.id, puesto: p1.id })
  await rpc(org, 'cambiar_estado', { monteria: s.id, estado: 'en_curso' })
  console.log(`colocado ${app.nombre} en el puesto 1 y montería en curso`)
  process.exit(0)
}
if (orden === 'papeleta') {
  // Abre el sorteo con papeleta (la app, cazadora sin puesto, debe poder sacar el suyo).
  const org = await cliente(s.org)
  await rpc(org, 'preparar_sorteo', { monteria: s.id, modo: 'papeleta', abierto: true })
  console.log('sorteo con papeleta abierto')
  process.exit(0)
}
if (orden === 'empezar') {
  const org = await cliente(s.org)
  await rpc(org, 'cambiar_estado', { monteria: s.id, estado: 'en_curso' })
  console.log('en curso')
  process.exit(0)
}
if (orden === 'armada') {
  // El postor escribe en el chat de su armada.
  const pos = await cliente(s.pos)
  const { data: ar } = await pos.sb.from('armadas').select('id').single()
  const { data: p } = await pos.sb.from('participantes').select('id').eq('nombre', 'Postor Juan').single()
  const { error } = await pos.sb.from('mensajes').insert({ monteria_id: s.id, armada_id: ar.id, participante_id: p.id, aviso: 'tirar' })
  console.log(error ? error.message : 'el postor avisa a su armada: se puede tirar')
  process.exit(0)
}
if (orden === 'mover') {
  // El postor y el perrero se mueven por la mancha durante N vueltas de 5 s.
  const pos = await cliente(s.pos), per = await cliente(s.per)
  const vueltas = Number(process.argv[3] ?? 12)
  for (let i = 0; i < vueltas; i++) {
    await rpc(pos, 'enviar_posicion', { monteria: s.id, lat: 39.199 + i * 0.0002, lon: -4.099, precision_m: 6 })
    await rpc(per, 'enviar_posicion', { monteria: s.id, lat: 39.205, lon: -4.102 + i * 0.0003, precision_m: 8 })
    await espera(5000)
  }
  console.log('movidos')
  process.exit(0)
}
if (orden === 'mirar') {
  const org = await cliente(s.org)
  const e = await rpc(org, 'estado', { monteria: s.id, desde_mensaje: 0 })
  console.log(JSON.stringify({ estado: e.k.e, participantes: e.p, rastro: e.ra }, null, 1))
  process.exit(0)
}
console.log('orden: preparar | colocar | papeleta | empezar | armada | mover [vueltas] | mirar')
