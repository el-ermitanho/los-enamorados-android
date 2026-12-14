package io.github.el_ermitanho.losenamorados.app.protocolo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cabeceras mentirosas en el lector (auditoría H3). El reloj de la prueba lo mueve la prueba, no el tiempo real. */
class LectorCabeceraFalsaTest {
    private fun h(s: String) = Protocolo.deHex(s)!!
    private var t = 0L
    private fun lector() = Lector(ahora = { t })

    private val buena = "FD 00 05 25 02 12 00 0E 01"

    @Test fun `cabecera que nunca se completa se suelta a los 2 s y no tapa lo que viene`() {
        val l = lector()
        assertTrue(l.agregar(h("DF 0F 00 00 01 02")).isEmpty()) // dice 3 844 bytes
        assertEquals(6, l.pendientes)
        t = 1_500
        assertTrue(l.agregar(h("03")).isEmpty()) // aún dentro de los 2 s
        t = 2_500
        val r = l.agregar(h(buena))
        assertTrue(r.any { it is Recibido.Respuesta && it.sumaBien })
        assertEquals(0, l.pendientes)
    }

    @Test fun `sin tiempo cumplido la trama partida se sigue esperando`() {
        val l = lector()
        l.agregar(h("DF 00 06 01"))
        t = 1_900
        val e = l.agregar(h("0C 01 0D 00 01 01")).single() as Recibido.Evento
        assertTrue(e.sumaBien)
    }

    @Test fun `trama completa por una cabecera falsa que se traga una buena se resincroniza`() {
        // Cabecera falsa DF 00 0F (largo 15 → total 19) seguida de una trama buena de 9 bytes y relleno.
        val l = lector()
        val r = l.agregar(h("DF 00 0F 00 $buena AA BB CC D0 00 00"))
        val respuestas = r.filterIsInstance<Recibido.Respuesta>()
        assertEquals(1, respuestas.size)
        assertTrue(respuestas.single().sumaBien)
    }

    @Test fun `cabecera falsa repetida no bloquea el lector`() {
        val l = lector()
        repeat(10) {
            t += 3_000
            l.agregar(h("DF 0F 00 00 01"))
        }
        t += 3_000
        assertTrue(l.agregar(h(buena)).any { it is Recibido.Respuesta && it.sumaBien })
    }

    @Test fun `trama con suma mala sin nada dentro se entrega marcada`() {
        val r = lector().agregar(h("FD 00 05 99 02 12 00 0E 01")).single()
        assertTrue(!r.sumaBien)
    }
}
