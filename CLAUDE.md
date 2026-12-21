# MonteriaDroid — contexto del repositorio

**Montería**: app para monterías y batidas con los amigos, al estilo de WeHunt. El organizador
prepara la mancha (lindes, armadas, puestos, punto de reunión) y crea la montería; los demás
entran con un QR o un código de 6 letras. Se sortean los puestos, cada armada tiene sus postores y
su chat, y durante la montería cada uno ve en el mapa a quien le toca ver. Lo común a las apps de
Android (firma, `versionCode`, distribución) está en el `CLAUDE.md` de la carpeta de proyectos.

Empezada el 15-dic-2026. Android primero; después, iPhone con la misma base de datos.
Repositorio público `github.com/baltamir1978/MonteriaDroid` (lo decidió Bruno el 15-dic-2026).

**Vocabulario** (lo pidió Bruno): **«montería»**, nunca «cacería», en la app, en la base de datos
y en el código; **«armada»** para la línea de puestos; «mancha» para el terreno.

## Estado

**0.3.2 (21-dic-2026; sin probar en el móvil): cerrar la entrada.**
- **Cerrar la entrada** (migración `20261221100000_entrada`, aplicada el 21-dic-2026): `monterias.entrada_abierta`, `public.cambiar_entrada(monteria, abierta)` sólo para organizadores, y `unirse` da «código no válido» (el mismo error que un código que no existe) a quien no estaba ya dentro. Va en el estado y en el evento `k` como `ea`; la app lo enseña como un interruptor en la hoja de la montería y, cerrada, quita el botón de invitar.
- **Aviso de organizador único** en la hoja de la montería: si sólo hay uno y hay más gente, se le dice que nombre a otro en «Gente» (la base de datos ya lo permitía).
- **Límite de intentos en `unirse`: no se hace, a propósito.** Un `pg_sleep` retiene conexiones del pooler y una tabla de intentos no sirve porque la excepción deshace el apunte. Con 32⁶ códigos (mil millones) y la entrada cerrada, no hace falta.
- **Expulsados y Realtime**: la app deja los canales en cuanto llega su propio `p` con `x` (`canales()` queda vacío sin `yo`). Un cliente modificado podría seguir escuchando hasta que caduque su token, porque Realtime comprueba el permiso al entrar en el canal; sin comprobar en vivo.
- **Avisos urgentes por push: no se puede sin Play Services** (FCM) o un servidor propio de push; hoy llegan por Realtime con el servicio de compartir posición en marcha, y el SOS tiene el SMS de reserva.

**0.3.1 (20-dic-2026; sin probar en el móvil): arreglos de la revisión general del código.**
- **Compartir la posición sobrevive a que el sistema mate la app**: al rearrancar el servicio sin intent se recupera la montería guardada (`Prefs.abierta`) y se vuelve a abrir; antes se paraba y se dejaba de compartir sin avisar. Si Android no deja volver al primer plano con la ubicación, sale la notificación «Ya no se comparte tu posición». Y mientras el estado aún se está cargando (sin cobertura) el servicio no se para.
- **Cola de posiciones**: al vaciarla sólo se quitan las enviadas; un punto que entraba durante el envío se perdía.
- **Topes en la base de datos** (migración `20261220120000_limites`, aplicada el 20-dic-2026): geometría de una marca ≤ 100 kB, 2.000 marcas por montería y 20 monterías creadas por persona y día. Con la llave pública cualquiera podía llenar la base de datos.

- **Base de datos hecha y probada** (15-dic-2026). Una sola migración,
  `20261215200000_monteria`: el 15-dic-2026 se rehízo desde cero (sin datos reales) para pasar de
  «cacería» a «montería» y añadir armadas y sorteo; `supabase/reset-previo.sql` es lo que borró el
  esquema anterior (ya aplicado; se guarda por si hay que repetir la jugada). Pruebas:
  `Tools/probar-bd.sh` (134 comprobaciones de permisos, en una transacción que se deshace) y
  `Tools/probar-directo.sh` (siete clientes anónimos reales contra Realtime; borra lo que crea).
  Las dos pasan.
