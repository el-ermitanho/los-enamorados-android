package io.github.el_ermitanho.losenamorados.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.el_ermitanho.losenamorados.app.ble.Buscador
import io.github.el_ermitanho.losenamorados.app.ble.Encontrado
import io.github.el_ermitanho.losenamorados.app.ble.Estado
import io.github.el_ermitanho.losenamorados.app.ble.Reloj
import io.github.el_ermitanho.losenamorados.app.clima.OpenMeteo
import io.github.el_ermitanho.losenamorados.app.clima.ServicioClima
import io.github.el_ermitanho.losenamorados.app.clima.VistaClima
import io.github.el_ermitanho.losenamorados.app.protocolo.Clima
import io.github.el_ermitanho.losenamorados.app.salud.Tono
import io.github.el_ermitanho.losenamorados.app.ui.tema.colorTono
import io.github.el_ermitanho.losenamorados.app.ui.tema.EstilosEnamorados
import io.github.el_ermitanho.arcanos.ui.Arcanos
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class Acciones(
    val pedirPermisos: () -> Unit,
    val elegir: () -> Unit,
    val cancelarEleccion: () -> Unit,
    val elegido: (String, String?) -> Unit,
    val buscar: () -> Unit,
    val conectar: () -> Unit,
    val copiarConsola: () -> Unit,
    /** Pide el permiso de ubicación aproximada y, si lo dan, activa el clima automático. */
    val usarUbicacion: () -> Unit,
)

internal val ES = Locale.forLanguageTag("es")

/**
 * Pantalla única. De arriba abajo: reloj, clima, salud y lo útil del día a día; al final, plegadas, las herramientas
 * de diagnóstico que usa Claude para descubrir órdenes nuevas.
 */
@Composable
fun Enamorados(
    reloj: Reloj,
    buscador: Buscador,
    clima: ServicioClima,
    ajustes: Ajustes,
    permisos: Boolean,
    eligiendo: Boolean,
    cercanos: List<Encontrado>,
    acciones: Acciones,
) {
    val estado by reloj.estado.collectAsState()
    val bateria by reloj.bateria.collectAsState()
    val info by reloj.info.collectAsState()
    val consola by reloj.consola.collectAsState()
    val musica by reloj.musica.collectAsState()
    val actividad by reloj.actividad.collectAsState()
    val midiendo by reloj.midiendo.collectAsState()
    val resultados by reloj.resultados.collectAsState()
    val lecturas by reloj.lecturas.collectAsState()
    val encontrados by buscador.encontrados.collectAsState()
    val buscando by buscador.buscando.collectAsState()
    val vistaClima by clima.vista.collectAsState()
    val listo = estado is Estado.Listo
    PantallaSegura(activa = estado !is Estado.SinReloj || lecturas.isNotEmpty() || actividad != null)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Encabezado() }
            if (!permisos) item { Permisos(acciones.pedirPermisos) }
            // Sin reloj elegido siempre se muestra la elección (el estado sí lo vigila la pantalla).
            if (eligiendo || estado is Estado.SinReloj) {
                item { Eleccion(cercanos, encontrados, buscando, permisos, reloj.direccionGuardada() != null, acciones) }
            } else {
                item { TarjetaReloj(reloj, ajustes, estado, bateria, info, acciones) }
                item { TarjetaClima(vistaClima, clima, listo, acciones.usarUbicacion) }
                item { PanelSalud(reloj, ajustes, listo, actividad, midiendo, lecturas.sortedByDescending { it.orden }) }
                item { UsarElReloj(reloj, listo, musica) }
                item { CabeceraAvanzadas(ajustes.avanzadas) { ajustes.cambiarAvanzadas(!ajustes.avanzadas) } }
                if (ajustes.avanzadas) {
                    item { PruebasAvanzadas(reloj, listo) }
                    item { ClimaAMano(reloj, listo) }
                    item { OrdenEnCodigo(reloj, listo) }
                    if (resultados.isNotEmpty()) item { DatosSinDescifrar(resultados, reloj::borrarResultados) }
                    item { Consola(consola, reloj::limpiarConsola, acciones.copiarConsola) }
                }
            }
        }
    }
}

