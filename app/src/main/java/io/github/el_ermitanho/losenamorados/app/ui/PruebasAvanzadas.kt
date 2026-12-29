package io.github.el_ermitanho.losenamorados.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.el_ermitanho.losenamorados.app.ble.LineaConsola
import io.github.el_ermitanho.losenamorados.app.ble.Reloj
import io.github.el_ermitanho.losenamorados.app.ble.ResultadoMedicion
import io.github.el_ermitanho.losenamorados.app.protocolo.Clima
import io.github.el_ermitanho.losenamorados.app.protocolo.Comandos
import io.github.el_ermitanho.losenamorados.app.protocolo.IconoApp
import io.github.el_ermitanho.losenamorados.app.protocolo.Protocolo
import io.github.el_ermitanho.arcanos.ui.Arcanos
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
internal fun CabeceraAvanzadas(abiertas: Boolean, cambiar: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = cambiar),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Herramientas avanzadas (para Claude)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(if (abiertas) "▲ Cerrar" else "▼ Abrir", color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.labelLarge)
            }
            Text("Sirve para que Claude pruebe órdenes nuevas en el reloj y vea lo que responde; no necesitas usarlo. " +
                "Aquí están el mensaje y la llamada de prueba, el clima a mano, las órdenes en código y la consola.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
internal fun PruebasAvanzadas(reloj: Reloj, listo: Boolean) {
    var texto by rememberSaveable { mutableStateOf("Hola desde Los Enamorados ★") }
    var icono by rememberSaveable { mutableStateOf(IconoApp.SMS) }
    var menuIcono by remember { mutableStateOf(false) }
    var quien by rememberSaveable { mutableStateOf("Mamá") }

    Tarjeta("Mensaje y llamada de prueba") {
        Text("Comprueban que el reloj muestra avisos. Los avisos reales del celular todavía no se reenvían.",
            style = MaterialTheme.typography.bodySmall)
        val bytes = Comandos.textoParaReloj(texto, Comandos.MAX_BYTES_MENSAJE).size
        OutlinedTextField(texto, { texto = it }, label = { Text("Mensaje") }, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("${texto.length} de ~${Comandos.CARACTERES_EN_PANTALLA} caracteres que caben en pantalla · $bytes bytes · sin emojis") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                TextButton(onClick = { menuIcono = true }) { Text("Ícono: ${icono.etiqueta}") }
                DropdownMenu(expanded = menuIcono, onDismissRequest = { menuIcono = false }) {
                    IconoApp.entries.forEach { i -> DropdownMenuItem(text = { Text(i.etiqueta) }, onClick = { icono = i; menuIcono = false }) }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { reloj.mensaje(texto, icono) }, enabled = listo && texto.isNotBlank()) { Text("Enviar mensaje") }
        }

        HorizontalDivider()
        OutlinedTextField(quien, { quien = it }, label = { Text("Llamada de prueba: quién llama") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { reloj.lanzar("llamada", Comandos.llamada(quien, true)) }, enabled = listo) { Text("Simular llamada") }
            OutlinedButton(onClick = { reloj.lanzar("colgar", Comandos.llamada(quien, false)) }, enabled = listo) { Text("Colgar") }
        }
    }
}

@Composable
internal fun ClimaAMano(reloj: Reloj, listo: Boolean) {
    var clima by rememberSaveable { mutableStateOf(Clima.NUBLADO) }
    var menuClima by remember { mutableStateOf(false) }
    var temperatura by rememberSaveable { mutableStateOf("18") }
    var ciudad by rememberSaveable { mutableStateOf("Mi ciudad") }
    Tarjeta("Clima a mano") {
        Text("Envía un clima inventado para ver cómo lo muestra el reloj. El clima real ya se envía solo desde la tarjeta de arriba.",
            style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                TextButton(onClick = { menuClima = true }) { Text(clima.etiqueta) }
                DropdownMenu(expanded = menuClima, onDismissRequest = { menuClima = false }) {
                    Clima.entries.forEach { c -> DropdownMenuItem(text = { Text(c.etiqueta) }, onClick = { clima = c; menuClima = false }) }
                }
            }
            OutlinedTextField(temperatura, { temperatura = it.filter { ch -> ch.isDigit() || ch == '-' }.take(3) }, label = { Text("°C") },
                singleLine = true, modifier = Modifier.width(80.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(ciudad, { ciudad = it }, label = { Text("Ciudad") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Button(onClick = {
            val t = temperatura.toIntOrNull() ?: 0
            val c = Calendar.getInstance()
            reloj.lanzar("clima a mano", Comandos.clima(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), clima, t - 4, t + 4, t, ciudad))
        }, enabled = listo) { Text("Enviar clima a mano") }
    }
}

@Composable
internal fun OrdenEnCodigo(reloj: Reloj, listo: Boolean) {
    var categoria by rememberSaveable { mutableStateOf("02") }
    var sub by rememberSaveable { mutableStateOf("0B") }
    var datos by rememberSaveable { mutableStateOf("01") }
    Tarjeta("Enviar una orden en código (avanzado)") {
        Text("Cada cosa que el reloj sabe hacer (vibrar, poner la hora…) es una orden: unos pocos números en código " +
            "hexadecimal. Aquí Claude te puede pedir que envíes una orden que todavía no tiene botón, para ver si el reloj la " +
            "entiende; lo que responda aparece en la consola. Si nadie te pidió un código, no lo necesitas. " +
            "(Por ejemplo 02 · 0B · 01 hace vibrar el reloj.)", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(categoria, { categoria = it.uppercase().take(2) }, label = { Text("Categoría") }, singleLine = true, modifier = Modifier.width(110.dp))
            OutlinedTextField(sub, { sub = it.uppercase().take(2) }, label = { Text("Subcomando") }, singleLine = true, modifier = Modifier.width(120.dp))
        }
        OutlinedTextField(datos, { datos = it.uppercase() }, label = { Text("Datos") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val cat = categoria.toIntOrNull(16)
        val sc = sub.toIntOrNull(16)
        val bytes = Protocolo.deHex(datos)
        val trama = if (cat != null && sc != null && bytes != null) Protocolo.trama(cat, sc, bytes) else null
        Text(trama?.let { "Se enviará: ${Protocolo.hex(it)}  (${Protocolo.nombre(cat!!, sc!!)})" } ?: "Revisa los valores hexadecimales.",
            style = Arcanos.estilos.codigo)
        Button(onClick = { trama?.let { reloj.lanzar("a mano ${Protocolo.nombre(cat!!, sc!!)}", it) } }, enabled = listo && trama != null) { Text("Enviar orden") }
    }
}

@Composable
internal fun DatosSinDescifrar(resultados: List<ResultadoMedicion>, borrar: () -> Unit) {
    val hora = remember { SimpleDateFormat("d MMM HH:mm", ES) }
    Tarjeta("Datos de mediciones sin descifrar") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lo que mandó el reloj durante una medición y la app aún no entiende (por ejemplo el oxígeno).",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = borrar) { Text("Borrar") }
        }
        resultados.take(12).forEach { r ->
            Column(Modifier.padding(vertical = 2.dp)) {
                Text("${hora.format(Date(r.momento))} · ${r.tipo} · evento %02X/%02X".format(r.categoria, r.sub), style = MaterialTheme.typography.bodySmall)
                Text(r.decimales, style = Arcanos.estilos.codigo, fontWeight = FontWeight.SemiBold)
                Text(r.hex, style = Arcanos.estilos.codigo)
            }
        }
    }
}

@Composable
internal fun Consola(lineas: List<LineaConsola>, limpiar: () -> Unit, copiar: () -> Unit) {
    val formato = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Tarjeta("Consola") {
        Text("Todo lo que la app envía al reloj (→) y lo que el reloj responde (←). Si algo no funciona, pulsa «Copiar» y pégaselo a Claude.",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = copiar) { Text("Copiar") }
            TextButton(onClick = limpiar) { Text("Limpiar") }
        }
        if (lineas.isEmpty()) Text("Sin actividad.", style = MaterialTheme.typography.bodySmall)
        lineas.takeLast(120).asReversed().forEach { l ->
            Column(Modifier.padding(vertical = 2.dp)) {
                Text("${formato.format(Date(l.momento))} ${l.direccion} ${l.texto}", style = MaterialTheme.typography.bodySmall,
                    color = when (l.direccion) {
                        '→' -> MaterialTheme.colorScheme.primary
                        '←' -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurface
                    })
                if (l.hex.isNotEmpty()) Text(l.hex, style = Arcanos.estilos.codigo)
            }
        }
    }
}
