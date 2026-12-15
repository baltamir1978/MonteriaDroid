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

## Estado

**0.1.0** (15-dic-2026): crear una montería o unirse con su código o su QR, y el mapa topográfico o
la ortofoto del IGN con la mancha (puestos con el color de su armada, lindes) y la posición en
directo de quien te toca ver. El organizador la empieza y la termina; mientras está en curso, el
móvil comparte su posición con la pantalla apagada.

La base de datos ya tiene armadas con sus postores, sorteo de puestos (de una vez o sacando
papeleta, con puestos fijos), chat general y de armada, avisos y quién ve a quién configurable:
llegan a la app en las próximas versiones. Después vendrá la de iPhone.

## Cómo está hecha

- `app`: la app de Android (Kotlin, Jetpack Compose, MapLibre con los mapas del IGN y supabase-kt).
- `supabase/migrations`: el esquema, las reglas de acceso y las funciones.
- `supabase/tests`: pruebas de permisos (`Tools/probar-bd.sh`).
- `Tools/probar-directo`: prueba de punta a punta del tiempo real con varios clientes.

La URL del proyecto y la llave publicable que aparecen en el código son públicas por diseño: lo
que protege los datos son las reglas de acceso de la base de datos.
