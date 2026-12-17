package io.github.el_ermitanho.losenamorados.app.protocolo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Límite de eventos por segundo (auditoría H9). */
class LimiteRitmoTest {
    private var t = 0L

    @Test fun `deja pasar hasta el maximo y descarta el resto de la ventana`() {
        val l = LimiteRitmo(5, ahora = { t })
        assertEquals(5, (1..100).count { l.permite() })
        assertEquals(95L, l.descartados)
    }

    @Test fun `la ventana siguiente vuelve a dejar pasar`() {
        val l = LimiteRitmo(3, ahora = { t })
        repeat(10) { l.permite() }
        t = 999
        assertFalse(l.permite())
        t = 1_000
        assertTrue(l.permite())
        assertEquals(2, (1..5).count { l.permite() }) // ya gastó 1 de 3 en esta ventana
    }

    @Test fun `avisa solo del primer descarte de cada ventana`() {
        val l = LimiteRitmo(1, ahora = { t })
        assertTrue(l.permite())
        assertFalse(l.permite()); assertTrue(l.primerDescarteDeLaVentana())
        assertFalse(l.permite()); assertFalse(l.primerDescarteDeLaVentana())
        t = 2_000
        assertTrue(l.permite())
        assertFalse(l.permite()); assertTrue(l.primerDescarteDeLaVentana())
    }

    @Test fun `un reloj que retrocede no deja la cuenta pegada`() {
        val l = LimiteRitmo(1, ahora = { t })
        t = 5_000; assertTrue(l.permite()); assertFalse(l.permite())
        t = 100; assertTrue(l.permite())
    }
}
