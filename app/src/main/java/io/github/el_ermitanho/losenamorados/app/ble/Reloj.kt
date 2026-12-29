package io.github.el_ermitanho.losenamorados.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import io.github.el_ermitanho.losenamorados.app.protocolo.Comandos
import io.github.el_ermitanho.losenamorados.app.protocolo.IconoApp
import io.github.el_ermitanho.losenamorados.app.protocolo.Lector
import io.github.el_ermitanho.losenamorados.app.protocolo.LimiteRitmo
import io.github.el_ermitanho.losenamorados.app.protocolo.Protocolo
import io.github.el_ermitanho.losenamorados.app.protocolo.Recibido
import io.github.el_ermitanho.losenamorados.app.protocolo.Salud
import io.github.el_ermitanho.losenamorados.app.registro.Registro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

/** En qué va la conexión con el reloj. */
sealed class Estado(val texto: String) {
    data object SinReloj : Estado("Elige tu reloj")
    data object Desconectado : Estado("Desconectado")
    data object Conectando : Estado("Conectando… (la primera vez puede tardar hasta un minuto)")
    data object Preparando : Estado("Preparando…")
    /** Conexión en espera (autoConnect): Android conecta solo cuando el reloj quede libre, sin límite de tiempo. */
    data object Esperando : Estado("Esperando al reloj… (se conecta solo cuando HryFine lo suelte)")
    data class Listo(val mtu: Int) : Estado("Conectado")
    data class Error(val mensaje: String) : Estado("Error: $mensaje")
}

/** Lo último que el reloj dijo de la actividad del día (llega cuando la app la pide o cuando sincroniza HryFine). */
data class ActividadVista(val actividad: Salud.Actividad, val momento: Long)

/** Una medición en curso. */
data class Midiendo(val tipo: Salud.Medicion, val inicio: Long)

/** Un evento que llegó mientras se medía: probablemente el resultado (formato aún por descifrar). */
data class ResultadoMedicion(val momento: Long, val tipo: String, val categoria: Int, val sub: Int, val hex: String) {
    val decimales: String get() = Salud.decimales(Protocolo.deHex(hex) ?: ByteArray(0))
    fun linea() = listOf(momento, tipo, categoria, sub, hex).joinToString("|")

    companion object {
        fun deLinea(l: String): ResultadoMedicion? = l.split("|").takeIf { it.size == 5 }?.let {
            runCatching { ResultadoMedicion(it[0].toLong(), it[1], it[2].toInt(), it[3].toInt(), it[4]) }.getOrNull()
        }
    }
}

/** Una línea de la consola: lo que se envió (→), lo que llegó (←) o una nota (·). */
data class LineaConsola(val momento: Long, val direccion: Char, val texto: String, val hex: String = "")

/**
 * Conexión BLE con el reloj por el canal de HryFine. Android hace una operación GATT a la vez, así que todas
 * pasan por [operar] (un candado y la espera de su callback). Puede convivir con HryFine: si HryFine ya está
 * conectado, Android comparte el enlace y esta app solo abre su propio canal GATT.
 */
@SuppressLint("MissingPermission") // los permisos se piden en la pantalla antes de conectar
class Reloj(contexto: Context) {
    private val ctx = contexto.applicationContext
    private val manager = ctx.getSystemService(BluetoothManager::class.java)
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val preferencias = ctx.getSharedPreferences("reloj", Context.MODE_PRIVATE)

    private val _estado = MutableStateFlow<Estado>(if (direccionGuardada() == null) Estado.SinReloj else Estado.Desconectado)
    val estado: StateFlow<Estado> = _estado.asStateFlow()
    private val _bateria = MutableStateFlow<Int?>(null)
    val bateria: StateFlow<Int?> = _bateria.asStateFlow()
    private val _info = MutableStateFlow<Map<String, String>>(emptyMap())
    val info: StateFlow<Map<String, String>> = _info.asStateFlow()
    private val _consola = MutableStateFlow<List<LineaConsola>>(emptyList())
    val consola: StateFlow<List<LineaConsola>> = _consola.asStateFlow()
    private val _musica = MutableStateFlow(preferencias.getBoolean("musica", true))
    /** Los botones de música del reloj controlan la música del celular. */
    val musica: StateFlow<Boolean> = _musica.asStateFlow()

