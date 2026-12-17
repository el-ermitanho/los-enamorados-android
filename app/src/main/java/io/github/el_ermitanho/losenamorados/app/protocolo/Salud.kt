package io.github.el_ermitanho.losenamorados.app.protocolo

import java.time.Duration
import java.time.LocalDateTime

/**
 * Datos de salud del reloj. Descifrados del registro del 24 nov 2026 (sincronización de HryFine
 * capturada por esta app, porque los avisos del canal se comparten):
 *
 *  - Evento 05/0C, 12 bytes = tres números de 4 bytes (mayor primero):
 *      `00 00 07 6A | 00 00 04 99 | 00 00 B3 4F` → 1898 pasos, 1177 m (0,62 m por paso), 45903.
 *    El tercero parece calorías en «cal» (45,9 kcal): **por confirmar** contra lo que muestra HryFine.
 *  - Fechas de 2 bytes: día (5 bits bajos), mes (4 bits), año − 2000 (bits altos). `35 78` = 24 nov 2026.
 *
 * Mediciones (protocolo publicado del PBS163): 02/0D pulso, 02/0E presión, 02/1C oxígeno, dato 01 = empezar,
 * 00 = detener. Resultados descifrados del registro del 24 nov (20:39–20:44, versión 0.2):
 *
 *  - Evento 05/04 (pulso) y 05/05 (presión): `fecha(2) | cantidad(2) | cantidad × [segundos del día(4) | valor(4)]`.
 *      `35 78 | 00 01 | 00 01 22 91 | 00 00 00 53` → 24 nov, 20:39:45, pulso 83.
 *      `35 78 | 00 01 | 00 01 22 CB | 00 00 70 49` → 24 nov, 20:40:43, presión 112/73 (alta en el 3.er byte, baja en el 4.º).
 *    Llegan ~10 s después de empezar a medir, y otra vez (como historial) cuando HryFine sincroniza.
 *  - Oxígeno (02/1C): el reloj no mandó nada en 45 s; formato desconocido (la app sigue capturando).
 */
object Salud {
    const val CAT_DATOS = 0x05
    const val SUB_ACTIVIDAD = 0x0C
    /** HryFine envía 05/06 al sincronizar y el reloj contesta con 05/0C (no se sabe si lleva datos; se prueba vacío). */
    const val SUB_PEDIR_ACTIVIDAD = 0x06

    data class Actividad(val pasos: Long, val metros: Long, val calorias: Long) {
        val kilometros: Double get() = metros / 1000.0
        /** Si el tercer número son calorías en «cal», esto son kcal. */
        val kcal: Double get() = calorias / 1000.0
    }

    fun actividadDe(categoria: Int, sub: Int, datos: ByteArray): Actividad? {
        if (categoria != CAT_DATOS || sub != SUB_ACTIVIDAD || datos.size < 12) return null
        val a = Actividad(entero(datos, 0), entero(datos, 4), entero(datos, 8))
        // Un dia no tiene más de 200 000 pasos ni 300 km: más que eso es un dato corrupto o falso (H2).
        return if (a.pasos in 0..MAX_PASOS && a.metros in 0..MAX_METROS) a else null
    }

    const val MAX_PASOS = 200_000L
    const val MAX_METROS = 300_000L

    fun pedirActividad(): ByteArray = Protocolo.trama(CAT_DATOS, SUB_PEDIR_ACTIVIDAD)

    /** Fecha de 2 bytes del reloj → (año, mes, día), o null si no tiene sentido. */
    fun fecha(alto: Int, bajo: Int): Triple<Int, Int, Int>? {
        val v = ((alto and 0xFF) shl 8) or (bajo and 0xFF)
        val dia = v and 0x1F
        val mes = (v shr 5) and 0x0F
        val anio = 2000 + (v shr 9)
        return if (dia in 1..31 && mes in 1..12) Triple(anio, mes, dia) else null
    }

    enum class Medicion(val sub: Int, val etiqueta: String, val segundos: Int) {
        PULSO(0x0D, "Pulso", 45),
        PRESION(0x0E, "Presión", 60),
        OXIGENO(0x1C, "Oxígeno", 45),
    }

