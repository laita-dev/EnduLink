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

## Cómo instalarla (Fase Beta)

EnduLink se encuentra actualmente en **fase beta abierta** tanto en **Google Play** como en **TestFlight**. Puedes consultar también la [**web del proyecto**](https://laita-dev.github.io/EnduLink/).

---

### Android (Google Play Beta)

> **Requisitos:** Android 8.0 (API 26) o superior.

1. **Únete al grupo de testers:** [groups.google.com/g/endulink-testers](https://groups.google.com/g/endulink-testers)
2. **Activa tu acceso a la beta:** [play.google.com/apps/testing/com.laitadev.endulink](https://play.google.com/apps/testing/com.laitadev.endulink)
3. **Descarga la app** desde esa misma página o directamente aquí: [play.google.com/store/apps/details?id=com.laitadev.endulink](https://play.google.com/store/apps/details?id=com.laitadev.endulink)

---

### iOS / iPadOS (TestFlight)

> **Requisitos:** iPhone o iPad con **iOS / iPadOS 16.0 o superior**.

1. Descarga **TestFlight** desde la App Store en tu iPhone o iPad.
2. **Únete a la beta aquí:** [testflight.apple.com/join/h2wHdAjP](https://testflight.apple.com/join/h2wHdAjP)
3. Pulsa **Instalar** dentro de TestFlight para recibir las actualizaciones automáticamente.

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

Copyright © 2026 Oscar Laita (`laita-dev`). Todos los derechos reservados. Consulta el archivo [LICENSE](LICENSE) para más información: las versiones oficiales publicadas en nuestros canales oficiales (Google Play y App Store / TestFlight) son de uso personal y gratuito, pero **no está permitida la copia, modificación, redistribución ni publicación en tiendas de aplicaciones** sin autorización expresa por escrito.
