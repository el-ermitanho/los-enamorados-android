package io.github.el_ermitanho.losenamorados.app.registro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistroTest {
    @Test fun `linea legible y sin secretos`() {
        val l = Registro.linea(0L, "GEMINI", "consulta", listOf(
            "modelo" to "gemini-3.5-flash", "clave" to "AIzaSECRETA", "apiKey" to "x", "km" to 12.345, "vacio" to null, "texto" to "a | b\nc",
        ))
        val partes = l.split(" | ")
        assertEquals("GEMINI", partes[1]); assertEquals("consulta", partes[2])
        assertTrue(l.contains("modelo=gemini-3.5-flash"))
        assertTrue(l.contains("clave=***")); assertTrue(l.contains("apiKey=***"))
        assertTrue(!l.contains("AIza"))
        assertTrue(l.contains("km=12,35"))
        assertTrue(!l.contains("vacio"))
        assertTrue(l.contains("texto=a / b ⏎ c"))
    }

    @Test fun `corta valores largos`() {
        val l = Registro.linea(0L, "X", "y", listOf("t" to "a".repeat(1000)))
        assertTrue(l.contains("…(1000)")); assertTrue(l.length < 400)
    }

    @Test fun `donde fallo apunta a la app`() {
        val e = RuntimeException("x")
        assertTrue(Registro.dondeFallo(e)!!.contains("RegistroTest.kt"))
    }

    @Test fun `oculta tokens aunque la clave no lo diga`() {
        val pat = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrst" // 52, base32
        val l = Registro.linea(0L, "AZURE", "error", listOf(
            "mensaje" to "fallo con $pat", "url" to "Authorization: Basic OnBhdHNlY3JldG8xMjM0NTY3OA==",
        ))
        assertTrue(!l.contains(pat)); assertTrue(!l.contains("OnBhdHNl"))
        assertTrue(l.contains("mensaje=fallo con ***"))
        assertEquals("proyecto Banco_de_Occidente #75779", Registro.ocultarSecretos("proyecto Banco_de_Occidente #75779"))
    }

    @Test fun `el logcat de Enviar registro tambien se tapa`() {
        val pat = "abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrst" // 52, base32
        val logcat = "12-06 10:00:01.000 D/Red(123): intento con $pat y Authorization: Bearer abcdefghijklmnop12345678"
        val tapado = Registro.ocultarSecretos(logcat)
        assertTrue(!tapado.contains(pat)); assertTrue(!tapado.contains("abcdefghijklmnop12345678"))
        assertTrue(tapado.contains("intento con ***"))
        assertEquals("12-06 10:00:01.000 D/Red(123): conectado", Registro.ocultarSecretos("12-06 10:00:01.000 D/Red(123): conectado"))
    }

    // Tokens de GitHub y claves sk-: armados por partes (nunca literales con forma de clave real).
    @Test fun `tapa tokens de GitHub y claves sk`() {
        val ghp = "gh" + "p_" + "A1b2C3d4".repeat(5)
        val pat = "github" + "_pat_" + "x".repeat(60)
        val sk = "s" + "k-ant-" + "y".repeat(30)
        val texto = "token=$ghp pat=$pat clave=$sk fin"
        val limpio = Registro.ocultarSecretos(texto)
        org.junit.Assert.assertFalse(limpio, limpio.contains(ghp) || limpio.contains(pat) || limpio.contains(sk))
        org.junit.Assert.assertTrue(limpio.endsWith("fin"))
    }
}
