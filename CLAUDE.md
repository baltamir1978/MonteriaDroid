# MonteriaDroid — contexto del repositorio

**Montería**: app para monterías y batidas con los amigos, al estilo de WeHunt. El organizador
prepara el cazadero (lindes, puestos, punto de reunión) y crea la cacería; los demás entran con un
QR o un código de 6 letras. Durante la cacería cada uno ve en el mapa a quien le toca ver, sabe
cuál es su puesto y hay chat con avisos rápidos. Lo común a las apps de Android (firma,
`versionCode`, distribución) está en el `CLAUDE.md` de la carpeta de proyectos.

Empezada el 15-dic-2026. Android primero; después, iPhone con la misma base de datos.
Repositorio público `github.com/baltamir1978/MonteriaDroid` (lo decidió Bruno el 15-dic-2026).

## Estado

- **Base de datos hecha y probada** (15-dic-2026): migraciones `20261215100000_esquema`,
  `20261215120000_red_lenta` y `20261215140000_latido_y_sos` aplicadas en Supabase. Pruebas: `Tools/probar-bd.sh` (86
  comprobaciones de permisos, en una transacción que se deshace) y `Tools/probar-directo.sh`
  (siete clientes anónimos reales contra Realtime; borra lo que crea). Las dos pasan.
- **App: sin empezar.** El diseño está abajo.

## Backend: Supabase

- Proyecto `dsspbupsjjnubznmonrn` (`eu-west-1`, Irlanda), plan gratuito. La URL y la llave
  publicable (`sb_publishable_…`) van en la app: son públicas por diseño, lo que protege son las
  reglas (RLS).
- **Secretos** (token de gestión `sbp_…` y contraseña de la base de datos) en
  `~/.config/monteria/supabase.env` de plex (`600`), **nunca en el repositorio**.
- Inicio de sesión **anónimo** (activado en el panel): cada móvil es un usuario sin correo.
- Realtime con **sólo canales privados** (`private_only`, puesto por la API de gestión).
- CLI de Supabase en `~/.local/bin/supabase` (3.6.0). Subir migraciones:
  `set -a; . ~/.config/monteria/supabase.env; set +a; supabase db push --remote --yes -p "$SUPABASE_DB_PASSWORD"`.
  Antes, `Tools/probar-bd.sh` (prueba las migraciones que aún no están aplicadas).
- El plan gratuito **pausa el proyecto tras una semana sin uso**: `.github/workflows/latido.yml`
  llama a `latido()` (lo único que se puede llamar sin sesión) los lunes y jueves. GitHub desactiva
  las tareas programadas tras 60 días sin commits: si llega el correo, reactivarla en Actions.

### Modelo

- Tablas: `cacerias`, `participantes` (rol, puesto y número corto `n`), `visibilidad` (quién ve a
  quién en esa cacería), `marcas` (puestos, lindes, reunión; geometría GeoJSON), `mensajes`
  (texto o aviso, con posición opcional), `rastro` (un punto por minuto y persona).
- Catálogos ampliables sin tocar la app: `roles` (organizador, postor, cazador, perrero, ojeador;
  `edita_cazadero`), `tipos_aviso` (abatida, herida, perro suelto, necesito ayuda, fin de batida;
  `urgente`), `visibilidad_defecto`. Cada organizador puede guardar su tabla
  (`visibilidad_usuario`) y sus cacerías nuevas nacen con ella.
- La app **sólo lee** tablas (RLS) y escribe `marcas` (organizador y postores) y `mensajes` (los
  suyos). Todo lo demás, por funciones: `crear_caceria`, `unirse`, `asignar_rol`,
  `asignar_puesto`, `quitar_participante`, `cambiar_visibilidad`, `guardar_visibilidad_como_mia`,
  `cambiar_estado` (preparada → en_curso → terminada), `enviar_posicion`, `enviar_posiciones`,
  `estado`.
- Reglas que deciden Bruno (15-dic-2026): puestos y lindes los tocan **organizador y postores**;
  hacer o deshacer organizadores, sólo un organizador, y siempre queda uno. Visibilidad de serie:
  organizador y postores ven a todos; cazadores, a los cazadores; perreros y ojeadores, a
  cazadores, perreros y ojeadores. **Configurable** por cacería (sólo el organizador). Los avisos
  y el chat llegan a todos los de la cacería.
