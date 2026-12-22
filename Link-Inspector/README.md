# Link Inspector (Android)

Aplicación Android sencilla para revisar enlaces y descargar archivos que se sirven directamente mediante redirecciones HTTP normales.

## Qué hace
- Acepta enlaces HTTPS para proteger la conexión.
- Sigue redirecciones HTTP estándar (301, 302, 303, 307 y 308), con un límite.
- Detecta si el destino final parece ser un archivo descargable.
- Si el usuario pulsa **Resolver y descargar**, descarga el archivo directo usando el gestor de descargas de Android.
- No abre ni instala APKs automáticamente.

## Qué no hace
No evade anuncios, CAPTCHAs, páginas de verificación, sistemas de claves, inicio de sesión ni controles anti-bot. Si el acortador termina en una página HTML/intermedia que exige JavaScript o interacción, la app lo informa y no intenta saltársela.

## Compilar
El proyecto usa Android Gradle Plugin 8.6.1, Kotlin 2.0.20 y Java 17.

Desde la carpeta `Link-Inspector`:
```bash
gradle assembleDebug
```

El APK de depuración queda en:
`app/build/outputs/apk/debug/app-debug.apk`

También hay un workflow de GitHub Actions en `.github/workflows/link-inspector-build.yml`. Ejecútalo desde la pestaña **Actions** para generar el APK como artefacto.

## Seguridad
- La descarga solo comienza después de que el usuario pulse el botón.
- La app no instala archivos.
- Antes de instalar cualquier APK, verifica que proceda de una fuente oficial y confiable. Un APK descargado no es automáticamente seguro.
