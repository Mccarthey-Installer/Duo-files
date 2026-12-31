# Dúo Files
Gestor de archivos para Android con doble panel. Versión 0.1.0 (en desarrollo).

- `app/`: interfaz (Compose), permisos y editor.
- `core/files/`: operaciones de archivos y pruebas.

Compilación: GitHub Actions (JDK 17, Gradle 8.9): `gradle :core:files:test :app:assembleRelease`.
Firma: secretos `KEYSTORE_BASE64` y `KEYSTORE_PASSWORD`. Nunca subir claves al repositorio.

Pendiente: buscador, favoritos, historial, papelera, propiedades, compartir, visores, miniaturas,
ZIP/RAR, resaltado de sintaxis, búsqueda en el editor, SD/USB, servicio en primer plano, targetSdk 36.