    fun medir(m: Medicion, empezar: Boolean): ByteArray =
        Protocolo.trama(Protocolo.CAT_AJUSTES, m.sub, byteArrayOf(if (empezar) 1 else 0))

    const val SUB_PULSO = 0x04
    const val SUB_PRESION = 0x05

    /** Una medición guardada en el reloj. [valor] es el pulso (lpm); en presión, [valor]/[valor2] = alta/baja (mmHg). */
    data class Lectura(val tipo: Medicion, val anio: Int, val mes: Int, val dia: Int, val segundos: Int, val valor: Int, val valor2: Int? = null) {
        val hora: String get() = "%02d:%02d".format(segundos / 3600, segundos / 60 % 60)
        val texto: String get() = when (tipo) {
            Medicion.PRESION -> "$valor/$valor2 mmHg"
            Medicion.PULSO -> "$valor lpm"
            Medicion.OXIGENO -> "$valor %"
        }
        val clave: String get() = "${tipo.name}|$anio|$mes|$dia|$segundos"
        /** Para ordenar de la más vieja a la más nueva (año, mes, día y segundos del día). */
        val orden: Long get() = anio * 100_000_000_000L + mes * 1_000_000_000L + dia * 100_000L + segundos
    }

    // ------------------------------------------------------------------ validación (auditoría H2)

    /** Rangos fisiológicos amplios pero realistas: lo que quede fuera es basura o un reloj roto, no una medición. */
    val RANGO_PULSO = 20..250
    val RANGO_ALTA = 50..260
    val RANGO_BAJA = 30..180
    val RANGO_OXIGENO = 50..100

    /** Cuánto se tolera una fecha adelantada (el reloj y el celular no siempre van a la par). */
    val TOLERANCIA_FUTURO: Duration = Duration.ofMinutes(2)
    /** Las lecturas más viejas que esto se descartan (el reloj no guarda más de unos días). */
    val MAXIMO_ANTIGUEDAD: Duration = Duration.ofDays(400)
    /** Máximo de lecturas guardadas por tipo. */
    const val MAX_LECTURAS_POR_TIPO = 40
    /** Máximo de lecturas por tipo con fecha posterior a «ahora» (dentro de la tolerancia); no ocupan el cupo de las demás. */
    const val MAX_FUTURAS_POR_TIPO = 2

    /** Cuándo ocurrió la lectura, o null si la fecha no existe (31 de febrero, etc.). */
    fun momentoDe(l: Lectura): LocalDateTime? = try {
        LocalDateTime.of(l.anio, l.mes, l.dia, 0, 0).plusSeconds(l.segundos.toLong())
    } catch (e: java.time.DateTimeException) { null }

    /** Si el valor cabe en el rango de su tipo. La presión pide además alta > baja. */
    fun valorValido(l: Lectura): Boolean = when (l.tipo) {
        Medicion.PULSO -> l.valor2 == null && l.valor in RANGO_PULSO
        Medicion.OXIGENO -> l.valor2 == null && l.valor in RANGO_OXIGENO
        Medicion.PRESION -> l.valor2 != null && l.valor in RANGO_ALTA && l.valor2 in RANGO_BAJA && l.valor > l.valor2
    }

    /** Valor en rango y fecha existente, ni futura (pasada la tolerancia) ni demasiado vieja. */
    fun lecturaValida(l: Lectura, ahora: LocalDateTime = LocalDateTime.now()): Boolean {
        if (l.segundos !in 0 until 86_400 || !valorValido(l)) return false
        val cuando = momentoDe(l) ?: return false
        return cuando <= ahora.plus(TOLERANCIA_FUTURO) && cuando >= ahora.minus(MAXIMO_ANTIGUEDAD)
    }