    private val _actividad = MutableStateFlow(actividadGuardada())
    val actividad: StateFlow<ActividadVista?> = _actividad.asStateFlow()
    private val _midiendo = MutableStateFlow<Midiendo?>(null)
    val midiendo: StateFlow<Midiendo?> = _midiendo.asStateFlow()
    private val _resultados = MutableStateFlow(resultadosGuardados())
    /** Lo que llegó durante las mediciones, el más nuevo primero. */
    val resultados: StateFlow<List<ResultadoMedicion>> = _resultados.asStateFlow()
    private var medicion: Job? = null
    private val _lecturas = MutableStateFlow(lecturasGuardadas())
    /** Pulso y presión medidos por el reloj (ya descifrados), la más nueva primero. */
    val lecturas: StateFlow<List<Salud.Lectura>> = _lecturas.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private val lector = Lector()
    /** H9: más de [MAX_EVENTOS_POR_SEGUNDO] eventos por segundo no se anotan en la consola ni en el registro (los datos de salud sí se procesan). */
    private val limite = LimiteRitmo(MAX_EVENTOS_POR_SEGUNDO)
    private val candado = Mutex()
    @Volatile private var pendiente: CompletableDeferred<Pair<Int, ByteArray?>>? = null
    private var vibrando: Job? = null
    private var fallosEsperando = 0

    fun direccionGuardada(): String? = preferencias.getString("direccion", null)
    fun nombreGuardado(): String? = preferencias.getString("nombre", null)

    fun elegir(direccion: String, nombre: String?) {
        preferencias.edit().putString("direccion", direccion.uppercase()).putString("nombre", nombre).apply()
        nota("Reloj elegido: ${nombre ?: "sin nombre"} ($direccion)")
        Registro.evento("RELOJ", "elegido", "direccion" to direccion, "nombre" to nombre)
        conectar()
    }

    fun cambiarMusica(activo: Boolean) {
        _musica.value = activo
        preferencias.edit().putBoolean("musica", activo).apply()
    }

    // ------------------------------------------------------------------ conexión

    /** Conecta solo si no hay ya una conexión en curso o lista (al volver a abrir la app). */
    fun conectarSiHaceFalta() {
        when (_estado.value) {
            is Estado.Listo, Estado.Conectando, Estado.Preparando, Estado.Esperando -> return
            else -> conectar()
        }
    }

    fun conectar() {
        fallosEsperando = 0
        abrir(esperar = false)
    }

