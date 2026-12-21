package io.github.el_ermitanho.losenamorados.app.ui.tema

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import io.github.el_ermitanho.arcanos.ui.Arcanos
import io.github.el_ermitanho.losenamorados.app.salud.Tono

@Composable
fun colorTono(tono: Tono): Color {
    val oscuro = isSystemInDarkTheme()
    return when (tono) {
        Tono.BIEN -> if (oscuro) Color(0xFF8FD694) else Color(0xFF2E7D32)
        Tono.OJO -> if (oscuro) Color(0xFFFFC870) else Color(0xFF8A5A00)
        Tono.ALERTA -> if (oscuro) Color(0xFFFF8A80) else Color(0xFFC62828)
        Tono.NEUTRO -> MaterialTheme.colorScheme.onSurface
    }
}

@Composable
fun colorZona(numero: Int): Color = when (numero) {
    1 -> Color(0xFF8FA6D8)
    2 -> Color(0xFF6BAF73)
    3 -> Color(0xFFE8C04A)
    4 -> Arcanos.colores.durazno
    else -> Color(0xFFD9534F)
}
