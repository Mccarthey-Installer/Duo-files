# Dúo Files
Gestor de archivos para Android con doble panel. Versión 0.3.15 (en desarrollo).

## Copias de seguridad (.bak)
Antes de guardar en el editor o de reemplazar (copiar, mover o comprimir) se conserva lo anterior:
`archivo.bak` es el primero y `archivo~2.bak`, `archivo~3.bak`… los siguientes. No se sobrescriben
ni se borran solos. Se recuperan con «Restaurar original». Eliminar no crea respaldo.

- `app/`: interfaz (Compose), permisos y editor.
- `core/files/`: operaciones de archivos y pruebas.

Compilación: GitHub Actions (JDK 17, Gradle 8.9): `gradle :core:files:test :app:assembleRelease`.
Firma: secretos `KEYSTORE_BASE64` y `KEYSTORE_PASSWORD`. Nunca subir claves al repositorio.

Pendiente: favoritos, historial visible, papelera, miniaturas, RAR, resaltado de sintaxis
en el editor, SD/USB, servicio en primer plano, pruebas instrumentadas, targetSdk 36.
