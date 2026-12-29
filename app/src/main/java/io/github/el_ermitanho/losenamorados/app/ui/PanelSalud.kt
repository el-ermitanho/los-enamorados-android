package io.github.el_ermitanho.losenamorados.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.el_ermitanho.losenamorados.app.ble.ActividadVista
import io.github.el_ermitanho.losenamorados.app.ble.Midiendo
import io.github.el_ermitanho.losenamorados.app.ble.Reloj
import io.github.el_ermitanho.losenamorados.app.protocolo.Salud
import io.github.el_ermitanho.losenamorados.app.salud.Explicar
import io.github.el_ermitanho.losenamorados.app.salud.Tono
import io.github.el_ermitanho.losenamorados.app.salud.Zona
import io.github.el_ermitanho.losenamorados.app.ui.tema.colorTono
import io.github.el_ermitanho.losenamorados.app.ui.tema.colorZona
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

private val MESES = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

private fun fechaDe(l: Salud.Lectura): String {
    val hoy = Calendar.getInstance()
    val esHoy = hoy.get(Calendar.YEAR) == l.anio && hoy.get(Calendar.MONTH) + 1 == l.mes && hoy.get(Calendar.DAY_OF_MONTH) == l.dia
    return if (esHoy) "hoy a las ${l.hora}" else "${l.dia} ${MESES.getOrElse(l.mes - 1) { "?" }} a las ${l.hora}"
}

private fun esDeHoy(momento: Long): Boolean {
    val a = Calendar.getInstance()
    val b = Calendar.getInstance().apply { timeInMillis = momento }
    return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}

