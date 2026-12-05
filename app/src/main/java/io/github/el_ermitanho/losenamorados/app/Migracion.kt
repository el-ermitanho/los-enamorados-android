package io.github.el_ermitanho.losenamorados.app

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Migración única desde la app vieja (otro applicationId, firmada con la llave de debug).
 *
 * `migrar-apps.bat` (en mazo-android/herramientas) saca con `run-as` una copia de
 * `/data/data/<paquete viejo>/` y la deja en `getExternalFilesDir("migracion")` de esta app,
 * con las carpetas `files/`, `shared_prefs/` y `databases/` y, al final, el archivo `LISTO`.
 *
 * Al arrancar (en Application.onCreate, ANTES de que nada lea preferencias o abra la base),
 * se copian esas carpetas al almacenamiento privado y se borra la carpeta de migración.
 * Sin `LISTO` no se hace nada (copia a medias). El id de `LISTO` se anota en
 * `files/migracion.hecha` para no volver a importar si la carpeta no se pudo borrar.
 */
object Migracion {
    const val CARPETA = "migracion"
    const val LISTO = "LISTO"
    const val HECHA = "migracion.hecha"
    private val SUBCARPETAS = listOf("files", "shared_prefs", "databases")

    /** Devuelve cuántos archivos se importaron (0 si no había nada que migrar). */
    fun importar(ctx: Context, quitarClaves: Map<String, Set<String>> = emptyMap()): Int = try {
        val origen = ctx.getExternalFilesDir(CARPETA)
        if (origen == null) 0 else importarDesde(origen, ctx.dataDir, quitarClaves).also {
            if (it > 0) Log.i("Migracion", "Importados $it archivos de la app vieja")
        }
    } catch (e: Exception) {
        // Nunca impedir que la app abra por culpa de la migración.
        Log.e("Migracion", "No se pudo importar", e)
        0
    }

    /**
     * Lógica pura (probada en JVM). [destino] es el dataDir de la app.
     * [quitarClaves]: por archivo de preferencias (sin .xml), claves que no deben viajar
     * (p. ej. permisos de carpetas SAF, que no pasan de una app a otra).
     */
    fun importarDesde(origen: File, destino: File, quitarClaves: Map<String, Set<String>> = emptyMap()): Int {
        val listo = File(origen, LISTO)
        if (!listo.isFile) return 0
        val id = listo.readText().trim().ifEmpty { "sin-id" }
        val hecha = File(destino, "files/$HECHA")
        if (hecha.isFile && hecha.readText().trim() == id) {
            origen.deleteRecursively()
            return 0
        }

        var n = 0
        for (sub in SUBCARPETAS) {
            val desde = File(origen, sub)
            if (!desde.isDirectory) continue
            val hacia = File(destino, sub)
            // La base de la app vieja reemplaza entera a la nueva: un -wal/-shm sobrante
            // de la base nueva corrompería la importada.
            if (sub == "databases") hacia.deleteRecursively()
            desde.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(desde)
                if (rel.path.split('/', '\\').any { it == ".." }) return@forEach
                val d = File(hacia, rel.path)
                d.parentFile?.mkdirs()
                f.copyTo(d, overwrite = true)
                n++
            }
        }
        for ((nombre, claves) in quitarClaves) {
            val xml = File(destino, "shared_prefs/$nombre.xml")
            if (xml.isFile) xml.writeText(sinClaves(xml.readText(), claves))
        }
        hecha.parentFile?.mkdirs()
        hecha.writeText(id)
        origen.deleteRecursively()
        return n
    }

    /** Quita de un XML de SharedPreferences las entradas con esos nombres. */
    fun sinClaves(xml: String, claves: Set<String>): String = claves.fold(xml) { acc, clave ->
        val c = Regex.escape(clave)
        acc.replace(Regex("""\s*<(\w+) name="$c"(?:[^>]*/>|[^>]*>.*?</\1>)""", RegexOption.DOT_MATCHES_ALL), "")
    }
}
