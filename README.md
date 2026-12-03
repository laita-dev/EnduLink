<p align="center">
  <img src="iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/AppIcon.png" alt="Logo EnduLink" width="128" />
</p>

# EnduLink

**Navegación trail / enduro por GPX, rutas estilo DMD2 y proyección directa a la pantalla TFT de tu moto.**

Conecta tu móvil por Wi-Fi a cuadros TFT compatibles con **EasyConn / Carbit Ride** (como Rieju Aventura 500/307, CFMoto, Voge o Benelli) y lleva el mapa directamente en el cuadro de la moto mientras el teléfono va **protegido y bloqueado en el bolsillo**. Todo sin perder tus datos móviles 4G/5G y pudiendo rodar **100 % sin cobertura o en modo avión** si descargas los mapas antes de salir.

---

## ¿Qué puedes hacer con EnduLink?

- **Mapas topo, satélite y trail listos para rodar:**
  Visualiza tus tracks GPX con fluidez en móvil, tablet o iPad, elige entre distintas capas (*IGN MTN25*, *CyclOSM*, *OpenTopoMap*, *Esri World Topo*, *Satélite* y *Carreteras*) y sigue la ruta con modos *Libre*, *Centrado* o *Rumbo arriba* con brújula suavizada y **modo noche gradual**.
- **Descarga de mapas offline:**
  Descarga regiones completas (por comunidades autónomas, países o zonas trail) o únicamente el **corredor alrededor de tu track GPX** para navegar sin gastar datos ni depender de la cobertura en montaña.
- **Navegación off-road y generador de rutas (DMD2 / BRouter / OSRM):**
  - **Generador A→B y Loops circulares:** calcula rutas punto a punto o bucles por distancia y rumbo con perfiles de carretera, curvas, trail, off-road y enduro, además de rutas multi-parada.
  - **Tracks GPX avanzados:** soporte fluido para tracks masivos (+30.000 puntos), progreso GPX detallado, perfil de altimetría, inversión de sentido y personalización de nombre/color.
  - **Alertas inteligentes en ruta:** aviso de salida de ruta con línea de regreso y enlace por carretera hasta el track, **alertas de pendiente** y **aviso de atardecer** calculado según tu posición y fecha.
  - **Grabación en vivo (`REC`):** graba tu salida con exportación a `.gpx` y marcado rápido de waypoints o incidencias (cancelas, pasos técnicos, agua, gasolineras, peligros).
- **Envío por Wi-Fi al cuadro TFT de la moto:**
  - Escanea el código QR de Carbit/EasyConn desde la app para vincular el Wi-Fi de la moto automáticamente.
  - **Renderizado H.264 independiente:** lo que haces en el móvil (zoom, menús, búsquedas) no altera la vista estable del cuadro TFT.
  - Reconexión automática al dar contacto, pausa inteligente para ahorrar batería y **Auto-Zoom dinámico por velocidad** (trialera, pista o carretera).
- **Rutas en grupo en tiempo real:**
  Crea o únete a un grupo mediante código, QR o enlace para ver a tus compañeros en el mapa y en el cuadro TFT, tanto por Internet como en red local sin cobertura.
- **HUD modular y personalización:**
  Ajustes organizados por pestañas, selector de color de acento personalizado, disposición configurable del HUD para usar con guantes y reporte de fallos integrado con diagnóstico.

---

## Cómo instalarla

