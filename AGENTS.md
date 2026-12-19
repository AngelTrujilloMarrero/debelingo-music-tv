# AGENTS.md — DeBelingo Music TV

Guía para agentes (y humanos) que trabajan en este repositorio.
Si una regla de aquí choca con una instrucción del usuario en el momento,
manda la instrucción del usuario. Si choca con el README, manda el README
y actualiza este fichero.

## Qué es el proyecto

App **nativa para Android TV** (APK, no web) que lee artistas de Firebase
Realtime Database y reproduce sus canciones más recientes de YouTube Music.
Incluye un panel web interno para dar de alta, editar y borrar artistas.

- `android/` — App Android TV (Kotlin, Jetpack Compose, Media3/ExoPlayer,
  NewPipeExtractor). `minSdk 21`, sin librerías nativas.
- `web/` — Panel de administración (Vite + React + TypeScript).
- `firebase/` — Reglas de Realtime Database y configuración de despliegue.
- `scheduler/` — Cloudflare Worker que dispara a diario el workflow
  `new-songs` (ver «Cron diario» abajo).
- `scripts/` — Scripts Node del cron (`check-new-songs.mjs`,
  `backfill-publish-dates.mjs`).
- `.github/workflows/` — `new-songs.yml`, `pages.yml`, `release.yml`.
- `docs/` — Captura del prototipo.

Estado: prototipo funcional (v0.5.0). Idioma de la documentación: español.

## Mapa del sistema (no romperlo)

```
Panel web (React) --escribe--> Firebase RTDB /artists/{id}
                                     |
                                     | REST (GET /artists.json)
                                     v
Android TV (Compose + Media3) --busca y resuelve audio--> YouTube Music
```

- **La TV solo lee.** No usa el SDK de Firebase ni `google-services.json`:
  consulta `/artists.json` por HTTPS.
- **La web es el único punto de escritura**, protegido con Firebase Auth
  (email/contraseña). Las reglas permiten leer a cualquiera y escribir
  solo a usuarios autenticados (`firebase/database.rules.json`).
- **Sin backend propio.** La TV habla directamente con YouTube Music a
  través de NewPipeExtractor.
- **La TV no scrapea novedades.** Usa las `songs` precomputadas por el cron
  (`/artists/{id}/songs`, máximo 10 por artista, `songs[0]` = más nueva).
- **La lista de temas rechazados («No me gusta») es local de la TV**
  (`SharedPreferences` en `DislikedSongsStore.kt`, clave `videoId`). No se
  escribe en Firebase: la web no tiene que gestionarla y la TV mantiene su
  rol de solo lectura. `QueueBuilder` excluye esos ids al construir la cola.

## Reglas de código

- **Máximo 1000 líneas por fichero.** Si un fichero se acerca al límite,
  divídelo por responsabilidad antes de añadir más código.
- **Un fichero, una responsabilidad.** Un fichero no mezcla UI, acceso a
  datos y lógica de negocio. Si hace falta, crea un fichero nuevo con un
  nombre claro en vez de engordar uno existente.
- No dupliques la lógica entre la app de TV y el cron: la fuente de verdad
  de una regla (ventana de 2 años, orden por fecha, deduplicado por
  `videoId`) vive en un solo sitio y el otro la reutiliza o la respeta.
- Nombres claros en español o inglés según el fichero que toques; sigue
  el estilo que ya hay en ese fichero, no impongas otro.
- No añadas dependencias sin necesidad. Si actualizas NewPipeExtractor,
  avisa: YouTube cambia sus páginas a menudo y es la dependencia más
  frágil del proyecto.

## Límites de la TV (Mi Box, 2 GB de RAM)

- Cola: canciones publicadas en YouTube en los **últimos 2 años naturales**
  (desde el 1 de enero del año anterior), sin tope de total, deduplicadas
  por `videoId` y ordenadas de más reciente a más vieja. Sin fecha de
  publicación utilizable, la canción queda fuera.
- Arranque ligero: artistas secuenciales (`Semaphore(1)`), timeout por
  artista (30 s) y sin scrapeo de HTML en la TV.
- Interfaz pensada para mando: navegación por foco y botones grandes.
  No rompas el foco ni los controles de Pausa / Siguiente / Aleatorio.
  «No me gusta» y «Deshacer» comparten hueco justo para no perder el foco.
