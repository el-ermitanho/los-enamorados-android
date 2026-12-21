## Interfaz (Arcanos UI)

- La interfaz sigue **Arcanos UI v1**. El tema viene del submódulo `tema/arcanos-ui`; no se edita ahí ni se copia.
- Nada de colores ni tamaños de texto a mano: `MaterialTheme.colorScheme`, `MaterialTheme.typography`, `Arcanos.colores`, `Arcanos.estilos`, `ArcanosEspacios`. Lo propio de la app va en `ui/tema/`, usando los tokens.
- `Text()` sin estilo ya es `bodyLarge` (16). `bodySmall` solo para metadatos.
- Un botón principal por pantalla; explicaciones de máximo 2 líneas visibles; lo largo, plegado.
- Antes del PR: `bash tema/arcanos-ui/plantilla-app/revisar-tema.sh` y capturas en claro y oscuro, al 100 % y al 130 % de letra.
