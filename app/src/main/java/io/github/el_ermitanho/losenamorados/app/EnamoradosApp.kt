package io.github.el_ermitanho.losenamorados.app

import android.app.Application

class EnamoradosApp : Application() {
    override fun onCreate() {
        // La migración desde la app vieja ya terminó (auditoría del 6 dic): se borra la copia que pudo quedar
        // en el almacenamiento externo, que en Android 8-10 otras apps podían leer o reemplazar.
        runCatching { java.io.File(getExternalFilesDir(null), "migracion").takeIf { it.exists() }?.deleteRecursively() }
        super.onCreate()
    }
}
