// Un compañero simulado: entra en la montería del código dado, espera a que empiece y manda su
// posición N veces cada 5 s; con AVISO=<tipo> manda además ese aviso al acabar. Añade su usuario a
// bots.json para borrarlo después.
//   node bot.mjs <código> <nombre> [vueltas]
import { createClient } from '@supabase/supabase-js'
import { appendFileSync } from 'node:fs'
const [codigo, nombre, vueltas = 8] = process.argv.slice(2)
const sb = createClient('https://dsspbupsjjnubznmonrn.supabase.co', 'sb_publishable_W1i4fTKQCtBUtM-epE9N4g_tMnXPNd4',
  { auth: { persistSession: false, autoRefreshToken: false } })
const { data: s, error } = await sb.auth.signInAnonymously(); if (error) throw error
appendFileSync(new URL('./bots.json', import.meta.url), s.user.id + '\n')
const { data: k, error: e1 } = await sb.rpc('unirse', { codigo, mi_nombre: nombre }); if (e1) throw e1
console.log(`${nombre} ha entrado en ${k.nombre}`)
for (let i = 0; i < 300; i++) {
  const { data } = await sb.from('monterias').select('estado').eq('id', k.id).single()
  if (data.estado === 'en_curso') break
  await new Promise(r => setTimeout(r, 2000))
}
for (let i = 0; i < Number(vueltas); i++) {
  const { error: e } = await sb.rpc('enviar_posicion', { monteria: k.id, lat: 39.201 + i * 0.0002, lon: -4.098, precision_m: 5 })
  if (e) console.log('enviar:', e.message)
  await new Promise(r => setTimeout(r, 5000))
}
if (process.env.AVISO) {
  const { data: p } = await sb.from('participantes').select('id').eq('usuario_id', s.user.id).eq('monteria_id', k.id).single()
  const { error: e2 } = await sb.from('mensajes').insert({ monteria_id: k.id, participante_id: p.id, aviso: process.env.AVISO, lat: 39.2015, lon: -4.098 })
  console.log(e2 ? 'aviso: ' + e2.message : 'aviso enviado')
}
console.log('bot terminado'); process.exit(0)
