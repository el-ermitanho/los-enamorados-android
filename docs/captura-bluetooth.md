# Capturar lo que HryFine le dice al reloj

Sirve para descubrir órdenes que el protocolo publicado no trae. La primera meta es saber **cómo HryFine cambia la esfera** y, si se puede, **cómo sube una foto o una esfera nueva**. Android guarda todo el tráfico Bluetooth en un archivo, y `herramientas/leer-captura.py` lo descifra.

## 1. Encender el registro (una sola vez)

1. Ajustes → Acerca del teléfono → toca 7 veces **Número de compilación** para activar las Opciones de desarrollador.
2. Ajustes → Sistema → **Opciones de desarrollador** → **Registro de búsqueda HCI de Bluetooth** (en inglés, *Enable Bluetooth HCI snoop log*).
   - Si pregunta el modo, elige **Habilitado**. No elijas «Habilitado y filtrado»: ese modo corta los datos y no sirve.
3. **Apaga y vuelve a encender el Bluetooth.** El registro empieza recién ahí.

## 2. Hacer la prueba

Hazla con calma y anota la hora de cada paso. Un paso cada 15–20 segundos facilita encontrarlo después.

1. Fuerza la detención de **Los Enamorados** y de **HryFine** (Ajustes → Apps → … → Forzar detención). Así solo queda el tráfico de HryFine y la captura incluye la conexión desde cero.
2. Abre HryFine y espera a que diga que el reloj está conectado.
3. **Cambia a una esfera que el reloj ya trae.** Anota cuál (su posición en la lista o cómo se ve).
4. Espera 20 s y cambia a **otra** esfera que ya trae. Con dos cambios se ve qué byte cambia.
5. Si HryFine permite **poner una foto de fondo** o **descargar una esfera**, hazlo una vez. Usa una foto sin nada privado, por ejemplo una pared o el cielo. Anota cuánto tardó.
6. Vuelve a dejar la esfera que tenías.

## 3. Sacar el archivo

Con el celular conectado al PC por USB (con **Depuración por USB** activada en las Opciones de desarrollador):

```powershell
New-Item -ItemType Directory -Force C:\Git\los-enamorados-android\capturas
```

```powershell
adb bugreport C:\Git\los-enamorados-android\capturas\esferas.zip
```

Tarda 1–3 minutos. Sin PC: Opciones de desarrollador → **Generar informe de errores** → compartir el `.zip` y copiarlo a `capturas\`.

## 4. Apagar el registro

Vuelve a **Registro de búsqueda HCI de Bluetooth** → **Inhabilitado** y apaga y enciende el Bluetooth.

## 5. Leerlo

```powershell
python herramientas\leer-captura.py capturas\esferas.zip --volcar capturas\volcado > capturas\esferas.txt
```

- Las órdenes conocidas salen con su nombre. Las desconocidas salen como **`¿NUEVO?`**: el cambio de esfera debería ser una de ellas, a la hora que anotaste.
- Si subiste una foto, aparece un bloque grande, como «×1.200 = 240.000 bytes». En `capturas\volcado\` queda en un `.bin` para estudiar su formato.
- Con `--todo` sale cada paquete por separado, sin agrupar.

## Privacidad

La captura guarda **todo** lo que pasó por Bluetooth mientras estuvo encendida: el texto de las notificaciones que llegaron al reloj, los nombres de quien llamó y el tráfico de otros aparatos (audífonos, carro). El informe de errores trae además registros del sistema. Por eso:

- Haz la prueba rápido y apaga el registro al terminar.
- Lo que va en `capturas/` no se sube a git: la carpeta está en `.gitignore`.
- No compartas el `.zip` completo. Si hace falta pasar algo, pasa `esferas.txt` después de leerlo.
