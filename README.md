# DeBelingo Music TV

App **nativa para Android TV** (APK, no web) que lee una lista de artistas de
Firebase Realtime Database y reproduce sus canciones más recientes de YouTube
Music. Incluye un panel web interno para dar de alta, editar y borrar artistas.

![Captura del prototipo en un emulador Android TV](docs/screenshot-tv.png)

> **Estado:** prototipo funcional (**v0.5.5**). La TV ya lee artistas, busca en
> YouTube Music, resuelve el audio y lo reproduce con Media3/ExoPlayer. **Cola
> sin tope de los últimos 2 años naturales** (año actual + anterior), ordenada
> por novedad (`QueueBuilder`, construida con artistas en paralelo), **salto
> automático**, **modo secuencial** + **botón «Aleatorio»** (aleatorio entre
> todas), **minutero** (progreso, tiempo transcurrido y restante), **fondo con
> un fragmento del videoclip en bucle** (mudo y atenuado), **Pausa**,
> **Siguiente**, **«No me gusta» con deshacer y pantalla de descartados**,
> **botón «Salir»** para cerrar la app y **auto-actualización** desde GitHub
> Releases (botón «Actualizar»). La TV usa
> las `songs` precomputadas por el cron; artistas secuenciales
> (`Semaphore(1)`) con timeout por artista para la Mi Box de 2 GB.

---

## Cómo funciona

```
┌─────────────────────┐        escribe         ┌──────────────────────┐
│  Panel web (React)  │ ─────────────────────► │  Firebase RTDB       │
│  login email/pass   │   /artists/{id}        │  solo lectura en TV  │
└─────────────────────┘                        └──────────┬───────────┘
                                                          │ REST (GET)
                                              ┌───────────▼───────────┐
                                              │  Android TV (APK)     │
                                              │  Compose + Media3     │
                                              │  NewPipeExtractor     │
                                              └───────────┬───────────┘
                                                          │ búsqueda + stream
                                              ┌───────────▼───────────┐
                                              │  YouTube Music        │
                                              └───────────────────────┘
```

- **La TV solo lee.** No usa el SDK de Firebase ni `google-services.json`:
  consulta `/artists.json` por HTTPS.
- **La web es el único punto de escritura**, protegido con Firebase Auth
  (email/contraseña).