@Composable
internal fun PanelSalud(
    reloj: Reloj, ajustes: Ajustes, listo: Boolean, actividad: ActividadVista?, midiendo: Midiendo?, lecturas: List<Salud.Lectura>,
) {
    val hora = remember { SimpleDateFormat("d MMM HH:mm", ES) }
    val presion = lecturas.firstOrNull { it.tipo == Salud.Medicion.PRESION && it.valor2 != null }
    val pulso = lecturas.firstOrNull { it.tipo == Salud.Medicion.PULSO }
    val zonas = ajustes.edad?.let { Explicar.zonas(it, ajustes.reposo) }

    Tarjeta("Salud") {
        // Resumen en una línea
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                Explicar.resumen(actividad?.actividad?.pasos, pulso?.valor, presion?.let { it.valor to it.valor2!! },
                    deHoy = actividad?.let { esDeHoy(it.momento) } ?: false),
                Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            )
        }

        // Pasos
        Text("Pasos", fontWeight = FontWeight.SemiBold)
        if (actividad == null) {
            Text("Todavía no hay pasos del reloj. Pulsa «Actualizar pasos» o abre HryFine: cuando sincroniza, la app también los recibe.",
                style = MaterialTheme.typography.bodySmall)
        } else {
            val a = actividad.actividad
            Text("${Explicar.miles(a.pasos)} pasos", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            Text("%.2f km  ·  %.1f kcal (por confirmar)".format(ES, a.kilometros, a.kcal), style = MaterialTheme.typography.bodyMedium)
            Text("Actualizado ${hora.format(Date(actividad.momento))}. Es lo que cuenta el reloj.", style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = reloj::pedirActividad, enabled = listo) { Text("Actualizar pasos") }

        // Presión
        HorizontalDivider()
        Text("Presión", fontWeight = FontWeight.SemiBold)
        if (presion != null) {
            val alta = presion.valor
            val baja = presion.valor2!!
            val cat = Explicar.presion(alta, baja)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("$alta/$baja", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colorTono(cat.tono))
                Text("mmHg", style = MaterialTheme.typography.bodySmall)
                Etiqueta(cat.nombre, cat.tono)
            }
            Text(cat.frase, style = MaterialTheme.typography.bodyMedium)
            Text(Explicar.queSignificaPresion(alta, baja), style = MaterialTheme.typography.bodySmall)
            Text("Medida ${fechaDe(presion)}.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Aún no hay mediciones de presión. Pulsa «Medir presión».", style = MaterialTheme.typography.bodySmall)
        }

        // Pulso
        HorizontalDivider()
        Text("Pulso", fontWeight = FontWeight.SemiBold)
        if (pulso != null) {
            val cat = Explicar.pulso(pulso.valor)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${pulso.valor}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colorTono(cat.tono))
                Text("latidos por minuto", style = MaterialTheme.typography.bodySmall)
                Etiqueta(cat.nombre, cat.tono)
            }
            Text(cat.frase, style = MaterialTheme.typography.bodyMedium)
            zonas?.let { Text(Explicar.ubicar(pulso.valor, it).frase, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
            Text("Medido ${fechaDe(pulso)}.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text("Aún no hay mediciones de pulso. Pulsa «Medir pulso».", style = MaterialTheme.typography.bodySmall)
        }

        // Medir
        if (midiendo != null) {
            var ahora by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(midiendo) { while (true) { ahora = System.currentTimeMillis(); delay(1000) } }
            val faltan = (midiendo.tipo.segundos - (ahora - midiendo.inicio) / 1000).coerceAtLeast(0)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.width(24.dp))
                Text("Midiendo ${midiendo.tipo.etiqueta.lowercase()}… $faltan s. Deja el reloj quieto en la muñeca.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedButton(onClick = reloj::detenerMedicion) { Text("Detener") }
        } else {
            FlowRow2 {
                Salud.Medicion.entries.forEach { m ->
                    Button(onClick = { reloj.medir(m) }, enabled = listo) { Text("Medir ${m.etiqueta.lowercase()}") }
                }
            }
            Text("Siéntate tranquilo y deja el reloj quieto; el resultado llega solo a los ~10 s. El oxígeno todavía no responde en este reloj.",
                style = MaterialTheme.typography.bodySmall)
        }

        // Zonas de cardio
        HorizontalDivider()
        ZonasCardio(ajustes, zonas, pulso?.valor)

        // Historial
        if (lecturas.size > 1) {
            HorizontalDivider()
            Text("Mediciones anteriores", fontWeight = FontWeight.SemiBold)
            lecturas.take(10).forEach { l ->
                val (nombre, tono) = when (l.tipo) {
                    Salud.Medicion.PRESION -> l.valor2?.let { Explicar.presion(l.valor, it).let { c -> c.nombre to c.tono } } ?: ("" to Tono.NEUTRO)
                    Salud.Medicion.PULSO -> Explicar.pulso(l.valor).let { c -> c.nombre to c.tono }
                    Salud.Medicion.OXIGENO -> "" to Tono.NEUTRO
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${l.tipo.etiqueta}: ${l.texto}", fontWeight = FontWeight.SemiBold, color = colorTono(tono))
                        Text(fechaDe(l), style = MaterialTheme.typography.bodySmall)
                    }
                    if (nombre.isNotEmpty()) Etiqueta(nombre, tono)
                }
            }
        }
        Text(Explicar.AVISO, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)

        // Borrar lo guardado
        if (lecturas.isNotEmpty() || actividad != null) {
            HorizontalDivider()
            var confirmando by rememberSaveable { mutableStateOf(false) }
            OutlinedButton(onClick = { confirmando = true }) { Text("Borrar mediciones guardadas") }
            Text("Las mediciones y los pasos se guardan en este celular. Aquí los puedes borrar.", style = MaterialTheme.typography.bodySmall)
            if (confirmando) ConfirmarBorrado(
                titulo = "¿Borrar las mediciones?",
                texto = "Se borran el pulso, la presión y los pasos guardados en la app. El reloj no se toca. No se puede deshacer.",
                boton = "Borrar",
                confirmar = { confirmando = false; reloj.borrarDatosSalud() },
                cancelar = { confirmando = false },
            )
        }
    }
}