- **App 0.3.0** (15-dic-2026, `versionCode` 3): envío adaptativo (`core/Envio`: quieto, latido cada
  120 s; moviéndose, cada 20 m + el error y no antes de 10 s; un punto con más de 40 m de error no
  cuenta como movimiento), cola sin cobertura (`data/Salida`: mensajes y posiciones en ficheros, se
  reintentan al volver la red y cada 30 s; las posiciones van de una vez con `enviar_posiciones`,
  aclaradas a una cada 30 s y como mucho 1.500; los mensajes llevan `uid` y se insertan con
  «on conflict do nothing», migración `20261215230000_mensajes_sin_repetir`), «sin enviar» en el
  chat, la ayuda también se queda en la cola, la notificación dice cuándo salió la última posición y
  cuántas esperan, tabla de quién ve a quién (organizador) y datos gastados (`data/Datos`,
  `TrafficStats` desde que se empezó a compartir). Probado en el emulador: quieta 130 s → 2 envíos;
  en modo avión, 3 posiciones y un mensaje en cola, y al volver la red sale todo y el mensaje una
  sola vez; 17 KB en unos 5 min; cambiar una casilla de la visibilidad.
- **App 0.2.0** (15-dic-2026, `versionCode` 2). Encima de la 0.1.0 (crear/unirse, mapa en directo,
  envío cada 15 s en curso): preparar la mancha (mantener pulsado el mapa: puesto, reunión, linde
  punto a punto; tocar un puesto: número, armada, doblado, poner a alguien, mover, borrar), armadas
  con color y postores (hoja «Mancha»), gente (rol, puesto fijo o no, echar), sorteo de una vez o
  con papeleta («Sacar mi puesto»), chat general y de armada con avisos de un toque, notificaciones
  (canal «urgentes» con sonido de alarma), «Necesito ayuda» con SMS al teléfono de SOS si no sale en
  10 s y el 112, «tu puesto» con distancia y flecha, teléfono de SOS y salirse (hoja «Montería»),
  bajar el mapa de la mancha (regiones de MapLibre con los estilos publicados en `estilos/`) e
  icono nuevo (`Tools/generar_icono.py`: cuerna de venado con la diana de un puesto).
  Probada en el emulador (debug y release con R8) con compañeros simulados (`simular.mjs`,
  `bot.mjs`): organizadora (crear, puestos, reunión, linde, armada, postor, sorteo, empezar, aviso
  de otro como notificación, chat, ayuda enviada y, en modo avión, ofrecer SMS y 112; al volver la
  red llega lo que se mandó mientras tanto) y cazadora (papeleta, «tu puesto» a 345 m al E, aviso
  urgente de su postor). Al probar se arregló que lo cambiado mientras se reenganchaban los canales
  se perdía: ahora `Directo` pide `estado()` cada vez que el canal `c:` vuelve a suscribirse.
  **Sin probar en el móvil**: los rótulos del mapa (las capturas del emulador salen negras), la
  cámara del QR, la pantalla apagada, ver el mapa bajado sin red y el sonido de los avisos urgentes.
- **Ojo con los datos**: desde el 15-dic-2026 hay monterías de verdad de Bruno en Supabase. Al
  limpiar después de probar, borrar **sólo** lo que hayan creado las pruebas (por id o por nombre),
  nunca todo.

## Backend: Supabase

- Proyecto `dsspbupsjjnubznmonrn` (`eu-west-1`, Irlanda), plan gratuito. La URL y la llave
  publicable (`sb_publishable_…`) van en la app: son públicas por diseño, lo que protege son las
  reglas (RLS).
- **Secretos** (token de gestión `sbp_…` y contraseña de la base de datos) en
  `~/.config/monteria/supabase.env` de plex (`600`), **nunca en el repositorio**.
