// Prueba de punta a punta del tiempo real contra el proyecto de Supabase, con clientes anónimos
// como los de la app: quién puede escuchar qué canal de posiciones, quién recibe qué posiciones
// y que los avisos llegan a todos los de la montería y a nadie más; y el canal
// de una armada (chat y posición de su postor), sólo a los de esa armada. Lo lanza ../probar-directo.sh,
// que después borra lo creado (las monterías y los usuarios anónimos de la prueba).
import { createClient } from '@supabase/supabase-js'

const URL = 'https://dsspbupsjjnubznmonrn.supabase.co'
const KEY = 'sb_publishable_W1i4fTKQCtBUtM-epE9N4g_tMnXPNd4'
const ROLES = ['organizador', 'postor', 'cazador', 'perrero', 'ojeador']
const QUIEN = { org: 'organizador', pos: 'postor', caz1: 'cazador', caz2: 'cazador', per: 'perrero', oje: 'ojeador' }
// La tabla de serie: rol que ve -> roles vistos.
const VE = {
  organizador: ROLES, postor: ROLES, cazador: ['cazador'],
  perrero: ['cazador', 'perrero', 'ojeador'], ojeador: ['cazador', 'perrero', 'ojeador'],
}
const espera = ms => new Promise(r => setTimeout(r, ms))
let fallos = 0
const ok = (cond, que) => { console.log(`${cond ? 'ok' : 'FALLO'}: ${que}`); if (!cond) fallos++ }
const creado = { usuarios: [], monterias: [] }

// Cuenta los bytes que llegan por el WebSocket de cada cliente (lo que pagaría un móvil en 2G).
function contador(c) {
  return class extends WebSocket {
    constructor(...a) {
      super(...a)
      this.addEventListener('message', e => {
        c.bytes += typeof e.data === 'string' ? Buffer.byteLength(e.data) : (e.data.byteLength ?? e.data.size ?? 0)
      })
    }
  }
}

async function cliente(nombre) {
  const c = { nombre, recibidas: new Set(), avisos: 0, bytes: 0 }
  const sb = createClient(URL, KEY, { auth: { persistSession: false, autoRefreshToken: false },
                                      realtime: { transport: contador(c) } })
  c.sb = sb
  const { data, error } = await sb.auth.signInAnonymously()
  if (error) throw error
  creado.usuarios.push(data.user.id)
  await sb.realtime.setAuth(data.session.access_token)
  return c
}

async function suscribir(c, tema, evento, alRecibir) {
  const canal = c.sb.channel(tema, { config: { private: true } })
  canal.on('broadcast', { event: evento }, m => alRecibir(m.payload))
  const estado = await new Promise(r => canal.subscribe((s, err) => {
    if (s === 'SUBSCRIBED' || s === 'CHANNEL_ERROR' || s === 'TIMED_OUT') r(s)
  }))
  return estado
}

