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

    @Test fun `oculta claves de Google y tokens largos pero no hashes`() {
        val google = "AIza" + "SyEJEMPLOfalso" + "x".repeat(21) // AIza + 35
        val largo = "A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5A1b2C3d4E5wxyz" // 84 alfanuméricos
        assertEquals(39, google.length); assertEquals(84, largo.length)
        assertEquals("***", Registro.ocultarSecretos(google))
        assertEquals("***", Registro.ocultarSecretos(largo))
        assertEquals("clave=*** fin", Registro.ocultarSecretos("clave=$google fin"))
        val l = Registro.linea(0L, "GOOGLE", "error", listOf("mensaje" to "falla con $google y despues $largo"))
        assertTrue(l.endsWith("mensaje=falla con *** y despues ***"))
        assertTrue(!l.contains("AIza")); assertTrue(!l.contains("A1b2C3d4E5"))
        // Lo que NO es un secreto debe quedar intacto.
        val sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" // hash en hex de 64 caracteres (El Mazo)
        assertEquals(64, sha256.length)
        for (limpio in listOf(
            sha256,
            "huella $sha256 verificada",
            "proyecto Banco_de_Occidente #75779 sumó 1234567890 en 2026-12-06 (v1.2.3)",
            "bearer corto",
            "Authorization: Bearer abc123",
            "Basic 1234",
            "código ABCD-EFGH-JKLM-NPQR",
            "AIza corta",
        )) assertEquals(limpio, Registro.ocultarSecretos(limpio))
    }
}