    /**
     * esperar=false: conexión directa (Android la corta a los ~30 s con el código 147 si el reloj no contesta).
     * esperar=true: autoConnect, sin límite de tiempo; conecta en cuanto el reloj se anuncie o HryFine lo suelte.
     */
    private fun abrir(esperar: Boolean) {
        val direccion = direccionGuardada() ?: run { _estado.value = Estado.SinReloj; return }
        val adaptador = manager?.adapter
        if (adaptador == null || !adaptador.isEnabled) { _estado.value = Estado.Error("Bluetooth apagado"); return }
        cerrarGatt()
        _estado.value = if (esperar) Estado.Esperando else Estado.Conectando
        nota(if (esperar) "Esperando a que $direccion esté libre…" else "Conectando con $direccion…")
        Registro.evento("CONEXION", if (esperar) "espera" else "inicio", "direccion" to direccion,
            "enlace_compartido" to conectadosAhora().any { it.address.equals(direccion, true) })
        val dispositivo = runCatching { adaptador.getRemoteDevice(direccion) }.getOrElse {
            _estado.value = Estado.Error("dirección inválida"); return
        }
        gatt = dispositivo.connectGatt(ctx, esperar, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun desconectar() {
        vibrando?.cancel()
        cerrarGatt()
        _estado.value = if (direccionGuardada() == null) Estado.SinReloj else Estado.Desconectado
        nota("Desconectado por ti")
        Registro.evento("CONEXION", "cerrada", "por" to "usuario")
    }

    private fun cerrarGatt() {
        gatt?.let { runCatching { it.disconnect() }; runCatching { it.close() } }
        gatt = null; rx = null; mtu = 23
        lector.vaciar()
        pendiente?.complete(-1 to null); pendiente = null
    }

    /** Dispositivos con los que el celular ya tiene un enlace GATT (por ejemplo por HryFine). */
    fun conectadosAhora(): List<BluetoothDevice> = runCatching { manager?.getConnectedDevices(BluetoothProfile.GATT) }.getOrNull() ?: emptyList()

    fun emparejados(): List<BluetoothDevice> = runCatching { manager?.adapter?.bondedDevices?.toList() }.getOrNull() ?: emptyList()

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, nuevo: Int) {
            alcance.launch {
                if (g != gatt) return@launch
                if (nuevo == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    fallosEsperando = 0
                    _estado.value = Estado.Preparando
                    nota("Enlace abierto; buscando servicios…")
                    delay(600) // algunos relojes necesitan un momento antes de listar servicios
                    if (!g.discoverServices()) falla("no se pudieron pedir los servicios")
                } else {
                    val antes = _estado.value
                    cerrarGatt()
                    medicion?.cancel(); _midiendo.value = null
                    val agotado = Protocolo.esTiempoAgotado(status)
                    val motivo = if (agotado) "el reloj no respondió a tiempo (código $status)" else "código $status"
                    Registro.evento("CONEXION", "cerrada", "status" to status, "estaba" to antes.texto)
                    // Registro del 24 nov: al sincronizar HryFine, Android cerró este enlace (código 22) y los
                    // reintentos directos se agotaron (147). En vez de rendirse, queda esperando con autoConnect.
                    val seguir = if (antes is Estado.Esperando) fallosEsperando++ < MAX_FALLOS_ESPERA
                        else antes is Estado.Listo || agotado
                    if (seguir) {
                        _estado.value = Estado.Esperando
                        nota("Se cerró la conexión: $motivo; quedo esperando al reloj")
                        delay(if (antes is Estado.Esperando) 5_000 else 1_500)
                        if (_estado.value != Estado.Esperando || gatt != null) return@launch // lo cancelaste o ya se reabrió
                        abrir(esperar = true)
                        return@launch
                    }
                    _estado.value = Estado.Error(motivo)
                    nota("Se cerró la conexión: $motivo")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            alcance.launch { if (g == gatt) preparar(g, status) }
        }

        override fun onMtuChanged(g: BluetoothGatt, nuevo: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = nuevo
            pendiente?.complete(status to null)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pendiente?.complete(status to null)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            pendiente?.complete(status to null)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, valor: ByteArray, status: Int) {
            pendiente?.complete(status to valor)
        }

        @Deprecated("Android 12 o anterior")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < 33) pendiente?.complete(status to c.value)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, valor: ByteArray) {
            val copia = valor.copyOf()
            alcance.launch { llego(c, copia) }
        }

        @Deprecated("Android 12 o anterior")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                val copia = c.value?.copyOf() ?: return
                alcance.launch { llego(c, copia) }
            }
        }
    }

    private suspend fun preparar(g: BluetoothGatt, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) return falla("no se pudieron leer los servicios (código $status)")
        val arbol = g.services.joinToString("\n") { s ->
            s.uuid.toString() + "\n" + s.characteristics.joinToString("\n") { c -> "   " + c.uuid + " " + propiedades(c.properties) }
        }
        nota("Servicios del reloj:\n$arbol")
        Registro.evento("GATT", "servicios", "lista" to g.services.joinToString(" ") { it.uuid.toString().take(8) })

        val servicio = g.getService(Protocolo.SERVICIO) ?: g.getService(Protocolo.SERVICIO_NORDIC)
            ?: return falla("este reloj no tiene el canal de HryFine (6E400001…)")
        rx = servicio.getCharacteristic(Protocolo.RX)
            ?: servicio.characteristics.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 }
        val tx = servicio.getCharacteristic(Protocolo.TX)
            ?: servicio.characteristics.firstOrNull { it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 }
        if (rx == null || tx == null) return falla("faltan las características RX/TX")

        operar("MTU") { g.requestMtu(247) }
        if (g != gatt) return // se desconectó mientras tanto
        nota("MTU: $mtu (cada envío lleva hasta ${mtu - 3} bytes)")
        if (!avisos(g, tx)) return if (g == gatt) falla("el reloj no aceptó los avisos de TX") else Unit

        g.getService(Protocolo.BATERIA)?.getCharacteristic(Protocolo.NIVEL_BATERIA)?.let { c ->
            leer(g, c)?.firstOrNull()?.let { _bateria.value = it.toInt() and 0xFF }
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) avisos(g, c)
        }
        g.getService(Protocolo.INFO)?.let { s ->
            val datos = LinkedHashMap<String, String>()
            for ((uuid, nombre) in Protocolo.CAMPOS_INFO) {
                val c = s.getCharacteristic(uuid) ?: continue
                leer(g, c)?.let { v -> Protocolo.textoLegible(v)?.let { datos[nombre] = it } }
            }
            _info.value = datos
        }
        if (g != gatt) return // el reloj se fue mientras se leían batería e info: no marcar «Conectado»
        _estado.value = Estado.Listo(mtu)
        nota("Listo. Batería: ${_bateria.value?.let { "$it %" } ?: "?"}  ${_info.value.entries.joinToString("  ") { "${it.key}: ${it.value}" }}")
        Registro.evento("CONEXION", "lista", "mtu" to mtu, "bateria" to _bateria.value, "info" to _info.value.toString())
    }

    private fun falla(mensaje: String) {
        _estado.value = Estado.Error(mensaje)
        nota("Error: $mensaje")
        Registro.evento("CONEXION", "error", "mensaje" to mensaje)
    }

    private suspend fun avisos(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        if (!g.setCharacteristicNotification(c, true)) return false
        val d = c.getDescriptor(Protocolo.CCCD) ?: return true // sin CCCD: algunos relojes avisan igual
        val valor = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val r = operar("avisos ${c.uuid.toString().take(8)}") {
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, valor) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") run { d.value = valor; g.writeDescriptor(d) }
        }
        return r?.first == BluetoothGatt.GATT_SUCCESS
    }

    private suspend fun leer(g: BluetoothGatt, c: BluetoothGattCharacteristic): ByteArray? =
        operar("leer ${c.uuid.toString().take(8)}") { g.readCharacteristic(c) }?.takeIf { it.first == BluetoothGatt.GATT_SUCCESS }?.second

    /** Ejecuta una operación GATT y espera su callback (máximo 5 s). */
    private suspend fun operar(que: String, accion: () -> Boolean): Pair<Int, ByteArray?>? = candado.withLock {
        val espera = CompletableDeferred<Pair<Int, ByteArray?>>()
        pendiente = espera
        val aceptada = runCatching(accion).getOrElse { Registro.error("GATT", it, "operacion" to que); false }
        val r = if (aceptada) withTimeoutOrNull(5_000) { espera.await() } else null
        pendiente = null
        if (r == null) Registro.evento("GATT", "sin respuesta", "operacion" to que, "aceptada" to aceptada)
        r
    }

    // ------------------------------------------------------------------ enviar

    /** Envía una trama ya armada, partida según la MTU. Devuelve false si no hay conexión o falla. */
    suspend fun enviar(trama: ByteArray, que: String): Boolean {
        val g = gatt; val c = rx
        if (g == null || c == null || _estado.value !is Estado.Listo) { nota("No conectado: no se envió «$que»"); return false }
        agregar(LineaConsola(System.currentTimeMillis(), '→', que, Protocolo.hex(trama)))
        Registro.evento("ENVIO", que, "bytes" to Protocolo.hex(trama).take(120))
        val tipo = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        for (trozo in Protocolo.trozos(trama, mtu - 3)) {
            val r = operar("escribir $que") {
                if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, trozo, tipo) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") run { c.writeType = tipo; c.value = trozo; g.writeCharacteristic(c) }
            }
            if (r?.first != BluetoothGatt.GATT_SUCCESS) { nota("Falló el envío de «$que»"); return false }
        }
        return true
    }

    fun lanzar(que: String, trama: ByteArray) { alcance.launch { enviar(trama, que) } }

    fun vibrar() = lanzar("vibrar", Comandos.buscar(true))

    /** El motor vibra ~1,5 s por pulso: para vibrar más tiempo se repite cada 0,85 s y al final se detiene. */
    fun vibrarDurante(segundos: Int) {
        vibrando?.cancel()
        vibrando = alcance.launch {
            val fin = SystemClock.elapsedRealtime() + segundos * 1000L
            try {
                while (SystemClock.elapsedRealtime() < fin) {
                    if (!enviar(Comandos.buscar(true), "vibrar")) break
                    delay(850)
                }
            } finally {
                withContext(NonCancellable) { enviar(Comandos.buscar(false), "dejar de vibrar") }
            }
        }
    }

    fun sincronizarHora() {
        val c = Calendar.getInstance()
        lanzar("hora", Comandos.hora(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND)))
    }

    /** Como HryFine: primero los interruptores de avisos, luego el mensaje. */
    fun mensaje(texto: String, icono: IconoApp) {
        alcance.launch {
            if (enviar(Comandos.interruptoresAvisos(), "interruptores de avisos")) enviar(Comandos.mensaje(texto, icono), "mensaje")
        }
    }

    fun limpiarConsola() { _consola.value = emptyList() }

    // ------------------------------------------------------------------ salud

    /** Pide al reloj los pasos del día (experimental: 05/06 sin datos, como se vio en la sincronización de HryFine). */
    fun pedirActividad() = lanzar("pedir actividad", Salud.pedirActividad())

    /** Empieza una medición; se detiene sola al cumplir su tiempo. Lo que llegue mientras tanto se guarda. */
    fun medir(tipo: Salud.Medicion) {
        if (_midiendo.value != null) return
        medicion = alcance.launch {
            if (!enviar(Salud.medir(tipo, true), "medir ${tipo.etiqueta.lowercase()}")) return@launch
            _midiendo.value = Midiendo(tipo, System.currentTimeMillis())
            nota("Midiendo ${tipo.etiqueta.lowercase()}: deja el reloj quieto en la muñeca (${tipo.segundos} s)")
            Registro.evento("MEDICION", "inicio", "tipo" to tipo.name)
            try {
                delay(tipo.segundos * 1000L)
            } finally {
                withContext(NonCancellable) {
                    if (_midiendo.value != null) enviar(Salud.medir(tipo, false), "detener ${tipo.etiqueta.lowercase()}")
                    _midiendo.value = null
                    Registro.evento("MEDICION", "fin", "tipo" to tipo.name)
                }
            }
        }
    }

    fun detenerMedicion() { medicion?.cancel() }

    fun borrarResultados() {
        _resultados.value = emptyList()
        preferencias.edit().remove("resultados").apply()
    }

    /** Borra las lecturas de pulso y presión, los pasos y los datos sin descifrar (H10). Lo que dice el reloj no se toca. */
    fun borrarDatosSalud() {
        guardado?.cancel()
        _lecturas.value = emptyList()
        _actividad.value = null
        _resultados.value = emptyList()
        preferencias.edit().remove("lecturas").remove("actividad").remove("resultados").apply()
        nota("Datos de salud borrados")
        Registro.evento("SALUD", "borrados")
    }

    /**
     * «Olvidar reloj / borrar datos» (H10): desconecta, borra la dirección del reloj, sus datos de salud y la
     * consola, y deja la app como recién instalada (pide elegir reloj). No quita el emparejamiento de Android
     * (eso se hace en Ajustes → Bluetooth).
     */
    fun olvidarReloj() {
        vibrando?.cancel()
        medicion?.cancel(); _midiendo.value = null
        cerrarGatt()
        borrarDatosSalud()
        preferencias.edit().remove("direccion").remove("nombre").apply()
        _bateria.value = null
        _info.value = emptyMap()
        _consola.value = emptyList()
        _estado.value = Estado.SinReloj
        Registro.evento("RELOJ", "olvidado")
    }

    // Las escrituras a preferencias se agrupan (H9): un evento marca «hay que guardar» y una sola escritura
    // sale un segundo después con todo lo pendiente, en vez de una por evento.
    private var guardado: Job? = null

    private fun guardarPronto() {
        if (guardado?.isActive == true) return
        guardado = alcance.launch { delay(RETRASO_GUARDADO_MS); guardarYa() }
    }

    /** Guarda ahora lo pendiente (se llama al salir de la app para no perder el último segundo). */
    fun guardarYa() {
        guardado?.cancel()
        val editor = preferencias.edit()
        _actividad.value?.let { editor.putString("actividad", "${it.actividad.pasos}|${it.actividad.metros}|${it.actividad.calorias}|${it.momento}") }
        if (_lecturas.value.isNotEmpty()) editor.putString("lecturas", _lecturas.value.joinToString("\n") {
            listOf(it.tipo.name, it.anio, it.mes, it.dia, it.segundos, it.valor, it.valor2 ?: "").joinToString("|")
        })
        if (_resultados.value.isNotEmpty()) editor.putString("resultados", _resultados.value.joinToString("\n") { it.linea() })
        editor.apply()
    }

    private var descartadasSalud = 0

    private fun salud(e: Recibido.Evento, anotar: Boolean) {
        Salud.actividadDe(e.categoria, e.sub, e.datos)?.let { a ->
            val vista = ActividadVista(a, System.currentTimeMillis())
            _actividad.value = vista
            guardarPronto()
            if (anotar) {
                nota("Actividad: ${a.pasos} pasos, ${a.metros} m")
                Registro.evento("SALUD", "actividad", "pasos" to a.pasos, "metros" to a.metros, "tercero" to a.calorias)
            }
        }
        // Solo lecturas válidas (rango, fecha) y que no estén ya; las inválidas se descartan (H2).
        val analisis = Salud.analizar(e.categoria, e.sub, e.datos)
        if (analisis.descartadas > 0) {
            descartadasSalud += analisis.descartadas
            nota("Descartadas ${analisis.descartadas} lecturas con valor o fecha imposibles (${descartadasSalud} en total desde que abriste la app)")
        }
        // Sin filtrar por clave: una lectura falsa que llegó antes con la misma marca de tiempo no bloquea a la real;
        // `combinar` quita las repetidas y se queda con la última en llegar.
        val validas = analisis.validas
        val nuevas = validas.filter { l -> _lecturas.value.none { it == l } }
        if (nuevas.isNotEmpty()) {
            val conflictos = nuevas.count { l -> _lecturas.value.any { it.clave == l.clave } }
            _lecturas.update { Salud.combinar(it, nuevas) }
            guardarPronto()
            if (conflictos > 0) nota("$conflictos lecturas con la misma hora y otro valor: se usa la última")
            if (anotar) nuevas.forEach { l ->
                nota("${l.tipo.etiqueta}: ${l.texto} (${l.hora})")
                Registro.evento("SALUD", "lectura", "tipo" to l.tipo.name, "valor" to l.texto, "hora" to l.hora)
            }
            // Llegó el resultado de lo que se estaba midiendo: no hace falta esperar el resto del tiempo.
            if (nuevas.any { it.tipo == _midiendo.value?.tipo }) medicion?.cancel()
        }
        val m = _midiendo.value ?: return
        if (Salud.esRuido(e.categoria, e.sub)) return
        val r = ResultadoMedicion(System.currentTimeMillis(), m.tipo.etiqueta, e.categoria, e.sub, Protocolo.hex(e.datos))
        _resultados.update { (listOf(r) + it).take(MAX_RESULTADOS) }
        guardarPronto()
        if (anotar) Registro.evento("MEDICION", "dato", "tipo" to m.tipo.name, "evento" to "%02X/%02X".format(e.categoria, e.sub),
            "hex" to r.hex, "decimal" to r.decimales)
    }

    private fun actividadGuardada(): ActividadVista? = preferencias.getString("actividad", null)?.split("|")
        ?.takeIf { it.size == 4 }?.let { p ->
            runCatching { ActividadVista(Salud.Actividad(p[0].toLong(), p[1].toLong(), p[2].toLong()), p[3].toLong()) }.getOrNull()
        }

    /** Lo guardado se vuelve a validar: si una versión anterior dejó un dato imposible, no vuelve a la pantalla. */
    private fun lecturasGuardadas(): List<Salud.Lectura> =
        Salud.combinar(emptyList(), preferencias.getString("lecturas", null)?.lines()?.mapNotNull { l ->
            val p = l.split("|")
            runCatching {
                Salud.Lectura(Salud.Medicion.valueOf(p[0]), p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5].toInt(), p[6].toIntOrNull())
            }.getOrNull()
        } ?: emptyList())

    private fun resultadosGuardados(): List<ResultadoMedicion> =
        preferencias.getString("resultados", null)?.lines()?.mapNotNull { ResultadoMedicion.deLinea(it) } ?: emptyList()

    // ------------------------------------------------------------------ recibir

    private fun llego(c: BluetoothGattCharacteristic, valor: ByteArray) {
        // Un aviso que ya estaba en cola cuando se olvidó el reloj (o se cerró el enlace) no debe volver a guardar datos.
        if (gatt == null || direccionGuardada() == null) return
        if (c.uuid == Protocolo.NIVEL_BATERIA) {
            valor.firstOrNull()?.let { _bateria.value = it.toInt() and 0xFF }
            nota("Batería: ${_bateria.value} %")
            return
        }
        for (r in lector.agregar(valor)) {
            // H9: lo caro (consola, registro) tiene tope por segundo; los datos de salud no, porque una sincronización
            // de historial real manda muchas tramas seguidas y ya tienen tope por evento y por tipo.
            val anotar = limite.permite()
            if (!anotar && limite.primerDescarteDeLaVentana()) nota("Demasiados avisos del reloj por segundo: no se anotan los que sobran")
            if (anotar) {
                agregar(LineaConsola(System.currentTimeMillis(), '←', r.describir(), Protocolo.hex(r.bytes)))
                Registro.evento("RECIBIDO", r.javaClass.simpleName.lowercase(), "que" to r.describir(), "bytes" to Protocolo.hex(r.bytes).take(120))
                if (r is Recibido.Evento && r.categoria == Protocolo.CAT_CONTROL && _musica.value) boton(r.sub)
            }
            // H2: un evento con la suma mala no se usa como dato de salud (llegó corrupto o es falso).
            if (r is Recibido.Evento && r.sumaBien) salud(r, anotar)
        }
    }

    /** Botones de la pantalla de música del reloj → teclas multimedia del celular. */
    private fun boton(sub: Int) {
        val tecla = when (Protocolo.teclaDe(sub)) {
            Protocolo.Tecla.PAUSA -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            Protocolo.Tecla.ANTERIOR -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            Protocolo.Tecla.SIGUIENTE -> KeyEvent.KEYCODE_MEDIA_NEXT
            null -> return
        }
        val audio = ctx.getSystemService(AudioManager::class.java) ?: return
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
        nota("Música: ${Protocolo.nombre(Protocolo.CAT_CONTROL, sub)}")
    }

    private fun nota(texto: String) = agregar(LineaConsola(System.currentTimeMillis(), '·', texto))

    private fun agregar(l: LineaConsola) = _consola.update { (it + l).takeLast(MAX_LINEAS) }

    companion object {
        const val MAX_LINEAS = 400
        const val MAX_RESULTADOS = 40
        /** Eventos del reloj que se anotan por segundo en consola y registro; el resto no. */
        const val MAX_EVENTOS_POR_SEGUNDO = 100
        /** Espera para agrupar las escrituras a preferencias. */
        const val RETRASO_GUARDADO_MS = 1_000L
        /** Fallos seguidos estando en espera antes de mostrar el error (cada uno espera 5 s). */
        const val MAX_FALLOS_ESPERA = 20

        fun propiedades(p: Int): String = buildList {
            if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("leer")
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("escribir")
            if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("escribir-sin-respuesta")
            if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("avisa")
            if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("indica")
        }.joinToString(",", "[", "]")
    }
}