try {
  const todos = {}
  for (const n of [...Object.keys(QUIEN), 'ajeno']) todos[n] = await cliente(n)

  const { data: k, error: e1 } = await todos.org.sb.rpc('crear_monteria', { nombre: 'Prueba directo', mi_nombre: 'Org' })
  if (e1) throw e1
  creado.monterias.push(k.id)
  for (const n of ['pos', 'caz1', 'caz2', 'per', 'oje']) {
    const { error } = await todos[n].sb.rpc('unirse', { codigo: k.codigo, mi_nombre: n })
    if (error) throw error
  }
  const { data: parts } = await todos.org.sb.from('participantes').select('id,nombre,n')
  const id = Object.fromEntries(parts.map(p => [p.nombre, p.id]))
  for (const [n, rol] of [['pos', 'postor'], ['per', 'perrero'], ['oje', 'ojeador']]) {
    const { error } = await todos.org.sb.rpc('asignar_rol', { participante: id[n], rol })
    if (error) throw error
  }
  const nombreDe = Object.fromEntries(parts.map(p => [p.n, p.nombre === 'Org' ? 'org' : p.nombre]))

  // Una armada con pos de postor y un puesto para caz1 (caz2 queda fuera de ella).
  const { data: ar, error: e5 } = await todos.org.sb.from('armadas')
    .insert({ monteria_id: k.id, nombre: 'Armada A' }).select('id,n').single()
  if (e5) throw e5
  for (const [f, a] of [['nombrar_postor', { armada: ar.id, participante: id.pos }]]) {
    const { error } = await todos.org.sb.rpc(f, a); if (error) throw error
  }
  const { data: puesto, error: e6 } = await todos.org.sb.from('marcas')
    .insert({ monteria_id: k.id, tipo: 'puesto', numero: 1, armada_id: ar.id,
              geometria: { type: 'Point', coordinates: [-4.1, 39.2] } }).select('id').single()
  if (e6) throw e6
  { const { error } = await todos.org.sb.rpc('asignar_puesto', { participante: id.caz1, puesto: puesto.id })
    if (error) throw error }

  // Cada uno intenta escuchar los cinco canales; Realtime sólo debe dejarle los de su fila.
  for (const [n, c] of Object.entries(todos)) {
    const rol = QUIEN[n]
    for (const r of ROLES) {
      const estado = await suscribir(c, `p:${k.codigo}:${r}`, 'pos', p => c.recibidas.add(nombreDe[p.n]))
      const debe = rol ? VE[rol].includes(r) : false
      ok((estado === 'SUBSCRIBED') === debe, `${n} ${debe ? 'escucha' : 'no puede escuchar'} el canal de ${r} (${estado})`)
    }
    const general = await suscribir(c, `c:${k.codigo}`, 's', m => { if (m.av === 'ayuda') c.avisos++ })
    ok((general === 'SUBSCRIBED') === !!rol, `${n} ${rol ? 'escucha' : 'no puede escuchar'} el canal de la montería (${general})`)
    // Canal de la armada: chat (s) y posición de su postor (pos).
    c.armada = { mensajes: 0, postor: 0 }
    const canal = c.sb.channel(`a:${k.codigo}:${ar.n}`, { config: { private: true } })
    canal.on('broadcast', { event: 's' }, () => c.armada.mensajes++)
    canal.on('broadcast', { event: 'pos' }, m => { if (nombreDe[m.payload.n] === 'pos') c.armada.postor++ })
    const estadoA = await new Promise(r => canal.subscribe(s => {
      if (s === 'SUBSCRIBED' || s === 'CHANNEL_ERROR' || s === 'TIMED_OUT') r(s)
    }))
    const debeA = ['org', 'pos', 'caz1'].includes(n)
    ok((estadoA === 'SUBSCRIBED') === debeA, `${n} ${debeA ? 'escucha' : 'no puede escuchar'} la armada (${estadoA})`)
  }
  await espera(2000)

  const { error: e2 } = await todos.org.sb.rpc('cambiar_estado', { monteria: k.id, estado: 'en_curso' })
  if (e2) throw e2
  for (const n of Object.keys(QUIEN)) {
    const { error } = await todos[n].sb.rpc('enviar_posicion', { monteria: k.id, lat: 39.2, lon: -4.1, precision_m: 5 })
    if (error) throw error
  }
  const { error: e3 } = await todos.caz1.sb.from('mensajes')
    .insert({ monteria_id: k.id, participante_id: id.caz1, aviso: 'ayuda', lat: 39.2, lon: -4.1 })
  ok(!e3, `un cazador manda «necesito ayuda» ${e3?.message ?? ''}`)
  const { error: e7 } = await todos.pos.sb.from('mensajes')
    .insert({ monteria_id: k.id, armada_id: ar.id, participante_id: id.pos, aviso: 'colocada' })
  ok(!e7, `el postor avisa a su armada «armada colocada» ${e7?.message ?? ''}`)
  const { error: e4 } = await todos.ajeno.sb.rpc('enviar_posicion', { monteria: k.id, lat: 1, lon: 1 })
  ok(!!e4, 'el ajeno no puede mandar posiciones a la montería')
  await espera(4000)

  for (const [n, c] of Object.entries(todos)) {
    const rol = QUIEN[n]
    const esperadas = Object.entries(QUIEN).filter(([, r]) => rol && VE[rol].includes(r)).map(([m]) => m).sort()
    const recibidas = [...c.recibidas].sort()
    ok(JSON.stringify(recibidas) === JSON.stringify(esperadas),
       `${n} recibe las posiciones de [${recibidas}] (esperadas [${esperadas}])`)
    const debeAviso = n !== 'ajeno'
    ok((c.avisos > 0) === debeAviso, `${n} ${debeAviso ? 'recibe' : 'no recibe'} el aviso`)
    const debeA = ['org', 'pos', 'caz1'].includes(n)
    ok((c.armada.mensajes > 0) === debeA && (c.armada.postor > 0) === debeA,
       `${n} ${debeA ? 'recibe' : 'no recibe'} el chat y al postor de la armada (${c.armada.mensajes}/${c.armada.postor})`)
  }

  for (const [n, c] of Object.entries(todos)) console.log(`bytes recibidos por ${n}: ${c.bytes}`)
  // Diez minutos de un cazador en su puesto: cuánto cuesta lo que llega estando quieto.
  const antes = todos.caz1.bytes
  for (let i = 0; i < 3; i++) {
    await todos.caz2.sb.rpc('enviar_posicion', { monteria: k.id, lat: 39.2 + i / 1e4, lon: -4.1, precision_m: 5 })
  }
  await espera(3000)
  console.log(`tres posiciones de otro cazador le cuestan a caz1: ${todos.caz1.bytes - antes} bytes`)
  await todos.org.sb.rpc('cambiar_estado', { monteria: k.id, estado: 'terminada' })
  for (const c of Object.values(todos)) await c.sb.removeAllChannels()
} catch (e) {
  console.log('FALLO: error inesperado', e)
  fallos++
}
console.log(`CREADO ${JSON.stringify(creado)}`)
console.log(fallos ? `${fallos} FALLOS` : 'TODAS LAS PRUEBAS PASAN')
process.exit(fallos ? 1 : 0)
