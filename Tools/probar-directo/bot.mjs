// Un compañero simulado: entra en la montería del código dado, espera a que empiece y manda su
// posición N veces cada 5 s. Escribe su usuario en bot.json para borrarlo después.
//   node bot.mjs <código> <nombre> [vueltas]
import { createClient } from '@supabase/supabase-js'
import { writeFileSync } from 'node:fs'
const [codigo, nombre, vueltas = 8] = process.argv.slice(2)
const sb = createClient('https://dsspbupsjjnubznmonrn.supabase.co', 'sb_publishable_W1i4fTKQCtBUtM-epE9N4g_tMnXPNd4',
  { auth: { persistSession: false, autoRefreshToken: false } })
const { data: s, error } = await sb.auth.signInAnonymously(); if (error) throw error
writeFileSync(new URL('./bot.json', import.meta.url), JSON.stringify({ usuario: s.user.id }))
const { data: k, error: e1 } = await sb.rpc('unirse', { codigo, mi_nombre: nombre }); if (e1) throw e1
console.log(`${nombre} ha entrado en ${k.nombre}`)
for (let i = 0; i < 60; i++) {
  const { data } = await sb.from('monterias').select('estado').eq('id', k.id).single()
  if (data.estado === 'en_curso') break
  await new Promise(r => setTimeout(r, 2000))
}
for (let i = 0; i < Number(vueltas); i++) {
  const { error: e } = await sb.rpc('enviar_posicion', { monteria: k.id, lat: 39.201 + i * 0.0002, lon: -4.098, precision_m: 5 })
  if (e) console.log('enviar:', e.message)
  await new Promise(r => setTimeout(r, 5000))
}
console.log('bot terminado'); process.exit(0)