- **Sin backend propio.** La TV habla directamente con YouTube Music a través
  de [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
- **Buscador de canales sin backend.** El panel busca canales con instancias
  públicas de [Invidious](https://invidious.io/) (o con la API oficial si
  defines `VITE_YOUTUBE_API_KEY`). No hay que copiar enlaces a mano.

## Estructura del repo

```
debelingo-music-tv/
├── android/                 App Android TV (Kotlin, Compose, Media3)
│   ├── app/src/main/java/com/debelingo/musictv/
│   │   ├── MainActivity.kt        UI del prototipo
│   │   ├── ArtistsRepository.kt   lectura REST de Firebase
│   │   ├── QueueBuilder.kt        ventana 2 años naturales, sin tope, orden por fecha
│   │   ├── YtMusic.kt             búsqueda y resolución de audio
│   │   ├── Innertube.kt           fecha de publicación por canción
│   │   ├── SinglesAndEps.kt       shelf «Singles y EPs» (solo cron; la TV NO lo scrapea, ver abajo)
│   │   ├── OkHttpDownloader.kt    Downloader de NewPipe sobre OkHttp
│   │   ├── UpdateChecker.kt       auto-actualización: GitHub Releases API
│   │   ├── UpdateManager.kt       descarga APK + instalación (PackageInstaller)
│   │   └── DemoArtists.kt         artistas de ejemplo en builds debug
│   └── gradle/                    wrapper de Gradle 8.9
├── web/                     Panel de administración (Vite + React + TS)
│   └── src/
│       ├── components/            Login, buscador de canales, formularios
│       ├── lib/artists.ts         CRUD y parseo de enlaces
│       ├── lib/channels.ts        búsqueda de canales (Invidious/YouTube API)
│       └── firebase.ts            configuración pública
├── firebase/                Reglas y configuración de despliegue
├── docs/                    Captura del prototipo
├── LICENSE                  GPL-3.0
└── README.md
```

## Base de datos

Cada artista se guarda en `/artists/{pushId}`:

```json
{
  "name": "Daft Punk",
  "browseId": "UCRr1xG_2WIDs18a6cIiCxeA",
  "url": "https://music.youtube.com/channel/UCRr1xG_2WIDs18a6cIiCxeA",
  "addedAt": 1765000000000,
  "updatedAt": 1765000000000
}
```

- `name` es lo único obligatorio.
- `browseId` (canal `UC…`) o `url` son opcionales pero **muy recomendables**:
  evitan que la TV confunda al artista con un homónimo.
- La app tolera datos antiguos con `artist` o `channelId`, y también valores
  string sueltos (`"Daft Punk"`).
- Las reglas permiten leer a cualquiera y escribir solo a usuarios
  autenticados (`firebase/database.rules.json`).

## Puesta en marcha

### 1. Firebase

El proyecto ya apunta a `musicarecienteverbena`. Si usas otro:

1. Crea el proyecto y una Realtime Database.
2. Copia la configuración web en `web/src/firebase.ts`.
3. Copia la URL de la base de datos en `android/.../ArtistsRepository.kt`.
4. En **Authentication → Sign-in method**, activa **Email/Password**.
5. En **Authentication → Users**, crea el usuario del panel (no hay registro
   público).
6. Publica las reglas:

   ```bash
   npm i -g firebase-tools
   firebase login
   cd firebase
   firebase use --add          # elige tu proyecto
   firebase deploy --only database
   ```

### 2. Panel web

```bash
cd web
pnpm install        # o npm install
pnpm dev            # http://localhost:5173
pnpm build          # genera dist/
```

Para publicarlo en Firebase Hosting:

```bash
cd firebase
firebase deploy --only hosting
```

El panel permite:

- **Buscar canales por nombre y elegir el correcto con un clic.** Se guarda su
  ID `UC…` para que la TV no tenga que adivinar entre homónimos.
- Añadir artistas a mano pegando el enlace del canal de YouTube Music o su ID.
- Editar y borrar artistas.
- Ver cuántos están completos (con ID/enlace) y cuántos van solo por nombre.

Enlaces aceptados: `https://music.youtube.com/channel/UC…`,
`https://www.youtube.com/@artista`, cualquier URL de YouTube, o el ID `UC…`
pegado directamente.

#### Buscador de canales

La búsqueda no necesita clave ni backend: usa instancias públicas de
[Invidious](https://invidious.io/) con CORS y prueba varias si la primera falla.
Los canales `- Topic` (catálogo de YouTube Music) se muestran primero y se
guardan con el nombre limpio del artista.

Si prefieres la API oficial, define `VITE_YOUTUBE_API_KEY` (YouTube Data API v3)
antes de compilar; se intentará primero y, si falla, se usará Invidious. También
puedes fijar una instancia concreta con
`VITE_INVIDIOUS_INSTANCE=https://tu-instancia`. Si el buscador no está
disponible, el formulario **«Añadir a mano»** sigue funcionando.

### 3. APK para Android TV

Requisitos: JDK 17 y Android SDK 35 (Android Studio Ladybug o superior).

```bash
cd android
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Instalación en la TV Box por ADB (recomendado):

```bash
# En la Mi Box: Ajustes → Información → pulsar 7 veces "Compilación"
# Ajustes → Preferencias del dispositivo → Depuración → Depuración por red
adb connect 192.168.1.XX:5555
adb install -r app-debug.apk
```

También puedes copiar el APK por USB y abrirlo con un explorador de archivos, o
usar la app *Downloader*.

### Emulador Android TV (probar en local)

Requisitos para construir: **JDK 17** + **Android SDK 35** (o Android Studio
Ladybug+). Emulador recomendado en macOS Apple Silicon:

```bash
# JDK 17 + Android command-line tools (sin sudo):
brew install openjdk@17
brew install --cask android-commandlinetools
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH=/opt/homebrew/opt/openjdk@17/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH

SM=$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
yes | "$SM" --licenses
"$SM" "platform-tools" "emulator" "platforms;android-35" "build-tools;35.0.0" \
  "system-images;android-36;android-tv;arm64-v8a"   # TV nativa Apple Silicon

echo no | avdmanager create avd -n Android_TV_API_36 \
  -k "system-images;android-36;android-tv;arm64-v8a" -d tv_1080p

emulator -avd Android_TV_API_36 -no-boot-anim      # con ventana
cd android && ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.debelingo.musictv/.MainActivity
```

> En este entorno el `temurin@17` del sistema requiere `sudo`; `openjdk@17`
> (fórmula, keg-only) evita contraseña. `sdkmanager` avisa de estar *deprecated*
> pero funciona. Aviso inocuo `Could not load devices.xml`. `*.apk` está en
> `.gitignore`. **Volumen del emulador + volumen del Mac** para oír; ver nota
> de sonido.

#### Acceso directo de escritorio (macOS)

Script **`.command`** (ejecutable) p. ej. `~/Desktop/DeBelingo Music TV.command`
que: pone entorno → arranca `emulator -avd Android_TV_API_36` si no hay ninguno
→ `adb wait-for-device` + `sys.boot_completed=1` → `adb install -r` APK local
→ `adb shell am start`. La app no se commitea en git; se construye o se baja de
**Releases**. (Gatekeeper puede pedir «Abrir» la primera vez.)

```bash
chmod +x "$HOME/Desktop/DeBelingo Music TV.command"
```

### GitHub Releases + auto-actualización

`.github/workflows/release.yml` (como **PerenkeGain**): en **tag `vX.Y.Z`**,
`permissions: contents: write`, JDK 17, `sdkmanager`, **`assembleRelease`**,
adjunta **`debelingo-music-tv-android.apk`** con `softprops/action-gh-release@v2`
+ notas. **No commitea el APK** (`*.apk` ignorado); **sí commitea un keystore
estable** `android/app/debug.keystore`. Crear release:

```bash
git tag v0.2.1 && git push origin v0.2.1   # dispara CI y crea el Release
# o: gh release create v0.2.1 android/app/build/outputs/apk/release/app-release.apk
```

**Auto-actualización desde la propia app** (`UpdateChecker` + `UpdateManager`,
estilo `GitHubReleaseClient`/`UpdateInstaller` de PerenkeGain): al arrancar
consulta `GET /repos/AngelTrujilloMarrero/debelingo-music-tv/releases/latest`,
`isNewerVersion`, asset `.apk`; si hay versión nueva muestra **«Nueva versión
disponible» + «Actualizar»**; descarga el APK y abre el instalador con
`ACTION_VIEW` + `FileProvider` + **`REQUEST_INSTALL_PACKAGES`**. **Android no
instala silenciosamente**: pide **confirmación** y, si hace falta,
«apps desconocidas» (`ACTION_MANAGE_UNKNOWN_APP_SOURCES`); no es el
auto-reemplazo de PerenkeGain en escritorio.

**Para que la actualización instale, no basta con detectar la versión**:
- **`versionCode` debe ser mayor** que el instalado y **`versionName` mayor**. Una
  sola fuente; CI inyecta **`-PappVersionName` / `-PappVersionCode`** desde el
  tag. `vX.Y.Z` → `versionName=X.Y.Z`, `versionCode=major*10000+minor*100+patch`
  (creciente). App `versionCode=211`, `versionName=0.2.11`.
- **Misma firma en todas las releases**. Keystore estable
  `android/app/debug.keystore` (personal/test, **no Google Play**; no es secreto
  de producción). (Para producción, keystore release por secretos, como
  PerenkeGain `ANDROID_KEYSTORE_BASE64`.)
- **Una reinstalación manual una vez** si vienes de `v0.2.0` (firma distinta;
  Android rechaza update con firma distinta); **después**, auto-update.
- Verificado local `assembleRelease` + `apksigner` (misma firma) +
  `adb install -r` `0.2.1→0.2.2` (`versionCode 201→202`); **no** verificado
  `PackageInstaller` + confirmación real en Android TV.

### Workflow diario de novedades (`new-songs`)

`.github/workflows/new-songs.yml` (cron `17 6 * * *` de respaldo, manual, o
disparado a diario por el Worker de Cloudflare en `scheduler/`) ejecuta
`scripts/check-new-songs.mjs` con los secretos
`FIREBASE_SERVICE_ACCOUNT_JSON` (cuenta de servicio) y
`FIREBASE_DATABASE_URL`. Por artista con canal `UC…` lee la sección
**«Singles y EPs»**, guarda **máx. 10** en `/artists/{id}/songs`
(`songs[0]` = más nueva), `newVideoIds`, `lastChecked` y `meta/newSongs`.
Si ese shelf no tiene estrenos de los últimos 2 años, lee la discografía
(álbumes incluidos) vía InnerTube y toma las pistas de los lanzamientos
recientes; así entran discos como el de Romeo Santos y Prince Royce (2025)
aunque su shelf de singles esté congelado.
La app muestra `X nuevas` / `0 nuevas` y usa `songs` sin scrapear en la TV.

La fecha guardada es la **de creación/publicación en YouTube**
(`publishedAtMillis` + `dateSource`), no la de alta en Firebase. Desde
GitHub Actions, YouTube recorta `player`/`watch` (IPs de datacenter), así que
el cron usa como respaldo `youtubei/v1/next`, que **sí responde** y trae
`dateText` con el día exacto (`dateSource=youtube-next`). Solo si tampoco hay
`dateText` se guarda el **año** del shelf (`dateSource=year`); en la siguiente
pasada se reintenta y, si hace falta, `scripts/backfill-publish-dates.mjs` en
local (`DRY_RUN=1` para probar) o `YOUTUBE_DATA_API_KEY` (YouTube Data API v3,
fecha oficial en lote) lo completan. Verificado en Firebase: 225 canciones con
fecha exacta `youtube-innertube`.

**¿Se ejecuta solo todos los días?** Sí, por dos vías: el `schedule` de GitHub
(`17 6 * * *`, 06:17 UTC) como respaldo y un Cron Trigger de Cloudflare
Workers (`scheduler/`) que llama por API a `workflow_dispatch` con reintentos
—el schedule de GitHub es _best-effort_ y puede retrasarse horas o no llegar
a dispararse, que es justo lo que pasó aquí los primeros días. Si coinciden
los dos, el workflow puede correr dos veces el mismo día; el segundo run no
borra el aviso: `scripts/check-new-songs.mjs` conserva las `newVideoIds` ya
marcadas si no hay novedades reales y la pasada anterior fue el mismo día
(UTC); al día siguiente sin novedades, el contador vuelve a 0. También se
puede lanzar a mano (`gh workflow run new-songs.yml`). Ver
`scheduler/README.md` para desplegar el Worker. El cron guarda
novedades/songs y la fecha exacta a diario; el trabajo local queda solo como
respaldo para datos antiguos o si `next` fallara:

```bash
# Backfill local (IP residencial; no imprime secretos):
export FIREBASE_SERVICE_ACCOUNT_JSON="$(cat ~/Downloads/*musicarecienteverbena*firebase-adminsdk*.json)"
export FIREBASE_DATABASE_URL="https://musicarecienteverbena-default-rtdb.europe-west1.firebasedatabase.app"
DRY_RUN=1 node scripts/backfill-publish-dates.mjs   # probar
node scripts/backfill-publish-dates.mjs             # escribir solo `songs`

# Fecha exacta automática en el cron (opcional):
# Google Cloud (proyecto musicarecienteverbena) -> APIs y servicios ->
# YouTube Data API v3 -> Habilitar -> Credenciales -> Crear clave de API
# (restringirla a esa API) y guardarla como secreto del repo:
gh secret set YOUTUBE_DATA_API_KEY
```

> **Sonido (nota honesta):** `onIsPlayingChanged=true`/`AudioTrack` no garantizan
> audio. Se ha visto `ERROR_CODE_IO_BAD_HTTP_STATUS` (URL de audio rechazada con
> 403) y Android 16 registra `AudioHardening background playback would be muted`.
> Desde **v0.5.1**, las peticiones de audio de ExoPlayer reutilizan las cabeceras
> (`User-Agent`/`Referer`) de la extracción de NewPipe y `onPlayerError` reintenta
> la misma canción con URL fresca (1 vez) antes de autoavanzar; las cargas de
> audio van serializadas para que un resultado tardío no pise la pista vigente.
> Si aun así no hay sonido, revisa el volumen del emulador y del sistema; queda
> pendiente `ResolvingDataSource` + precarga (ver roadmap).
>
> **Pantalla apagada en móvil (v0.5.5):** el reproductor usa
> `WAKE_MODE_NETWORK` y en móvil se ejecuta `PlaybackForegroundService`
> (servicio en primer plano, tipo `mediaPlayback`, con notificación persistente)
> que mantiene un wake lock parcial + Wi-Fi lock (`PlaybackWakeLock`, permiso
> `WAKE_LOCK`) mientras suena música o se resuelve la siguiente canción. Sin
> servicio en primer plano, al terminar una pista ExoPlayer soltaba su lock y
> Doze desactivaba el de la app antes de completar la extracción de la siguiente,
> quedándose sin autoavance hasta encender la pantalla. El servicio se detiene al
> pausar, cerrar la app o si no quedan canciones. También se ha acotado a 5
> intentos con espera de 1,5 s el encadenado de fallos de resolución, para no
> recorrer toda la cola en segundos si cae la red.

> **Pantallas pequeñas (v0.5.2–v0.5.3):** la interfaz detecta anchos < 600 dp y
> alturas < 450 dp y reduce márgenes, tamaño de letra y relleno de los botones;
> las filas de controles usan `FlowRow` para envolver los botones en lugar de
> recortarlos en móvil. El contenido desplazable queda limitado a la altura de la
> pantalla, así que en móvil en horizontal ningún botón queda cortado por abajo.
> **Desde v0.5.3** el manifiesto ya no fuerza `landscape`: la TV sigue siempre en
> horizontal (bloqueo solo en dispositivos leanback/TV) y el móvil abre en
> vertical o horizontal según cómo lo tengas. En TV (≥ 600 dp) se mantienen los
> tamaños grandes y la fila única pensada para mando.

## Compatibilidad con la Mi Box de 1ª generación

- SoC Amlogic S905X-H (ARM Cortex-A53), 2 GB de RAM, Android 8 (API 26) como
  máximo habitual.
- El APK usa `minSdk 21`, no incluye librerías nativas y decodifica AAC por
  hardware/software, así que **el mismo APK sirve para ARM y x86**.
- El proyecto se ha probado en un emulador **Android TV** (API 36, **arm64-v8a**
  en Apple Silicon; `minSdk 21`, sin librerías nativas → mismo APK sirve para
  ARM y x86). Interfaz pensada para mando: navegación por foco y botones grandes.
- La extracción de YouTube tarda unos segundos por canción; en la Mi Box habrá
  que construir la cola de forma progresiva (ver roadmap).

> NewPipeExtractor se actualiza a menudo porque YouTube cambia sus páginas. Si
> un día deja de resolver, actualiza la dependencia en
> `android/app/build.gradle.kts`.

## Cola: últimos 2 años naturales (sin tope)

La cola muestra **como máximo las canciones publicadas en YouTube en los
últimos 2 años naturales**: desde el 1 de enero del año anterior al actual
(en 2026, desde 2025-01-01 UTC, calculado en cada arranque). Entran todas
las distintas dentro de esa ventana (máx. 10 por artista desde el cron),
sin tope de total ni reparto proporcional; si una canción no tiene fecha
de publicación utilizable, queda fuera. Se eliminan duplicados por
`videoId` y se ordena globalmente de más reciente a más vieja.
Con los datos actuales son 136 canciones (antes el tope de 100 con reparto
dejaba la cola en 94).

La reproducción es **secuencial** (orden de la cola) o **aleatoria** con el
botón **«Aleatorio»** (shuffle: siguiente al azar entre todas, sin repetir la
actual; autoavance respeta el modo), siempre sobre esa cola.

## «No me gusta»: temas descartados

El botón **«No me gusta»** quita la canción actual de la cola, pasa a la
siguiente y la recuerda para que **no vuelva a reproducirse** ni al reiniciar la
app: `QueueBuilder` excluye sus `videoId` al reconstruir la cola. Justo después
aparece **«Deshacer»** en el mismo sitio del mando (durante 8 s) por si fue un
pulsación accidental.

El botón **«Descartados (N)»** abre una pantalla con todos los temas rechazados
y un botón **«Restaurar»** por tema. Al restaurar, la canción vuelve a entrar en
la cola en su posición por fecha de publicación (o al final si no tiene fecha).
El botón **Back** del mando también vuelve al reproductor.

- La lista negra es **local de esta TV** (`SharedPreferences`, un JSON con
  `videoId`, título, artista, URL y fecha). **La TV sigue sin escribir en
  Firebase**: un descarte no se sincroniza con otras TVs ni con el panel web.
- Los descartes sobreviven a reinicios de la app, pero no a un «borrar datos»
  de la aplicación (y `allowBackup=false`, así que tampoco se restauran con un
  backup de Android).
- Para quitar un tema de forma permanente para todas las TVs, hay que borrarlo
  de las `songs` del artista en Firebase (el cron lo volvería a añadir).

## Roadmap

- [x] Leer artistas de Firebase por REST.
- [x] Buscar canciones en YouTube Music (`MUSIC_SONGS`).
- [x] Resolver la pista de audio (preferencia M4A/AAC).
- [x] Reproducir con Media3/ExoPlayer.
- [x] Panel web con login y CRUD completo.
- [x] Buscador de canales en el panel web, sin copiar enlaces a mano.
- [x] La TV usa el canal guardado para filtrar las canciones del artista.
- [x] Obtener novedades por artista (orden por `publishDate` real vía innertube).
- [x] Cola sin tope de los últimos 2 años naturales (desde el 1-ene del año anterior), deduplicada y ordenada por fecha.
- [x] Arranque ligero en Mi Box 2 GB: `Semaphore(1)`, timeout 30 s/artista y sin scrape HTML en la TV.
- [x] Salto automático al terminar (`STATE_ENDED`).
- [x] Modo secuencial + **botón «Aleatorio»** (aleatorio entre todas, sin repetir la actual).
- [x] **«No me gusta»** con deshacer temporal y pantalla de «Descartados» para restaurar: lista negra local por `videoId`, excluida al construir la cola.
- [x] Auto-actualización desde **GitHub Releases** (botón «Actualizar», `REQUEST_INSTALL_PACKAGES`, confirmación del usuario).
- [x] CI que publica **GitHub Releases** con APK en tag `v*` (`.github/workflows/release.yml`).
- [x] `SinglesAndEps` (shelf «Singles y EPs») enganchado a `songsForArtist` y al cron `new-songs`.
- [x] Fecha de creación en YouTube (`publishedAtMillis`) separada de `addedAt`/`lastChecked`; backfill local verificado (225 exactas).
- [x] Reintento/auto-advance en `onPlayerError`, cabeceras HTTP de stream y cargas de audio serializadas (v0.5.1; ver nota de sonido).
- [x] Interfaz adaptable a móvil (< 600 dp de ancho / < 450 dp de alto), scroll sin recortes y orientación libre en móvil, TV siempre en horizontal (v0.5.2–v0.5.3).
- [x] Botón «Salir» que detiene la reproducción y cierra la aplicación (v0.5.4).
- [x] Autoavance con pantalla apagada en móvil mediante servicio en primer plano + wake/Wi-Fi lock, y backoff ante fallos de red (v0.5.5).
- [ ] `ResolvingDataSource` para URLs que caducan y precarga del siguiente tema.
- [ ] Caché local de la cola para arranques rápidos.
- [ ] Pantalla «ahora suena» con carátula y controles de mando.

## Aviso legal

Este proyecto usa NewPipeExtractor para obtener información y streams de
YouTube. Eso **va contra los Términos de Servicio de YouTube**. Está pensado
para uso personal y doméstico; no se debe publicar en Google Play ni
distribuir comercialmente. La música y las carátulas pertenecen a sus autores.

## Licencia

[GPL-3.0](LICENSE). La obligación viene de enlazar NewPipeExtractor, que es
GPLv3.