@Composable
private fun Encabezado() {
    Column {
        Text("VI · Los Enamorados", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text("Tu celular y tu reloj, conversando directo.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Tarjeta(titulo: String, contenido: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            contenido()
        }
    }
}

/** Etiqueta de color con el estado de una lectura («Normal», «Alta, etapa 1»…). */
@Composable
internal fun Etiqueta(texto: String, tono: Tono) {
    val color = colorTono(tono)
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f)) {
        Text(texto, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), color = color,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Permisos(pedir: () -> Unit) {
    Tarjeta("Falta un permiso") {
        Text("Para encontrar el reloj y hablarle, Android pide el permiso de «Dispositivos cercanos» " +
            "(en Android 11 o anterior se llama «Ubicación»). La app no guarda ni envía tu ubicación.")
        Button(onClick = pedir) { Text("Dar permiso") }
    }
}

@Composable
private fun Eleccion(
    fijos: List<Encontrado>, cerca: List<Encontrado>, buscando: Boolean, permisos: Boolean, puedeCancelar: Boolean, acciones: Acciones,
) {
    var manual by rememberSaveable { mutableStateOf("") }
    val todos = (fijos + cerca).groupBy { it.direccion }.map { (_, mismos) ->
        mismos.first().copy(
            canalHryFine = mismos.any { it.canalHryFine },
            senal = mismos.firstNotNullOfOrNull { it.senal },
            nombre = mismos.firstNotNullOfOrNull { it.nombre },
            origen = mismos.joinToString(", ") { it.origen },
        )
    }.sortedWith(Buscador.ORDEN)
    Tarjeta("Elige tu reloj") {
        Text("El reloj aparece como «Smartwatch». Su dirección de datos (BLE) es la que termina distinto a la de llamadas: " +
            "la ves en el menú «À propos / Acerca de» del reloj. Si HryFine está conectado, el reloj sale en «conectado ahora».",
            style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = acciones.buscar, enabled = permisos && !buscando) { Text(if (buscando) "Buscando…" else "Buscar cerca") }
            if (buscando) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.width(24.dp)) }
            if (puedeCancelar) { Spacer(Modifier.weight(1f)); TextButton(onClick = acciones.cancelarEleccion) { Text("Cancelar") } }
        }
        if (todos.isEmpty()) Text(if (buscando) "Buscando aparatos…" else "Nada todavía.", style = MaterialTheme.typography.bodySmall)
        todos.forEach { e ->
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().clickable { acciones.elegido(e.direccion, e.nombre) }.padding(vertical = 8.dp)) {
                Text((e.nombre ?: "Sin nombre") + if (e.canalHryFine) "  ★ canal HryFine" else "",
                    fontWeight = if (e.canalHryFine) FontWeight.Bold else FontWeight.Normal)
                Text(e.direccion + "  ·  " + e.origen + (e.senal?.let { "  ·  señal $it dBm" } ?: ""),
                    style = Arcanos.estilos.codigo)
            }
        }
        HorizontalDivider()
        OutlinedTextField(
            value = manual, onValueChange = { manual = it.uppercase().take(17) },
            label = { Text("O escribe la dirección") }, placeholder = { Text("AA:BB:CC:DD:EE:FF") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        )
        val valida = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(manual)
        Button(onClick = { acciones.elegido(manual, null) }, enabled = valida && permisos) { Text("Usar esta dirección") }
    }
}

/** Diálogo de confirmación para lo que borra datos: nada se borra con un solo toque. */
@Composable
internal fun ConfirmarBorrado(titulo: String, texto: String, boton: String, confirmar: () -> Unit, cancelar: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancelar,
        title = { Text(titulo) },
        text = { Text(texto) },
        confirmButton = { TextButton(onClick = confirmar) { Text(boton, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = cancelar) { Text("Cancelar") } },
    )
}

/**
 * Mientras haya un reloj elegido o datos de salud guardados, la ventana de la actividad lleva FLAG_SECURE (H10): sin
 * capturas de pantalla ni vista previa en «recientes» con el pulso y la presión, sin importar cuánto se haya desplazado la lista.
 */
