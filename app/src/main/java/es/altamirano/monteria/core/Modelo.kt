package es.altamirano.monteria.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Lo que la app sabe de una montería, construido con la respuesta de `estado()` y puesto al día con
 * los eventos compactos de Realtime (ver el CLAUDE.md: `c:<código>`, `p:<código>:<rol>`,
 * `a:<código>:<n>`). Kotlin puro e inmutable: cada evento da un [EstadoMonteria] nuevo.
 */

enum class Estado(val clave: String, val texto: String) {
    PREPARADA("preparada", "Preparada"),
    EN_CURSO("en_curso", "En curso"),
    TERMINADA("terminada", "Terminada");

    companion object {
        fun de(clave: String?) = entries.firstOrNull { it.clave == clave } ?: PREPARADA
    }
}

/** Los roles de serie (la base de datos puede tener más: se enseñan con su clave). */
object Roles {
    const val ORGANIZADOR = "organizador"
    const val POSTOR = "postor"
    const val CAZADOR = "cazador"
    const val PERRERO = "perrero"
    const val OJEADOR = "ojeador"
    val SERIE = listOf(ORGANIZADOR, POSTOR, CAZADOR, PERRERO, OJEADOR)

    fun nombre(rol: String) = when (rol) {
        ORGANIZADOR -> "Organizador"
        POSTOR -> "Postor"
        CAZADOR -> "Cazador"
        PERRERO -> "Perrero"
        OJEADOR -> "Ojeador"
        else -> rol.replaceFirstChar { it.uppercase() }
    }
}

data class Monteria(
    val id: String,
    val codigo: String,
    val nombre: String,
    val fecha: String,
    val estado: Estado,
    val sos: String? = null,
    val sorteoModo: String = "boton",
    val sorteoAbierto: Boolean = false,
    /** Cerrada, el código ya no deja entrar a nadie nuevo. */
    val entradaAbierta: Boolean = true,
    /** Mi `participantes.id` en esta montería. */
    val yo: String? = null,
    val empezada: Long? = null,
    val terminada: Long? = null,
)

data class Participante(
    val id: String,
    val n: Int,
    val nombre: String,
    val rol: String,
    val puesto: String? = null,
    val fijo: Boolean = false,
)

data class Armada(
    val id: String,
    val n: Int,
    val nombre: String,
    val color: String,
    /** Los `n` de sus postores. */
    val postores: List<Int> = emptyList(),
    val orden: Int = 0,
)

data class Marca(
    val id: String,
    val tipo: String,
    val nombre: String? = null,
    val numero: Int? = null,
    /** `n` de su armada. */
    val armada: Int? = null,
    val plazas: Int = 1,
    /** GeoJSON (lon, lat). */
    val geometria: JsonObject,
) {
    /** El punto de un puesto o de la reunión (lat, lon). */
    val punto: Pair<Double, Double>?
        get() = if (geometria.texto("type") != "Point") null else
            geometria["coordinates"]?.jsonArray?.let { c ->
                val lon = c.getOrNull(0)?.jsonPrimitive?.doubleOrNull
                val lat = c.getOrNull(1)?.jsonPrimitive?.doubleOrNull
                if (lat != null && lon != null) lat to lon else null
            }
}

data class Mensaje(
    val id: Long,
    /** `n` de quien lo escribe (null si ya no está). */
    val n: Int? = null,
    /** `n` de la armada (null = general). */
    val armada: Int? = null,
    val texto: String? = null,
    val aviso: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    /** Segundos Unix. */
    val t: Long = 0,
)

/** Una posición: `t` en segundos Unix, `error` en metros. */
data class Posicion(val n: Int, val lat: Double, val lon: Double, val error: Int? = null, val t: Long)

