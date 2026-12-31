# Dúo Files
Gestor de archivos para Android con doble panel. Versión 0.2.0 (en desarrollo).

- `app/`: interfaz (Compose), permisos y editor.
- `core/files/`: operaciones de archivos y pruebas.

Compilación: GitHub Actions (JDK 17, Gradle 8.9): `gradle :core:files:test :app:assembleRelease`.
Firma: secretos `KEYSTORE_BASE64` y `KEYSTORE_PASSWORD`. Nunca subir claves al repositorio.

Pendiente: favoritos, historial visible, papelera, miniaturas, RAR y extracción de ZIP, resaltado y búsqueda
en el editor, SD/USB, servicio en primer plano, pruebas instrumentadas, targetSdk 36.