    /**
     * Mezcla las lecturas nuevas con las guardadas. El orden es **de llegada** (las nuevas primero); la fecha es
     * solo un dato, así que una avalancha de lecturas con fechas inventadas no desplaza a las demás por «ser más
     * nuevas». Descarta las inválidas (también de las guardadas), y si una clave (tipo y marca de tiempo) se
     * repite gana la que llegó última. Deja a lo más [maximo] por tipo; las que tienen fecha posterior a [ahora]
     * no ocupan ese cupo y se limitan aparte a [MAX_FUTURAS_POR_TIPO].
     */
    fun combinar(
        guardadas: List<Lectura>, nuevas: List<Lectura>,
        ahora: LocalDateTime = LocalDateTime.now(), maximo: Int = MAX_LECTURAS_POR_TIPO,
    ): List<Lectura> {
        val validas = (nuevas + guardadas).filter { lecturaValida(it, ahora) }.distinctBy { it.clave }
        val aceptadas = HashSet<Lectura>()
        for ((_, porTipo) in validas.groupBy { it.tipo }) {
            val (futuras, normales) = porTipo.partition { momentoDe(it)!! > ahora }
            aceptadas += normales.take(maximo)
            aceptadas += futuras.take(MAX_FUTURAS_POR_TIPO)
        }
        return validas.filter { it in aceptadas }
    }

    /** Lo que salió de un evento: las lecturas buenas y cuántas se descartaron por valor o fecha imposibles. */
    data class Analisis(val validas: List<Lectura>, val descartadas: Int)

    /** Lecturas de pulso (05/04) o presión (05/05); lista vacía si el evento es otro o no cuadra. */
    fun lecturasDe(categoria: Int, sub: Int, datos: ByteArray, ahora: LocalDateTime = LocalDateTime.now()): List<Lectura> =
        analizar(categoria, sub, datos, ahora).validas

    /** Como [lecturasDe], pero dice también cuántas lecturas del evento se descartaron. */
    fun analizar(categoria: Int, sub: Int, datos: ByteArray, ahora: LocalDateTime = LocalDateTime.now()): Analisis {
        val tipo = when {
            categoria != CAT_DATOS -> return Analisis(emptyList(), 0)
            sub == SUB_PULSO -> Medicion.PULSO
            sub == SUB_PRESION -> Medicion.PRESION
            else -> return Analisis(emptyList(), 0)
        }
        if (datos.size < 4) return Analisis(emptyList(), 0)
        val (anio, mes, dia) = fecha(datos[0].toInt(), datos[1].toInt()) ?: return Analisis(emptyList(), 0)
        val cantidad = ((datos[2].toInt() and 0xFF) shl 8) or (datos[3].toInt() and 0xFF)
        if (cantidad == 0 || datos.size < 4 + cantidad * 8) return Analisis(emptyList(), 0)
        // Solo lo que cabe en los datos y en un día: un «cantidad» mentiroso no hace trabajo de más.
        val leidas = minOf(cantidad, MAX_POR_EVENTO)
        val validas = (0 until leidas).mapNotNull { i ->
            val base = 4 + i * 8
            val seg = entero(datos, base).toInt()
            if (seg !in 0 until 86_400) return@mapNotNull null
            val v = datos.copyOfRange(base + 4, base + 8).map { it.toInt() and 0xFF }
            when (tipo) {
                Medicion.PRESION -> if (v[2] == 0 || v[3] == 0) null else Lectura(tipo, anio, mes, dia, seg, v[2], v[3])
                else -> entero(datos, base + 4).toInt().takeIf { it > 0 }?.let { Lectura(tipo, anio, mes, dia, seg, it) }
            }
        }.filter { lecturaValida(it, ahora) } // las descartadas no llegan ni a la pantalla ni a Explicar
        return Analisis(validas, leidas - validas.size)
    }

    /** Un evento no puede traer más lecturas que las que caben en una trama razonable. */
    private const val MAX_POR_EVENTO = 200

    /** Los bytes de un evento en decimal, para compararlos con lo que muestra la pantalla del reloj. */
    fun decimales(datos: ByteArray): String = datos.joinToString(" ") { (it.toInt() and 0xFF).toString() }

    /** Si un evento es de los que llegan solos y no dicen nada de una medición (botones, batería, actividad). */
    fun esRuido(categoria: Int, sub: Int): Boolean =
        categoria == Protocolo.CAT_CONTROL || (categoria == CAT_DATOS && sub in setOf(SUB_ACTIVIDAD, SUB_PULSO, SUB_PRESION))

    private fun entero(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0xFF) shl 24) or ((b[i + 1].toLong() and 0xFF) shl 16) or
            ((b[i + 2].toLong() and 0xFF) shl 8) or (b[i + 3].toLong() and 0xFF)
}