data class EstadoMonteria(
    val monteria: Monteria,
    val participantes: Map<Int, Participante> = emptyMap(),
    val armadas: Map<Int, Armada> = emptyMap(),
    /** Pares (rol que ve, rol visto). */
    val visibilidad: Set<Pair<String, String>> = emptySet(),
    val marcas: Map<String, Marca> = emptyMap(),
    val mensajes: List<Mensaje> = emptyList(),
    /** La última posición conocida de cada participante (por `n`). */
    val posiciones: Map<Int, Posicion> = emptyMap(),
    /** El rastro de cada participante (por `n`), en orden. */
    val rastro: Map<Int, List<Posicion>> = emptyMap(),
) {
    val yo: Participante? get() = participantes.values.firstOrNull { it.id == monteria.yo }
    val miRol: String? get() = yo?.rol
    val ultimoMensaje: Long get() = mensajes.lastOrNull()?.id ?: 0

    fun participante(id: String?) = participantes.values.firstOrNull { it.id == id }
    fun armadaDe(marca: Marca?) = marca?.armada?.let { armadas[it] }

    /** El puesto de un participante y su armada. */
    fun puestoDe(p: Participante?): Marca? = p?.puesto?.let { marcas[it] }

    /** Las armadas a las que pertenezco: las que llevo como postor y la de mi puesto (el organizador, todas). */
    fun misArmadas(): List<Armada> {
        val yo = yo ?: return emptyList()
        if (yo.rol == Roles.ORGANIZADOR) return armadas.values.sortedBy { it.n }
        val delPuesto = puestoDe(yo)?.armada
        return armadas.values.filter { yo.n in it.postores || it.n == delPuesto }.sortedBy { it.n }
    }

    /** Los roles cuyas posiciones puedo ver según la tabla de esta montería. */
    fun rolesVisibles(): List<String> {
        val rol = miRol ?: return emptyList()
        return visibilidad.filter { it.first == rol }.map { it.second }.sorted()
    }

    /**
     * Los canales de Realtime que me tocan: el de la montería, los de posiciones de los roles que
     * veo y los de mis armadas. Unirse a uno prohibido gasta un rechazo por la red: sólo éstos.
     */
    fun canales(): List<String> {
        if (yo == null) return emptyList()
        val c = monteria.codigo
        return listOf("c:$c") + rolesVisibles().map { "p:$c:$it" } + misArmadas().map { "a:$c:${it.n}" }
    }

    /** ¿Veo a este participante? (A mí mismo y a los postores de mis armadas, siempre.) */
    fun veo(p: Participante): Boolean {
        val yo = yo ?: return false
        if (p.id == yo.id) return true
        if (visibilidad.contains((yo.rol) to p.rol)) return true
        return misArmadas().any { p.n in it.postores }
    }

    // ---- Eventos ------------------------------------------------------------------------------

    /** Aplica un evento de Realtime (`k`, `p`, `v`, `m`, `r`, `s` o `pos`). Lo desconocido se ignora. */
    fun aplicar(evento: String, d: JsonObject): EstadoMonteria = when (evento) {
        "k" -> copy(monteria = monteria.copy(
            estado = Estado.de(d.texto("e")),
            nombre = d.texto("nombre") ?: monteria.nombre,
            fecha = d.texto("fecha") ?: monteria.fecha,
            sos = d.texto("sos"),
            sorteoModo = d.texto("sm") ?: monteria.sorteoModo,
            sorteoAbierto = d.entero("sa") == 1 || d["sa"]?.jsonPrimitive?.booleanOrNull == true,
            entradaAbierta = d["ea"]?.jsonPrimitive?.booleanOrNull ?: monteria.entradaAbierta,
        ))
        "p" -> if (d.borrado()) copy(participantes = participantes.filterValues { it.id != d.texto("id") })
               else participanteDe(d)?.let { p -> copy(participantes = participantes + (p.n to p)) } ?: this
        "v" -> copy(visibilidad = visibilidadDe(d["v"]))
        "m" -> if (d.borrado()) copy(marcas = marcas - (d.texto("id") ?: ""))
               else marcaDe(d)?.let { m -> copy(marcas = marcas + (m.id to m)) } ?: this
        "r" -> if (d.borrado()) copy(armadas = armadas.filterValues { it.id != d.texto("id") })
               else armadaDe(d)?.let { a -> copy(armadas = armadas + (a.n to a)) } ?: this
        "s" -> mensajeDe(d)?.let { s -> if (mensajes.any { it.id == s.id }) this
                                       else copy(mensajes = (mensajes + s).sortedBy { it.id }) } ?: this
        "pos" -> posicionDe(d)?.let { conPosicion(it) } ?: this
        else -> this
    }

    /** Una posición nueva (también la mía): la última y, si toca, al rastro (un punto por minuto). */
    fun conPosicion(p: Posicion): EstadoMonteria {
        val actual = posiciones[p.n]
        if (actual != null && actual.t > p.t) return this
        val r = rastro[p.n].orEmpty()
        val nuevoRastro = if (r.isEmpty() || p.t - r.last().t >= 55) r + p else r
        return copy(posiciones = posiciones + (p.n to p), rastro = rastro + (p.n to nuevoRastro))
    }

    /**
     * Junta lo que trae `estado()` al reconectar (lo entero sustituye; mensajes y rastro se añaden)
     * conservando las posiciones en directo más nuevas que el rastro guardado.
     */
    fun fusionar(nuevo: EstadoMonteria): EstadoMonteria {
        val mensajes = (mensajes + nuevo.mensajes).distinctBy { it.id }.sortedBy { it.id }
        val rastro = (rastro.keys + nuevo.rastro.keys).associateWith { n ->
            (rastro[n].orEmpty() + nuevo.rastro[n].orEmpty()).distinctBy { it.t }.sortedBy { it.t }
        }
        val posiciones = (posiciones.keys + nuevo.posiciones.keys).associateWith { n ->
            listOfNotNull(posiciones[n], nuevo.posiciones[n]).maxBy { it.t }
        }
        return nuevo.copy(mensajes = mensajes, rastro = rastro, posiciones = posiciones)
    }

    companion object {
        /** La respuesta de `estado()`. */
        fun desdeJson(o: JsonObject): EstadoMonteria {
            val k = o["k"]?.jsonObject ?: error("estado sin montería")
            val monteria = Monteria(
                id = k.texto("id") ?: error("montería sin id"),
                codigo = k.texto("codigo") ?: "",
                nombre = k.texto("nombre") ?: "",
                fecha = k.texto("fecha") ?: "",
                estado = Estado.de(k.texto("e")),
                sos = k.texto("sos"),
                sorteoModo = k.texto("sm") ?: "boton",
                sorteoAbierto = k["sa"]?.jsonPrimitive?.booleanOrNull == true,
                entradaAbierta = k["ea"]?.jsonPrimitive?.booleanOrNull != false,
                yo = k.texto("yo"),
                empezada = k.largo("empezada"),
                terminada = k.largo("terminada"),
            )
            val rastro = o["ra"]?.jsonObject?.mapNotNull { (n, puntos) ->
                val num = n.toIntOrNull() ?: return@mapNotNull null
                num to puntos.jsonArray.mapNotNull { pt ->
                    val a = pt.jsonArray
                    val lat = a.getOrNull(0)?.jsonPrimitive?.doubleOrNull
                    val lon = a.getOrNull(1)?.jsonPrimitive?.doubleOrNull
                    val t = a.getOrNull(2)?.jsonPrimitive?.longOrNull
                    if (lat == null || lon == null || t == null) null else Posicion(num, lat, lon, null, t)
                }
            }?.toMap().orEmpty()
            return EstadoMonteria(
                monteria = monteria,
                participantes = o.lista("p").mapNotNull { participanteDe(it) }.associateBy { it.n },
                armadas = o.lista("r").mapNotNull { armadaDe(it) }.associateBy { it.n },
                visibilidad = visibilidadDe(o["v"]),
                marcas = o.lista("m").mapNotNull { marcaDe(it) }.associateBy { it.id },
                mensajes = o.lista("s").mapNotNull { mensajeDe(it) }.sortedBy { it.id },
                posiciones = rastro.mapValues { it.value.last() }.filterValues { true },
                rastro = rastro,
            )
        }

        fun participanteDe(d: JsonObject): Participante? {
            val id = d.texto("id") ?: return null
            val n = d.entero("n") ?: return null
            return Participante(id, n, d.texto("nombre") ?: "?", d.texto("rol") ?: Roles.CAZADOR,
                d.texto("puesto"), d.entero("fijo") == 1)
        }

        fun armadaDe(d: JsonObject): Armada? {
            val id = d.texto("id") ?: return null
            val n = d.entero("n") ?: return null
            val postores = (d["postores"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
            return Armada(id, n, d.texto("nombre") ?: "Armada $n", d.texto("color") ?: "#E65100", postores,
                d.entero("orden") ?: 0)
        }

        fun marcaDe(d: JsonObject): Marca? {
            val id = d.texto("id") ?: return null
            val g = d["g"] as? JsonObject ?: return null
            return Marca(id, d.texto("tipo") ?: "otro", d.texto("nombre"), d.entero("num"), d.entero("ar"),
                d.entero("pl") ?: 1, g)
        }

        fun mensajeDe(d: JsonObject): Mensaje? {
            val id = d.largo("id") ?: return null
            return Mensaje(id, d.entero("n"), d.entero("ar"), d.texto("txt"), d.texto("av"),
                d.doble("a"), d.doble("o"), d.largo("t") ?: 0)
        }

        fun posicionDe(d: JsonObject): Posicion? {
            val n = d.entero("n") ?: return null
            val lat = d.doble("a") ?: return null
            val lon = d.doble("o") ?: return null
            return Posicion(n, lat, lon, d.entero("e"), d.largo("t") ?: return null)
        }

        fun visibilidadDe(e: JsonElement?): Set<Pair<String, String>> =
            (e as? JsonArray)?.mapNotNull { par ->
                val a = (par as? JsonArray) ?: return@mapNotNull null
                val q = a.getOrNull(0)?.jsonPrimitive?.content
                val v = a.getOrNull(1)?.jsonPrimitive?.content
                if (q == null || v == null) null else q to v
            }?.toSet().orEmpty()
    }
}

// ---- Lectura cómoda de JSON (los campos que faltan son null: la base de datos quita los nulos) ----

internal fun JsonObject.texto(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
internal fun JsonObject.entero(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.largo(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.doble(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.lista(k: String): List<JsonObject> = (this[k] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
internal fun JsonObject.borrado() = entero("x") == 1