@Composable
private fun ZonasCardio(ajustes: Ajustes, zonas: List<Zona>?, pulso: Int?) {
    var editando by rememberSaveable { mutableStateOf(false) }
    Text("Zonas de cardio", fontWeight = FontWeight.SemiBold)
    Text("Dicen qué tan fuerte está trabajando tu corazón, de la zona 1 (muy suave) a la 5 (máxima). " +
        "Sirven para saber si un ejercicio es suave, moderado o intenso.", style = MaterialTheme.typography.bodySmall)
    val edad = ajustes.edad
    when {
        editando -> Perfil(ajustes) { editando = false }
        edad == null || zonas == null -> {
            Text("Para calcular tus zonas necesito tu edad.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { editando = true }) { Text("Poner mi edad") }
        }
        else -> {
            val maximo = Explicar.pulsoMaximo(edad)
            Text("Con $edad años, tu pulso máximo estimado es $maximo lpm (fórmula de Tanaka: 208 − 0,7 × edad; " +
                "se equivoca menos que «220 − edad»)." +
                (ajustes.reposo?.let { " Como pusiste tu pulso en reposo ($it lpm), los rangos se ajustan a ti (método de Karvonen)." } ?: ""),
                style = MaterialTheme.typography.bodySmall)
            BarraZonas(zonas, pulso)
            val ubicacion = pulso?.let { Explicar.ubicar(it, zonas) }
            zonas.forEach { z -> FilaZona(z, ubicacion?.zona == z) }
            ubicacion?.let { Text("Tu último pulso: ${it.frase}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = { editando = true }) { Text("Cambiar edad o pulso en reposo") }
        }
    }
}

@Composable
private fun Perfil(ajustes: Ajustes, listo: () -> Unit) {
    var edad by rememberSaveable { mutableStateOf(ajustes.edad?.toString() ?: "") }
    var reposo by rememberSaveable { mutableStateOf(ajustes.reposo?.toString() ?: "") }
    val edadOk = Explicar.edadDe(edad)
    val reposoOk = Explicar.reposoDe(reposo)
    val reposoValido = reposo.isBlank() || reposoOk != null
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(edad, { edad = it.filter(Char::isDigit).take(3) }, label = { Text("Edad") }, singleLine = true,
            modifier = Modifier.width(100.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = edad.isNotEmpty() && edadOk == null)
        OutlinedTextField(reposo, { reposo = it.filter(Char::isDigit).take(3) }, label = { Text("Pulso en reposo") }, singleLine = true,
            modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = !reposoValido, supportingText = { Text("Opcional") })
    }
    Text("El pulso en reposo es el que tienes sentado y tranquilo (mejor recién levantado). Si no lo sabes, déjalo vacío.",
        style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { ajustes.guardarPerfil(edadOk, reposoOk); listo() }, enabled = edadOk != null && reposoValido) { Text("Guardar") }
        TextButton(onClick = listo) { Text("Cancelar") }
    }
}

/** Barra de las 5 zonas con una marca ▼ donde cae el último pulso (pegada a la izquierda si está por debajo). */
@Composable
private fun BarraZonas(zonas: List<Zona>, pulso: Int?) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val ancho = maxWidth
        Column {
            if (pulso != null) {
                val desde = zonas.first().desde
                val hasta = zonas.last().hasta
                val fraccion = ((pulso - desde).toFloat() / (hasta - desde)).coerceIn(0f, 1f)
                val x = (ancho * fraccion - 6.dp).coerceIn(0.dp, ancho - 12.dp)
                Text("▼", Modifier.offset(x = x), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                zonas.forEach { z -> Box(Modifier.weight(1f).fillMaxHeight().background(colorZona(z.numero))) }
            }
            Row(Modifier.fillMaxWidth()) {
                zonas.forEach { z ->
                    Text("Z${z.numero}\n${z.desde}", Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun FilaZona(z: Zona, resaltada: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(colorZona(z.numero)))
        Column(Modifier.weight(1f)) {
            Text("Zona ${z.numero} · ${z.nombre}" + if (resaltada) "  ← tu último pulso" else "",
                fontWeight = if (resaltada) FontWeight.Bold else FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text("${z.porcentajeDesde}–${z.porcentajeHasta} % del máximo · ${z.para}", style = MaterialTheme.typography.bodySmall)
        }
        Text("${z.desde}–${z.hasta}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------------------------------------------------------------------------------------- uso diario
