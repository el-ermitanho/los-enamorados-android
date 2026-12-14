package io.github.el_ermitanho.losenamorados.app.protocolo

import io.github.el_ermitanho.losenamorados.app.protocolo.Salud.Lectura
import io.github.el_ermitanho.losenamorados.app.protocolo.Salud.Medicion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Validación de lecturas de salud (auditoría H2). */
class ValidacionSaludTest {
    private val ahora = LocalDateTime.of(2026, 12, 14, 12, 0, 0)

    private fun pulso(valor: Int, dia: Int = 14, seg: Int = 11 * 3600, mes: Int = 12, anio: Int = 2026) =
        Lectura(Medicion.PULSO, anio, mes, dia, seg, valor)

    private fun presion(alta: Int, baja: Int, dia: Int = 14, seg: Int = 11 * 3600) =
        Lectura(Medicion.PRESION, 2026, 12, dia, seg, alta, baja)

    /** Evento 05/04 con un solo pulso: fecha 14 dic 2026 (día | mes << 5 | (año-2000) << 9). */
    private fun eventoPulso(valor: Long): ByteArray {
        val fecha = 14 or (12 shl 5) or (26 shl 9)
        return byteArrayOf(
            (fecha shr 8).toByte(), fecha.toByte(), 0, 1,
            0, 0, 0x9C.toByte(), 0x40, // 40 000 s = 11:06
            (valor shr 24).toByte(), (valor shr 16).toByte(), (valor shr 8).toByte(), valor.toByte(),
        )
    }

    @Test fun `el pulso de dos mil millones se descarta`() {
        assertTrue(Salud.lecturasDe(0x05, 0x04, eventoPulso(2_000_000_000L), ahora).isEmpty())
        assertTrue(Salud.lecturasDe(0x05, 0x04, eventoPulso(4_000_000_000L), ahora).isEmpty()) // se desborda el Int
        assertEquals(83, Salud.lecturasDe(0x05, 0x04, eventoPulso(83), ahora).single().valor)
    }

    @Test fun `rangos de pulso`() {
        assertFalse(Salud.lecturaValida(pulso(19), ahora))
        assertTrue(Salud.lecturaValida(pulso(20), ahora))
        assertTrue(Salud.lecturaValida(pulso(250), ahora))
        assertFalse(Salud.lecturaValida(pulso(251), ahora))
    }

    @Test fun `rangos de presion y alta mayor que baja`() {
        assertTrue(Salud.lecturaValida(presion(112, 73), ahora))
        assertFalse(Salud.lecturaValida(presion(300, 80), ahora)) // alta fuera de rango
        assertTrue(Salud.lecturaValida(presion(200, 180), ahora)) // la crisis real (baja 161-180) se acepta
        assertFalse(Salud.lecturaValida(presion(250, 181), ahora)) // baja fuera de rango
        assertFalse(Salud.lecturaValida(presion(70, 90), ahora)) // baja mayor que alta
        assertFalse(Salud.lecturaValida(presion(80, 80), ahora))
        assertFalse(Salud.lecturaValida(Lectura(Medicion.PRESION, 2026, 12, 14, 40_000, 120, null), ahora))
    }

    @Test fun `rangos de oxigeno`() {
        assertTrue(Salud.lecturaValida(Lectura(Medicion.OXIGENO, 2026, 12, 14, 40_000, 97), ahora))
        assertFalse(Salud.lecturaValida(Lectura(Medicion.OXIGENO, 2026, 12, 14, 40_000, 101), ahora))
        assertFalse(Salud.lecturaValida(Lectura(Medicion.OXIGENO, 2026, 12, 14, 40_000, 30), ahora))
    }

    @Test fun `fechas futuras viejas e inexistentes se rechazan`() {
        assertTrue(Salud.lecturaValida(pulso(70, seg = 12 * 3600 + 60), ahora)) // 1 min adelantada: se tolera
        assertFalse(Salud.lecturaValida(pulso(70, seg = 12 * 3600 + 3 * 60), ahora)) // 3 min
        assertFalse(Salud.lecturaValida(pulso(70, dia = 15), ahora)) // mañana
        assertFalse(Salud.lecturaValida(pulso(70, anio = 2063), ahora))
        assertTrue(Salud.lecturaValida(pulso(70, dia = 1, mes = 12), ahora))
        assertFalse(Salud.lecturaValida(pulso(70, anio = 2024, mes = 1, dia = 1), ahora)) // más de 400 días
        assertFalse(Salud.lecturaValida(pulso(70, mes = 2, dia = 31, anio = 2026), ahora)) // 31 de febrero
        assertFalse(Salud.lecturaValida(pulso(70, seg = 86_400), ahora))
        assertFalse(Salud.lecturaValida(pulso(70, seg = -1), ahora))
    }

