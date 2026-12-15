<p align="center"><img src="docs/icono.png" width="128" alt="Icono de Montería"></p>

# Montería

App para organizar monterías y batidas con los amigos: el organizador prepara la mancha (lindes,
armadas, puestos y punto de reunión), los demás entran con un QR o un código, y durante la montería cada uno
ve en el mapa a quien le toca ver, sabe cuál es su puesto y tiene un chat con avisos rápidos
(pieza abatida, pieza herida, perro suelto, necesito ayuda, fin de batida).

Pensada para el monte: funciona con cobertura 2G, guarda lo que no puede mandar hasta que vuelve la
señal y usa mapas descargados de antemano.

## Descargar

El APK de la última versión está en [Releases](https://github.com/baltamir1978/MonteriaDroid/releases/latest)
(Android 12 o posterior; no necesita Google, funciona en GrapheneOS).

## Qué hace

- **Monterías**: crear una o unirse con su código de 6 letras o su QR.
- **La mancha**: el organizador y los postores ponen puestos (doblados si hace falta), el punto de
  reunión y las lindes manteniendo pulsado el mapa, y crean las armadas con sus postores (una armada
  puede tener varios y un postor llevar varias).
- **Puestos**: sorteo de una vez o sacando papeleta cada cazador en su móvil, con puestos fijos que no
  entran; el organizador los cambia a mano siempre y el postor dentro de sus armadas. Cada cambio
  queda en el chat.
- **En directo**: cada uno ve en el mapa a quien le toca según su rol (los cazadores a los de los
  puestos y a los postores de su armada; perreros y ojeadores, también entre sí; organizador y
  postores, a todos), con su rastro. Tu puesto, con la distancia y una flecha.
- **Chat y avisos**: general y de cada armada, con avisos de un toque (pieza abatida, perro suelto,
  armada colocada, se puede tirar…) que suenan aunque el móvil esté en el bolsillo.
- **Necesito ayuda**: llega a todos con tu posición; si no sale por internet, la app ofrece mandarlo
  por SMS al teléfono de la montería y llamar al 112.
- **Sin cobertura**: el mapa de la zona se baja antes de salir; lo que no sale (posiciones, mensajes,
  «necesito ayuda») se guarda en el móvil y se manda solo al volver la red, sin repetirse. Pensada
  para 2G: quieto en el puesto, el móvil manda una posición cada 2 minutos; andando, cada ~20 m.
  Una prueba de 5 minutos gastó 17 KB.
- **Quién ve a quién**: el organizador lo cambia por roles y puede guardarlo para sus próximas
  monterías.

Mapas del Instituto Geográfico Nacional (topográfico y ortofoto).

## Estado

**0.3.0** (15-dic-2026). Probada en el emulador contra el servidor con compañeros simulados; falta la
primera montería de verdad. Después, la versión de iPhone.

## Cómo está hecha

- `app`: la app de Android (Kotlin, Jetpack Compose, MapLibre con los mapas del IGN y supabase-kt).
- `supabase/migrations`: el esquema, las reglas de acceso y las funciones.
- `supabase/tests`: pruebas de permisos (`Tools/probar-bd.sh`).
- `Tools/probar-directo`: prueba de punta a punta del tiempo real con varios clientes.

La URL del proyecto y la llave publicable que aparecen en el código son públicas por diseño: lo
que protege los datos son las reglas de acceso de la base de datos.