@Composable
private fun PantallaSegura(activa: Boolean) {
    val contexto = LocalContext.current
    DisposableEffect(contexto, activa) {
        val ventana = (contexto as? android.app.Activity)?.window
        if (activa) ventana?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { ventana?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
private fun TarjetaReloj(reloj: Reloj, ajustes: Ajustes, estado: Estado, bateria: Int?, info: Map<String, String>, acciones: Acciones) {
    Tarjeta(reloj.nombreGuardado() ?: "Reloj") {
        Text(estado.texto + (bateria?.let { "  ·  batería $it %" } ?: ""), fontWeight = FontWeight.SemiBold,
            color = if (estado is Estado.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(reloj.direccionGuardada() ?: "", style = Arcanos.estilos.codigo)
        if (info.isNotEmpty()) Text(info.entries.joinToString("  ·  ") { "${it.key}: ${it.value}" }, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (estado) {
                Estado.Esperando -> OutlinedButton(onClick = reloj::desconectar) { Text("Cancelar") }
                is Estado.Listo, Estado.Conectando, Estado.Preparando -> OutlinedButton(onClick = reloj::desconectar) { Text("Desconectar") }
                else -> Button(onClick = acciones.conectar) { Text("Conectar") }
            }
            TextButton(onClick = acciones.elegir) { Text("Cambiar de reloj") }
        }
        var confirmando by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { confirmando = true }) { Text("Olvidar reloj y borrar datos", color = MaterialTheme.colorScheme.error) }
        if (confirmando) ConfirmarBorrado(
            titulo = "¿Olvidar el reloj?",
            texto = "Se desconecta, se borra la dirección del reloj, sus mediciones de salud, los pasos, la consola y tu edad y pulso en reposo. " +
                "No quita el emparejamiento de Android (eso se hace en Ajustes → Bluetooth). No se puede deshacer.",
            boton = "Olvidar y borrar",
            confirmar = { confirmando = false; reloj.olvidarReloj(); ajustes.guardarPerfil(null, null); acciones.elegir() },
            cancelar = { confirmando = false },
        )
    }
}

// ---------------------------------------------------------------------------------------------- clima

@Composable
private fun TarjetaClima(v: VistaClima, servicio: ServicioClima, listo: Boolean, usarUbicacion: () -> Unit) {
    val hora = remember { SimpleDateFormat("HH:mm", ES) }
    var cambiando by rememberSaveable { mutableStateOf(false) }
    var ciudad by rememberSaveable { mutableStateOf("") }
    Tarjeta("Clima" + (v.lugar?.let { " en ${it.nombre}" } ?: "") + if (v.automatico) "  📍" else "") {
        val c = v.clima
        if (c != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(OpenMeteo.emoji(c.codigo), style = EstilosEnamorados.emoji)
                Column {
                    Text("${c.actual.roundToInt()} °C", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    Text(OpenMeteo.descripcion(c.codigo), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text("Hoy: mínima ${c.minima.roundToInt()} °C · máxima ${c.maxima.roundToInt()} °C", fontWeight = FontWeight.SemiBold)
            Text((v.lugar?.descripcion ?: "") + "  ·  actualizado a las ${hora.format(Date(v.momento))}",
                style = MaterialTheme.typography.bodySmall)
        } else if (!v.cargando && v.error == null) {
            Text("Todavía no hay clima. Pulsa «Actualizar» (necesita internet).", style = MaterialTheme.typography.bodyMedium)
        }
        if (v.cargando) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Trayendo el clima…", style = MaterialTheme.typography.bodySmall)
        }
        v.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        if (v.opciones.isNotEmpty()) {
            Text("¿Cuál de estas?", fontWeight = FontWeight.SemiBold)
            v.opciones.forEach { l ->
                Text(l.descripcion, Modifier.fillMaxWidth().clickable { servicio.elegir(l); cambiando = false }.padding(vertical = 8.dp))
            }
            TextButton(onClick = servicio::cancelarOpciones) { Text("Cancelar") }
        } else if (cambiando) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ciudad, { ciudad = it }, label = { Text("Ciudad") }, placeholder = { Text("Medellín") },
                    singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { servicio.buscarCiudad(ciudad); cambiando = false }, enabled = ciudad.isNotBlank()) { Text("Buscar") }
            }
            TextButton(onClick = { cambiando = false }) { Text("Cancelar") }
        }

        FlowRow2 {
            Button(onClick = servicio::enviar, enabled = listo && c != null) { Text("Enviar al reloj") }
            OutlinedButton(onClick = servicio::actualizar, enabled = !v.cargando) { Text("Actualizar") }
            if (!v.automatico) OutlinedButton(onClick = usarUbicacion, enabled = !v.cargando) { Text("📍 Usar mi ubicación") }
            if (!cambiando && v.opciones.isEmpty()) TextButton(onClick = { cambiando = true }) { Text(if (v.automatico) "Elegir ciudad a mano" else "Cambiar ciudad") }
        }
        if (v.automatico) Text("Automático: la ciudad sale de la ubicación aproximada del celular (se revisa cada vez que se actualiza el clima).",
            style = MaterialTheme.typography.bodySmall)
        Text(
            (if (v.enviadoAlReloj > 0) "Enviado al reloj a las ${hora.format(Date(v.enviadoAlReloj))}. " else "") +
                "Se envía solo al conectar el reloj y cada 3 horas mientras siga conectado.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("En el reloj, el clima aparece en su pantalla de clima (desliza) o en las esferas que lo muestran.",
            style = MaterialTheme.typography.bodySmall)
        Text("Datos: Open-Meteo.", style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowRow2(contenido: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { contenido() }
}

// ---------------------------------------------------------------------------------------------- salud

@Composable
private fun UsarElReloj(reloj: Reloj, listo: Boolean, musica: Boolean) {
    Tarjeta("Usar el reloj") {
        if (!listo) Text("Conecta el reloj para usar estos botones.", style = MaterialTheme.typography.bodySmall)
        Text("¿No encuentras el reloj? Hazlo vibrar.", style = MaterialTheme.typography.bodyMedium)
        FlowRow2 {
            Button(onClick = reloj::vibrar, enabled = listo) { Text("Vibrar") }
            Button(onClick = { reloj.vibrarDurante(5) }, enabled = listo) { Text("Vibrar 5 s") }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Poner en el reloj la hora del celular.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = reloj::sincronizarHora, enabled = listo) { Text("Poner la hora") }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Botones de música", fontWeight = FontWeight.SemiBold)
                Text("En la pantalla de música del reloj, «anterior», «siguiente» y «pausa» controlan la música del celular.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = musica, onCheckedChange = reloj::cambiarMusica)
        }
    }
}

// ---------------------------------------------------------------------------------------------- avanzadas
