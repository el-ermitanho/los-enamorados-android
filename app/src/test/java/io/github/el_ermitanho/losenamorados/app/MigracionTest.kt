package io.github.el_ermitanho.losenamorados.app

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MigracionTest {

    private fun dir(): File = Files.createTempDirectory("migra").toFile()

    private fun File.escribir(rel: String, texto: String) =
        File(this, rel).apply { parentFile?.mkdirs(); writeText(texto) }

    @Test fun `sin LISTO no toca nada`() {
        val origen = dir().apply { escribir("files/datos.json", "{}") }
        val destino = dir()
        assertEquals(0, Migracion.importarDesde(origen, destino))
        assertFalse(File(destino, "files/datos.json").exists())
        assertTrue(File(origen, "files/datos.json").exists())
    }

    @Test fun `copia files, prefs y base, y borra la carpeta de migracion`() {
        val origen = dir().apply {
            escribir("files/datos.json", "viejo")
            escribir("files/fotos/a.jpg", "foto")
            escribir("shared_prefs/ajustes.xml", "<map/>")
            escribir("databases/app.db", "base")
            escribir(Migracion.LISTO, "20261204-2130")
        }
        val destino = dir().apply {
            escribir("files/datos.json", "nuevo")
            escribir("databases/app.db-wal", "wal de la base nueva")
        }
        assertEquals(4, Migracion.importarDesde(origen, destino))
        assertEquals("viejo", File(destino, "files/datos.json").readText())
        assertEquals("foto", File(destino, "files/fotos/a.jpg").readText())
        assertEquals("<map/>", File(destino, "shared_prefs/ajustes.xml").readText())
        assertEquals("base", File(destino, "databases/app.db").readText())
        assertFalse("el -wal sobrante corrompería la base", File(destino, "databases/app.db-wal").exists())
        assertFalse(origen.exists())
    }

    @Test fun `no reimporta el mismo id aunque la carpeta no se haya podido borrar`() {
        val destino = dir()
        val primera = dir().apply { escribir("files/datos.json", "viejo"); escribir(Migracion.LISTO, "id-1") }
        Migracion.importarDesde(primera, destino)
        File(destino, "files/datos.json").writeText("usado en la app nueva")
        val repetida = dir().apply { escribir("files/datos.json", "viejo"); escribir(Migracion.LISTO, "id-1") }
        assertEquals(0, Migracion.importarDesde(repetida, destino))
        assertEquals("usado en la app nueva", File(destino, "files/datos.json").readText())
    }

    @Test fun `quita claves de preferencias que no deben viajar`() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="root_uri">content://tree/primary%3ANovelas</string>
                <float name="playback_speed" value="1.25" />
                <boolean name="otra" value="true" />
            </map>
        """.trimIndent()
        val limpio = Migracion.sinClaves(xml, setOf("root_uri", "otra"))
        assertFalse("root_uri" in limpio)
        assertFalse("otra" in limpio)
        assertTrue("playback_speed" in limpio)
    }
}