- Posiciones sólo con la cacería **en curso**. Las cacerías se borran solas 30 días después de
  terminar (`pg_cron`, `monteria-limpiar`, 3:17 cada noche).

## Diseño para 2G (lo pidió Bruno el 15-dic-2026)

En el monte puede haber sólo GPRS/EDGE: 20-200 kbit/s, medio segundo o más de latencia y cortes.

**Lo que ya hace la base de datos:**
- Nada de `postgres_changes` (~600 bytes por cambio). Los cambios los emite la base de datos,
  compactos, por **un canal privado por cacería**, `c:<código>`: eventos `k` (cacería), `p`
  (participante), `v` (visibilidad, la tabla entera), `m` (marca), `s` (mensaje). Borrados:
  `{"id", "x":1}`.
- Posiciones en `p:<código>:<rol>`, con el código (6 letras) y no el UUID, porque el tema viaja en
  cada mensaje. Carga: `{"n":3,"a":39.20001,"o":-4.10002,"e":5,"t":1765800000}` (número corto, 5
  decimales ≈ 1 m, error en m, segundos Unix). **≈ 250 bytes por posición recibida** con el sobre
  de Realtime (medido con `probar-directo`).
- Quién puede escuchar cada canal lo decide la tabla de visibilidad en el servidor; la app no
  elige el canal en el que emite (`enviar_posicion` usa el rol de quien llama), así que no puede
  hacerse pasar por otro rol ni necesita poder escuchar su propio canal.
- `enviar_posiciones(caceria, [[lat,lon,error,t],...])`: lo que se quedó sin mandar, de una vez;
  sólo el último punto va al directo y todos al rastro.
- `estado(caceria, desde_mensaje, desde)`: al entrar o reconectar, **una sola llamada** con lo
  cambiado (participantes, visibilidad y marcas enteros; mensajes y rastro visible, sólo lo nuevo).
  Una cacería de 6 personas: 1,6 KB.

**Lo que tiene que hacer la app:**
- **Mapas sin conexión obligatorios**: el cazadero se descarga antes de salir (wifi). Por 2G no
  se pide ni una tesela; si falta, se avisa al preparar la cacería.
- **Envío adaptativo**: parado (un cazador en su puesto), sólo si se mueve más de ~20 m o cada
  2 min como latido; en movimiento (perreros, ojeadores), cada ~15 s. Un puesto casi no gasta.
- **Cola en el móvil**: sin cobertura se guarda todo y al volver se manda con `enviar_posiciones`
  y los mensajes pendientes en orden.
- **Una sola conexión**: un WebSocket con sólo los canales que la visibilidad le deja (unirse a
  uno prohibido gasta un rechazo), latido de 30 s; HTTP/2 persistente para las llamadas (las
  cabeceras repetidas, con el JWT, se comprimen).
- Al reconectar, `estado` con el último mensaje y la última hora conocidos, nunca recargarlo todo.
- Nada de fotos ni voz en la 0.1; los avisos son un identificador corto.
- En pantalla, la antigüedad de cada posición («hace 3 min») y el estado de la red.
- **«Necesito ayuda» por SMS sin datos** (Bruno lo quiso el 15-dic-2026): el organizador pone,
  si quiere, un teléfono de SOS (`cambiar_telefono_sos`; viaja en `estado` y en el evento `k`). La
  app lo guarda al entrar, con datos. Si el aviso no sale por la red en unos segundos, ofrece
  mandarlo por SMS con las coordenadas (y la hora del fix) abriendo la app de mensajes con el texto
  hecho (`ACTION_SENDTO` `smsto:`: sin el permiso `SEND_SMS`, que Play pone muy difícil). El SMS
  pasa con cobertura de voz aunque no haya datos. Recordar en la misma pantalla el 112.

Cálculo (20 personas, cacería de 5 h): el organizador, que ve a todos, ~7 KB/min (~1 kbit/s),
unos 2 MB; un cazador, ~2 KB/min, menos de 1 MB. Cabe de sobra en GPRS.

## Pendiente de decidir

- Aviso de proximidad: que al cazador le avise el móvil si un perrero u ojeador se acerca a su
  puesto sin enseñarle dónde está (hace falta calcularlo en el servidor).
