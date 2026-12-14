package io.github.el_ermitanho.losenamorados.app.protocolo

/**
 * Límite de ritmo (auditoría H9): un reloj (o algo que se haga pasar por él) puede mandar cientos de avisos por
 * segundo y cada uno acaba en la consola, el registro y las preferencias. Deja pasar hasta [maxPorSegundo]
 * eventos por ventana de [ventanaMs] y descarta el resto. Sin Android: se prueba en la JVM.
 *
 * [ahora] devuelve milisegundos de un reloj monótono.
 */
class LimiteRitmo(
    private val maxPorSegundo: Int = 20,
    private val ventanaMs: Long = 1_000,
    private val ahora: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    init { require(maxPorSegundo > 0 && ventanaMs > 0) }

    private var inicio = Long.MIN_VALUE
    private var contados = 0
    private var descartadosEnVentana = 0

    /** Descartados en total desde que se creó. */
    var descartados = 0L
        private set

    /** true si este evento cabe; false si hay que descartarlo. */
    fun permite(): Boolean {
        val t = ahora()
        if (inicio == Long.MIN_VALUE || t - inicio >= ventanaMs || t < inicio) {
            inicio = t; contados = 0; descartadosEnVentana = 0
        }
        if (contados < maxPorSegundo) { contados++; return true }
        descartados++; descartadosEnVentana++
        return false
    }

    /** true solo en el primer descarte de cada ventana: sirve para avisar una vez sin inundar la consola. */
    fun primerDescarteDeLaVentana(): Boolean = descartadosEnVentana == 1
}