- Inicio de sesión **anónimo** (activado en el panel): cada móvil es un usuario sin correo.
- Realtime con **sólo canales privados** (`private_only`, puesto por la API de gestión).
- En el `plex` de ahora (el Acer, desde el 20-dic-2026) **no está la CLI de Supabase**: la migración `limites` se aplicó con `psql` por Docker, como hace `Tools/probar-bd.sh`, en una transacción y apuntándola en `supabase_migrations.schema_migrations`. Con la CLI instalada:
- CLI de Supabase en `~/.local/bin/supabase` (3.6.0). Subir migraciones:
  `set -a; . ~/.config/monteria/supabase.env; set +a; supabase db push --remote --yes -p "$SUPABASE_DB_PASSWORD"`.
  Antes, `Tools/probar-bd.sh` (prueba las migraciones que aún no están aplicadas).
- El plan gratuito **pausa el proyecto tras una semana sin uso**: `.github/workflows/latido.yml`
  llama a `latido()` (lo único que se puede llamar sin sesión) los lunes y jueves. GitHub desactiva
  las tareas programadas tras 60 días sin commits: si llega el correo, reactivarla en Actions.

### Modelo

- Tablas: `monterias` (estado, teléfono de SOS, modo de sorteo), `participantes` (rol, número
  corto `n`, puesto y si es fijo), `armadas` (nombre, color, `n`), `armada_postores` (**muchos a
  muchos**: una armada puede tener varios postores y un postor llevar varias), `marcas` (puestos
  —con su armada y sus plazas: 2 = doblado—, lindes, reunión; GeoJSON), `mensajes` (generales o
  de una armada; texto o aviso, con posición opcional), `rastro` (un punto por minuto y persona),
  `visibilidad` (quién ve a quién en esa montería).
- Catálogos ampliables sin tocar la app: `roles` (organizador, postor, cazador, perrero, ojeador;
  `edita_mancha`), `tipos_aviso` (`urgente`, `siempre_todos`, `de_armada`, `interno`),
  `visibilidad_defecto`. Cada organizador puede guardar su tabla de visibilidad
  (`visibilidad_usuario`) y sus monterías nuevas nacen con ella.
- La app **sólo lee** tablas (RLS) y escribe `marcas` y `armadas` (organizador y postores) y
  `mensajes` (los suyos). Todo lo demás, por funciones: `crear_monteria`, `unirse`, `asignar_rol`,
  `nombrar_postor`, `asignar_puesto`, `sortear`, `preparar_sorteo`, `sacar_puesto`,
  `quitar_participante`, `cambiar_visibilidad`, `guardar_visibilidad_como_mia`,
  `cambiar_telefono_sos`, `cambiar_estado` (preparada → en_curso → terminada), `enviar_posicion`,
  `enviar_posiciones`, `estado`, `latido`.

### Reglas (decididas por Bruno el 15-dic-2026)

- La mancha (puestos, lindes, armadas) la tocan **organizador y postores**, y no con la montería
  terminada. Hacer o deshacer organizadores y postores, y nombrar los postores de cada armada,
  sólo el organizador; siempre queda un organizador; quien deja de ser postor deja sus armadas.
- **Cada puesto es de una armada con al menos un postor**: si no, la montería no puede empezar.
- **Puestos**: el organizador los asigna y los cambia **siempre** (antes y después del sorteo, y
  en curso). Un postor, sólo entre puestos de armadas que lleva. Si el puesto está lleno, quien
  llega se intercambia con el que estaba (o éste se queda sin puesto si quien llega no tenía).
  Cada cambio queda anotado en el chat general (aviso interno `puesto`).
- **Sorteo** (lo lanza el organizador, sólo con la montería preparada), de dos formas que elige
  en cada montería: **botón** (`sortear`: reparte de golpe las plazas libres entre los cazadores
  sin puesto; `rehacer` quita antes los no fijos) o **papeleta** (`preparar_sorteo` lo abre y cada
  cazador hace `sacar_puesto`). Los puestos **fijos** no entran. Lo hace el servidor (nadie puede
  hacer trampa) y queda en el chat general (aviso interno `sorteo`).
- **Chat de armada**: escriben y leen los de la armada (sus postores y los cazadores de sus
  puestos) y el organizador. «Necesito ayuda» y «fin de montería» salen siempre al general.