- La reproducción es secuencial o aleatoria; el autoavance respeta el modo.

## Cron diario de novedades (`new-songs`)

- El **Cloudflare Worker `debelingo-new-songs-scheduler`** (`scheduler/`,
  cron `17 6 * * *`, 06:17 UTC) dispara a diario el workflow
  `.github/workflows/new-songs.yml` por `workflow_dispatch`, con
  reintentos (4 intentos).
- El `schedule` de GitHub Actions a la misma hora es **solo un respaldo
  best-effort**: puede retrasarse o no ejecutarse. No lo trates como
  garantía.
- El workflow puede correr dos veces el mismo día si coinciden Worker y
  respaldo. El script es idempotente: **no borra las `newVideoIds` ya
  marcadas** si no hay novedades reales y la pasada anterior fue el mismo
  día (UTC); al día siguiente sin novedades, el contador vuelve a 0.
- La fecha guardada es la **de publicación en YouTube**
  (`publishedAtMillis` + `dateSource`), no la de alta en Firebase.
- Tras cambiar el cron del Worker, los cambios pueden tardar hasta
  ~15 min en propagarse.

## Secretos: nunca en el repo

- Nunca commitees tokens, claves de API, JSON de cuenta de servicio de
  Firebase ni keystores de producción.
- `GITHUB_TOKEN` del Worker va por `npx wrangler secret put GITHUB_TOKEN`,
  nunca en `wrangler.toml`.
- `FIREBASE_SERVICE_ACCOUNT_JSON`, `FIREBASE_DATABASE_URL` y
  `YOUTUBE_DATA_API_KEY` (opcional) van como secretos del repositorio
  de GitHub, nunca en el código ni en los logs.
- Antes de escribir en Firebase con un script, pruébalo en seco:
  `DRY_RUN=1 node scripts/backfill-publish-dates.mjs`.
- El keystore `android/app/debug.keystore` es estable y personal/test,
  no de producción. Para producción, keystore por secretos.

## Verificación antes de subir

Haz, como mínimo, la comprobación del área que tocaste:

```bash
cd android && ./gradlew assembleDebug   # APK: app/build/outputs/apk/debug/app-debug.apk
cd web && pnpm install && pnpm build    # panel web
cd scheduler && npx wrangler dev --test-scheduled
# en otra terminal: curl "http://localhost:8787/__scheduled?cron=17+6+*+*+*"
```

- No subas cambios sin compilar/probar el área afectada.
- Si tocas el cron o los scripts, verifica el comportamiento idempotente
  (segunda pasada el mismo día sin novedades) y no imprimas secretos
  en los logs.

## Releases y auto-actualización

- **No commitees el APK** (`*.apk` está en `.gitignore`).
- Una release se crea con un tag `vX.Y.Z` (`git tag v0.2.1 && git push
  origin v0.2.1`); eso dispara `.github/workflows/release.yml`.
- `versionCode` y `versionName` tienen **una sola fuente**: el tag.
  `vX.Y.Z` → `versionName=X.Y.Z`,
  `versionCode=major*10000+minor*100+patch`. No los edites a mano.
- **Misma firma en todas las releases**, o Android rechazará la
  actualización en la TV. La app pide confirmación al instalar:
  Android no instala silenciosamente.

## Documentación

- **Todo cambio de comportamiento se documenta en el README.md.**
  Si cambias cómo funciona algo, actualiza el README en el mismo cambio,
  no «después».
- Si cambia el cron, el Worker o su despliegue, actualiza también
  `scheduler/README.md`.
- Mantén el roadmap del README al día: marca lo hecho y añade lo
  pendiente que descubras (por ejemplo, reintento en `onPlayerError`).
- No dejes notas de sonido, errores conocidos o limitaciones solo en
  el chat: si afectan al uso, van al README.

## Uso personal y licencia

- Uso personal y doméstico. Este proyecto usa NewPipeExtractor para
  obtener información y streams de YouTube, lo que va contra los
  Términos de Servicio de YouTube: **no se debe publicar en Google Play
  ni distribuir comercialmente**.
- Licencia **GPL-3.0** (`LICENSE`). La obligación viene de enlazar
  NewPipeExtractor, que es GPLv3.
