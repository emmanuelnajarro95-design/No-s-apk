# Link Inspector (Android)

Aplicación Android para revisar enlaces y gestionar descargas de archivos directos.

## Funciones
- Acepta enlaces HTTPS.
- Sigue redirecciones HTTPS estándar (301, 302, 303, 307 y 308), con un límite.
- Reconoce destinos que responden directamente como archivos.
- Incluye un navegador integrado para páginas intermedias que necesitan JavaScript o interacción normal.
- Puede abrir el enlace original directamente en Google Chrome para continuar allí la navegación.
- Después de la descarga en Chrome, abre el selector de archivos Android para localizar el archivo guardado en Descargas, sin solicitar acceso general al almacenamiento.
- El usuario puede completar manualmente los pasos que el sitio muestre.
- Detecta las descargas iniciadas por una página y pide confirmación antes de guardarlas en Descargas.
- No abre ni instala APKs automáticamente.

## Límites
No evade anuncios, CAPTCHAs, páginas de verificación, sistemas de claves, inicio de sesión ni controles anti-bot. Los navegadores solo cargan la página normalmente y permiten que el usuario interactúe con ella. Android no permite que Link Inspector controle libremente los botones o verificaciones dentro de Chrome. Si el sitio no revela el destino final o no autoriza la descarga, la aplicación no puede inventarlo ni forzarlo.

## Sobre enlaces SuaUrl / Snet
SuaUrl describe enlaces con jornadas configurables, etapas y validación de accesos. Por eso un enlace puede mostrar una página intermedia en lugar de responder con un HTTP redirect directo. Link Inspector intenta inspeccionar el redirect común y, si encuentra una página, permite abrirla en el navegador integrado o en Chrome. El usuario completa los pasos normales de la web en Chrome. Al volver a Link Inspector, puede elegir el archivo que Chrome descargó usando el selector del sistema.

## Compilar
El proyecto usa Android Gradle Plugin 8.6.1, Kotlin 2.0.20 y Java 17.

Desde la carpeta `Link-Inspector`:
```bash
gradle assembleDebug
```

El APK de depuración queda en:
`app/build/outputs/apk/debug/app-debug.apk`

El workflow `.github/workflows/link-inspector-build.yml` también genera el APK como artefacto desde GitHub Actions.

## Seguridad
- Las conexiones y descargas de la app requieren HTTPS.
- Los archivos solo se descargan después de una acción del usuario y una confirmación.
- La app no instala archivos.
- Antes de abrir un APK, comprueba que proceda de una fuente oficial y confiable. Un APK descargado no es automáticamente seguro.
