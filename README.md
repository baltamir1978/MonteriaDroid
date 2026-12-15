# Montería

App para organizar monterías y batidas con los amigos: el organizador prepara la mancha (lindes,
armadas, puestos y punto de reunión), los demás entran con un QR o un código, y durante la montería cada uno
ve en el mapa a quien le toca ver, sabe cuál es su puesto y tiene un chat con avisos rápidos
(pieza abatida, pieza herida, perro suelto, necesito ayuda, fin de batida).

Pensada para el monte: funciona con cobertura 2G, guarda lo que no puede mandar hasta que vuelve la
señal y usa mapas descargados de antemano.

## Estado

En desarrollo. Está hecha la base de datos (Supabase): monterías, armadas con sus postores,
roles (organizador, postor, cazador, perrero, ojeador), sorteo de puestos (de una vez o sacando
papeleta, con puestos fijos), chat general y de armada, quién ve a quién configurable y
posiciones en directo por canales privados. La app de Android está por hacer; después vendrá la de
iPhone.

## Cómo está hecha

- `supabase/migrations`: el esquema, las reglas de acceso y las funciones.
- `supabase/tests`: pruebas de permisos (`Tools/probar-bd.sh`).
- `Tools/probar-directo`: prueba de punta a punta del tiempo real con varios clientes.

La URL del proyecto y la llave publicable que aparecen en el código son públicas por diseño: lo
que protege los datos son las reglas de acceso de la base de datos.