- **Visibilidad** de serie: organizador y postores ven a todos; cazadores, a los cazadores;
  perreros y ojeadores, a cazadores, perreros y ojeadores. Además, cada cazador ve a los postores
  de su armada. **Configurable** por montería (sólo el organizador).
- Cualquiera crea monterías. Posiciones sólo **en curso**. Las terminadas se repasan (`estado`
  con `desde` = su comienzo) y se borran solas 30 días después (`pg_cron`, `monteria-limpiar`,
  3:17 cada noche).

## Diseño para 2G (lo pidió Bruno el 15-dic-2026)

En el monte puede haber sólo GPRS/EDGE: 20-200 kbit/s, medio segundo o más de latencia y cortes.

**Lo que ya hace la base de datos:**
- Nada de `postgres_changes` (~600 bytes por cambio). Los cambios los emite la base de datos,
  compactos, por canales privados cuyo tema lleva el código (6 letras, no el UUID: el tema viaja
  en cada mensaje):
  - `c:<código>` (los de la montería): `k` montería, `p` participante, `v` visibilidad (la tabla
    entera), `m` marca, `r` armada (con `postores`: sus `n`), `s` mensaje general. Borrados:
    `{"id", "x":1}`.
  - `p:<código>:<rol>` (según la visibilidad): `pos` de ese rol.
  - `a:<código>:<n>` (los de la armada n): `s` su chat y `pos` de sus postores.
- Posición: `{"n":3,"a":39.20001,"o":-4.10002,"e":5,"t":1765800000}` (número corto, 5 decimales
  ≈ 1 m, error en m, segundos Unix). **≈ 250-310 bytes por posición recibida** con el sobre de
  Realtime (medido con `probar-directo`).
- La app no elige el canal en el que emite (`enviar_posicion` usa el rol de quien llama), así que
  no puede hacerse pasar por otro rol ni necesita poder escuchar su propio canal.
- `enviar_posiciones(monteria, [[lat,lon,error,t],...])`: lo que se quedó sin mandar, de una vez;
  sólo el último punto va al directo y todos al rastro.
- `estado(monteria, desde_mensaje, desde)`: al entrar o reconectar, **una sola llamada** con lo
  cambiado (montería, participantes, armadas, visibilidad y marcas enteros; mensajes que puedo
  leer y rastro visible, sólo lo nuevo). Una montería de 9 con 5 puestos y unos mensajes: ~4 KB.

**Lo que tiene que hacer la app:**
- **Mapas sin conexión obligatorios**: la mancha se descarga antes de salir (wifi). Por 2G no se
  pide ni una tesela; si falta, se avisa al preparar la montería.
- **Envío adaptativo**: parado (un cazador en su puesto), sólo si se mueve más de ~20 m o cada
  2 min como latido; en movimiento (perreros, ojeadores), cada ~15 s. Un puesto casi no gasta.
- **Cola en el móvil**: sin cobertura se guarda todo y al volver se manda con `enviar_posiciones`
  y los mensajes pendientes en orden.
- **Una sola conexión**: un WebSocket con sólo los canales que le tocan (la app sabe cuáles por la
  visibilidad y sus armadas; unirse a uno prohibido gasta un rechazo), latido de 30 s; HTTP/2
  persistente para las llamadas (las cabeceras repetidas, con el JWT, se comprimen).
- Al reconectar, `estado` con el último mensaje y la última hora conocidos, nunca recargarlo todo.
- Nada de fotos ni voz; los avisos son un identificador corto.
- En pantalla, la antigüedad de cada posición («hace 3 min») y el estado de la red.
- **«Necesito ayuda» por SMS sin datos**: el organizador pone, si quiere, un teléfono de SOS
  (`cambiar_telefono_sos`; viaja en `estado` y en el evento `k`). La app lo guarda al entrar, con
  datos. Si el aviso no sale por la red en ~10 s, ofrece mandarlo por SMS con las coordenadas (y
  la hora del fix) abriendo la app de mensajes con el texto hecho (`ACTION_SENDTO` `smsto:`: sin
  el permiso `SEND_SMS`, que Play pone muy difícil). El SMS pasa con cobertura de voz aunque no
  haya datos. Recordar en la misma pantalla el 112.