Descarga siempre la última versión disponible desde [**Releases en GitHub**](https://github.com/laita-dev/EnduLink/releases) o consulta la [**página del proyecto**](https://laita-dev.github.io/EnduLink/).

---

### Android

> **Requisitos:** Android 8.0 (API 26) o superior.

1. Entra desde el móvil en [**Releases**](https://github.com/laita-dev/EnduLink/releases) y descarga el archivo **`androidApp-release.apk`** de la última versión publicada. *(Distribución en Google Play Store en preparación).*
2. Abre el archivo descargado. Si es la primera vez que instalas una app fuera de Google Play, Android te pedirá permiso para **instalar aplicaciones desconocidas** desde tu navegador o gestor de archivos; acéptalo.
3. Pulsa **Instalar** y listo.

#### Actualizaciones en Android
- **Versión de GitHub (APK):** EnduLink comprueba actualizaciones desde dentro de la app (en **Ajustes**) y descarga e inicia el instalador automáticamente.
- **Versión de tienda (Play Store):** gestionada mediante las actualizaciones nativas de Google Play.

---

### iOS / iPadOS

> **Requisitos:** iPhone o iPad con **iOS / iPadOS 16.0 o superior**. *(Distribución en App Store en curso; mientras tanto puedes instalarla mediante SideStore o Sideloadly).*
>
> **Nota importante sobre cuentas Apple gratuitas:** Las apps instaladas con un Apple ID gratuito caducan cada **7 días** (y Apple permite un máximo de 3 apps firmadas a la vez). Pasados 7 días basta con renovarla **sin perder tus tracks ni tus mapas descargados**.

#### Opción A: SideStore (sin ordenador tras la configuración inicial)
Añade la fuente oficial de EnduLink en **SideStore** para instalar y actualizar directamente desde tu iPhone o iPad:
```text
https://raw.githubusercontent.com/laita-dev/EnduLink/main/sidestore-source.json
```

#### Opción B: Sideloadly (desde Windows o Mac)
1. Descarga **`EnduLink-unsigned.ipa`** desde [**Releases**](https://github.com/laita-dev/EnduLink/releases) en tu ordenador.
2. Descarga e instala **Sideloadly** desde [sideloadly.io](https://sideloadly.io).
   - **En Windows:** instala las versiones clásicas web de **iTunes** e **iCloud para Windows** (no las de Microsoft Store) y abre iTunes una vez.
   - **En Mac:** no necesitas instalar iTunes ni iCloud por separado.
3. Conecta el iPhone o iPad por cable USB y pulsa **Confiar en este ordenador**.
4. En **Sideloadly**, selecciona tu dispositivo en **iDevice**, arrastra **`EnduLink-unsigned.ipa`**, introduce tu **Apple ID** y pulsa **Start** hasta que muestre **`Done`**.

#### Primer arranque en iOS / iPadOS (sideload)
Antes de abrir **EnduLink** por primera vez tras instalarla por SideStore/Sideloadly:
1. Activa el **Modo de desarrollador** en **Ajustes > Privacidad y seguridad > Modo de desarrollador** y reinicia si te lo pide.
2. Confía en tu certificado en **Ajustes > General > Gestión de dispositivos y VPN** (toca tu Apple ID y pulsa **Confiar**).
3. Abre **EnduLink** y concede los permisos de Ubicación (*Siempre* para rodar con el móvil en el bolsillo), Cámara (para escanear el QR de la moto o de grupo) y Red local.

---

## Arquitectura técnica

- **Kotlin Multiplatform + Compose Multiplatform** (`:shared`, `:androidApp`, `:iosApp`) con paridad funcional entre Android e iOS.
- **Networking y serialización:** Ktor, Kotlinx Coroutines y Kotlinx Serialization.
- **Proyección TFT H.264:** codificación por hardware (`MediaCodec` en Android y `VideoToolbox` en iOS) sobre protocolo TCP/AES EasyConn / Carbit.

---

## Soporte y Privacidad

- **Web y Política de Privacidad:** [laita-dev.github.io/EnduLink](https://laita-dev.github.io/EnduLink/)
- **Incidencias y sugerencias:** [GitHub Issues](https://github.com/laita-dev/EnduLink/issues) o desde **Ajustes → Soporte y Reportes** dentro de la app.
- **Contacto:** [laitaodev@gmail.com](mailto:laitaodev@gmail.com)

---

## Licencia

Copyright © 2026 Oscar Laita (`laita-dev`). Todos los derechos reservados. Consulta el archivo [LICENSE](LICENSE) para más información: las versiones oficiales publicadas en Releases son de uso personal y gratuito, pero **no está permitida la copia, modificación, redistribución ni publicación en tiendas de aplicaciones** sin autorización expresa por escrito.
