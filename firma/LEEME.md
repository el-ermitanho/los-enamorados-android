# Firma

- **Publicación (OTA de El Mazo):** la llave de publicación vive solo en los secretos de GitHub Actions; nunca en el repo.
- **Depuración:** cada equipo usa su propia llave de depuración (la que Android Studio crea en `~/.android/debug.keystore`).

Hasta el 14 dic 2026 aquí había una `debug.keystore` compartida. Como el repo es público, cualquiera podía firmar
un APK con el mismo `applicationId` y esa llave, y pasarlo por «actualización» de una instalación firmada con ella
(auditoría de seguridad del 6 dic). Se quitó. Consecuencia: un APK de depuración del PC y uno de GitHub Actions ya no
se instalan uno encima del otro; para pasar de uno a otro hay que desinstalar.

Si el celular tiene instalada una versión firmada con la llave vieja (compruébalo con
`apksigner verify --print-certs app.apk` o en «Información de la app»), instala la versión de El Mazo (llave de publicación).