Cálculo (20 personas, montería de 5 h): el organizador, que ve a todos, ~7 KB/min (~1 kbit/s),
unos 2 MB; un cazador, ~2 KB/min, menos de 1 MB. Cabe de sobra en GPRS.

## Cómo está hecha la app

- `core/` (Kotlin puro, `ModeloTest` y `CodigoTest`): `EstadoMonteria` se construye con `estado()` y
  se pone al día con los eventos compactos (`aplicar`), sabe qué canales me tocan (`canales`) y a
  quién veo (`veo`); `Codigo` lee el QR (`MONTERIA:<código>`) o el código escrito a mano.
- `data/Nube`: el cliente de Supabase (OkHttp, sesión anónima guardada, latido de Realtime a 30 s)
  y las llamadas. `data/Directo`: la montería abierta, en la aplicación (la usan el mapa y el
  servicio): carga, se une sólo a los canales que tocan, y al reconectar pide lo cambiado.
  `data/EnvioService`: servicio en primer plano tipo `location`, lo arranca la pantalla de la
  montería con la app delante y se para solo cuando deja de estar en curso. `data/Gps`: por
  demanda, `LocationManager` (sin Google).
- `map/`: `Estilos` (topográfico y ortofoto del IGN, copiados de GpsDroid), `Capas` (GeoJSON de
  lindes, rastros, puestos y gente), `Colores`.
- Probar en el emulador de plex: `docker run -d --name emu --device /dev/kvm --group-add 993
  --network host -v $HOME/Android:$HOME/Android -v $HOME/.android:$HOME/.android -e HOME=$HOME
  --user $(id -u):$(id -g) emu-android:local $HOME/Android/Sdk/emulator/emulator -avd prueba
  -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot -no-metrics -read-only`.
  La posición: `adb shell appops set com.android.shell android:mock_location allow` y
  `adb shell cmd location providers add-test-provider gps` / `set-test-provider-enabled gps true` /
  `set-test-provider-location gps --location 39.2,-4.1` (`adb emu geo fix` no hace nada ahí).
  Al acabar, borrar en Supabase lo que hayan creado las pruebas.
- Firma: `~/.android/claves/monteria-release.{jks,properties}` (creada el 15-dic-2026).

## Plan de la app (aprobado el 15-dic-2026)

- Kotlin + Compose + Material 3 Expressive (`droid-common`), sin Google (GrapheneOS).
  **supabase-kt** (auth anónima, PostgREST, Realtime). Mapas del IGN, descargas y GPS copiados de
  GpsDroid (lo que quede idéntico, a `droid-common`).
- Pantallas: inicio (mis monterías, crear, unirme con QR o código); preparar la mancha (armadas y
  sus postores, puestos y plazas, lindes, reunión, participantes y roles, puestos fijos, sorteo,
  QR, teléfono de SOS, visibilidad, descargar mapa); la montería (mapa con armadas por colores, mi
  puesto con distancia y flecha, avisos de un toque, estado de la red); chat (general y de mi
  armada); ajustes.
- Colores: cazadores con el de su armada; organizador y postores morado; perreros azul; ojeadores
  verde.
- Servicio en primer plano tipo `location` mientras la montería está en curso (sin
  `ACCESS_BACKGROUND_LOCATION`: se arranca con la app delante). Avisos urgentes con canal de
  notificación propio.
- Versiones: 0.1.0 inicio, crear/unirse y mapa con posiciones; 0.2.0 preparar la mancha y mapas
  sin conexión; 0.3.0 sorteo y puestos fijos; 0.4.0 chat general y de armada, avisos y SMS; 0.5.0
  cola sin cobertura y envío adaptativo, con medida real de datos y batería; 0.6.0 visibilidad y
  pulir para la primera montería. APK suelto.

## Pendiente de decidir

- Aviso de proximidad: que al cazador le avise el móvil si un perrero u ojeador se acerca a su
  puesto sin enseñarle dónde está (hace falta calcularlo en el servidor).
