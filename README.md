# DeBelingo Music TV

App **nativa para Android TV** (APK, no web) que lee una lista de artistas de
Firebase Realtime Database y reproduce sus canciones más recientes de YouTube
Music. Incluye un panel web interno para dar de alta, editar y borrar artistas.

![Captura del prototipo en un emulador Android TV](docs/screenshot-tv.png)

> **Estado:** prototipo (spike) funcional. La TV ya lee artistas, busca en
> YouTube Music, resuelve el audio y lo reproduce con Media3/ExoPlayer. La cola
> de 100 canciones, el reparto proporcional y los modos secuencial/aleatorio
> están en el roadmap.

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
│   │   ├── YtMusic.kt             búsqueda y resolución de audio
│   │   ├── OkHttpDownloader.kt    Downloader de NewPipe sobre OkHttp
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

## Compatibilidad con la Mi Box de 1ª generación

- SoC Amlogic S905X-H (ARM Cortex-A53), 2 GB de RAM, Android 8 (API 26) como
  máximo habitual.
- El APK usa `minSdk 21`, no incluye librerías nativas y decodifica AAC por
  hardware/software, así que **el mismo APK sirve para ARM y x86**.
- El proyecto se ha probado en un emulador **Android TV** (API 36, x86_64).
  La interfaz está pensada para mando: navegación por foco y botones grandes.
- La extracción de YouTube tarda unos segundos por canción; en la Mi Box habrá
  que construir la cola de forma progresiva (ver roadmap).

> NewPipeExtractor se actualiza a menudo porque YouTube cambia sus páginas. Si
> un día deja de resolver, actualiza la dependencia en
> `android/app/build.gradle.kts`.

## Reparto de las 100 canciones (diseño)

1. Para cada artista se obtienen sus canciones más recientes (álbumes/singles
   ordenados por fecha).
2. Se eliminan duplicados y se ordena a los artistas por la fecha de su track
   más reciente.
3. `base = 100 / N` y `resto = 100 % N`: los `resto` artistas más recientes
   reciben una canción extra.
4. Si hay más de 100 artistas, solo entran los 100 con novedades más recientes.
5. Con 100 artistas, cada uno aporta exactamente 1 canción.

La reproducción podrá ser **secuencial** (orden de la cola) o **aleatoria**
(shuffle), siempre sobre la cola de 100.

## Roadmap

- [x] Leer artistas de Firebase por REST.
- [x] Buscar canciones en YouTube Music (`MUSIC_SONGS`).
- [x] Resolver la pista de audio (preferencia M4A/AAC).
- [x] Reproducir con Media3/ExoPlayer.
- [x] Panel web con login y CRUD completo.
- [x] Buscador de canales en el panel web, sin copiar enlaces a mano.
- [x] La TV usa el canal guardado para filtrar las canciones del artista.
- [ ] Obtener novedades por artista (álbumes/singles por fecha).
- [ ] Construir la cola de 100 con reparto proporcional.
- [ ] Modos secuencial y aleatorio, y salto automático de canción.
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