    @Test fun `40 lecturas futuras no desplazan a las reales`() {
        val reales = (0 until 5).map { pulso(60 + it, seg = 8 * 3600 + it * 60) }
        val futuras = (1..40).map { pulso(80, dia = 15, seg = it * 60) } + (0 until 40).map { pulso(81, anio = 2063, seg = it * 60) }
        val r = Salud.combinar(reales, futuras, ahora)
        assertEquals(reales.map { it.clave }.toSet(), r.map { it.clave }.toSet())
        // y al revés: llegan primero las futuras y después las reales
        assertEquals(5, Salud.combinar(Salud.combinar(emptyList(), futuras, ahora), reales, ahora).size)
    }

    @Test fun `40 falsas dentro de la tolerancia no desplazan a 5 reales`() {
        // Falsas de «un poco en el futuro» (+1 min, dentro de la tolerancia), en rango y con la fecha de hoy.
        val reales = (0 until 5).map { pulso(60 + it, seg = 8 * 3600 + it * 60) }
        val falsas = (0 until 40).map { pulso(90, seg = 12 * 3600 + 1 + it) }
        val r = Salud.combinar(reales, falsas, ahora)
        assertTrue(reales.all { it in r })
        assertTrue(r.count { it !in reales } <= Salud.MAX_FUTURAS_POR_TIPO)
        // lo mismo si las reales llegan después de las falsas
        val r2 = Salud.combinar(Salud.combinar(emptyList(), falsas, ahora), reales, ahora)
        assertTrue(reales.all { it in r2 })
    }

    @Test fun `una falsa con la misma marca de tiempo no bloquea a la real que llega despues`() {
        val falsa = pulso(200, seg = 9 * 3600)
        val real = pulso(72, seg = 9 * 3600)
        val r = Salud.combinar(listOf(falsa), listOf(real), ahora)
        assertEquals(listOf(72), r.map { it.valor })
    }

    @Test fun `analizar cuenta las lecturas descartadas`() {
        val a = Salud.analizar(0x05, 0x04, eventoPulso(2_000_000_000L), ahora)
        assertEquals(0, a.validas.size)
        assertEquals(1, a.descartadas)
        val b = Salud.analizar(0x05, 0x04, eventoPulso(83), ahora)
        assertEquals(1, b.validas.size)
        assertEquals(0, b.descartadas)
    }

    @Test fun `datos malos ya guardados se limpian al combinar`() {
        val guardadas = listOf(pulso(2_000_000_000), pulso(70), presion(999, 1))
        assertEquals(listOf(70), Salud.combinar(guardadas, emptyList(), ahora).map { it.valor })
    }

    @Test fun `combinar quita repetidas y limita por tipo en orden de llegada`() {
        val muchas = (0 until 60).map { pulso(60 + it % 50, seg = it * 600) }
        val unaPresion = presion(120, 80, seg = 100)
        val r = Salud.combinar(listOf(unaPresion), muchas + muchas, ahora, maximo = 40)
        assertEquals(40, r.count { it.tipo == Medicion.PULSO })
        assertEquals(1, r.count { it.tipo == Medicion.PRESION }) // la presión no la desplazan los pulsos
        assertEquals(r.distinctBy { it.clave }.size, r.size)
        assertEquals(muchas.take(40), r.filter { it.tipo == Medicion.PULSO }) // se quedan las primeras en llegar
    }

    @Test fun `un evento con cantidad mentirosa no se pasa de los datos`() {
        val e = eventoPulso(70)
        e[3] = 0xFF.toByte() // dice 255 lecturas y trae una
        assertTrue(Salud.lecturasDe(0x05, 0x04, e, ahora).isEmpty())
    }

    @Test fun `actividad absurda se descarta`() {
        val loca = Protocolo.deHex("FF FF FF FF 00 00 04 99 00 00 B3 4F")!!
        assertEquals(null, Salud.actividadDe(0x05, 0x0C, loca))
        assertEquals(1898L, Salud.actividadDe(0x05, 0x0C, Protocolo.deHex("00 00 07 6A 00 00 04 99 00 00 B3 4F")!!)!!.pasos)
    }

    @Test fun `una lectura descartada no llega a Explicar ni dispara crisis`() {
        // 255/200 daria CRISIS si se aceptara; el filtro la deja fuera antes de que nadie la explique.
        val datos = byteArrayOf(0x35, 0x78, 0, 1, 0, 0, 0x9C.toByte(), 0x40, 0, 0, 0xFF.toByte(), 0xC8.toByte())
        assertTrue(Salud.lecturasDe(0x05, 0x05, datos, LocalDateTime.of(2026, 11, 24, 23, 0)).isEmpty())
    }
}
