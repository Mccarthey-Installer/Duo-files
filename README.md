# Dúo Files
Gestor de archivos para Android con doble panel. Versión 0.3.36 (en desarrollo).

## Eliminar y abrir
Eliminar intenta con todo lo seleccionado, comprueba en disco y lista lo que no se pudo borrar y el motivo.
Al tocar un archivo se abre. ZIP, JAR, APKS, APKM, XAPK, AAR, WAR y CBZ se exploran sin extraer
(también uno dentro de otro). RAR, 7z, TAR y GZ se abren con otra aplicación si hay una instalada.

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
