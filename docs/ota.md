# Publicación OTA

El paquete Android de Los Enamorados es `io.github.el_ermitanho.losenamorados.app`. Cambiarlo crea una
identidad distinta: Android no migra automáticamente la instalación ni sus datos anteriores.

Al hacer push a `main`, GitHub Actions ejecuta las pruebas, construye y verifica el APK firmado,
lo publica en la Release pública de El Ermitaño y actualiza únicamente la entrada de Los Enamorados en
[`versions.json`](https://el-ermitanho.github.io/versions.json).

- APK estable: <https://github.com/el-ermitanho/el-ermitanho.github.io/releases/download/los-enamorados-ultima/los-enamorados.apk>
- `versionCode` se genera en CI a partir del conteo de commits; `versionName` sigue siendo manual.
- Los builds locales de `release` quedan sin firmar si no se configura `RELEASE_KEYSTORE_PATH`.

## Secretos de Actions

Configurar en el repositorio de Los Enamorados, sin poner sus valores en el código:

- `RELEASE_KEYSTORE_BASE64`
- `RELEASE_KEYSTORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`
- `PAGES_PUSH_TOKEN`

La clave de release debe ser la misma en todas las publicaciones de esta aplicación. No la
regeneres ni la reemplaces; no se incluye ningún keystore ni contraseña en el repositorio.
`PAGES_PUSH_TOKEN` debe tener permiso `Contents: Read and write` únicamente sobre
`el-ermitanho/el-ermitanho.github.io`. En Settings → Actions → General, habilita `Read and write`
para `GITHUB_TOKEN` en el repositorio de la app.
