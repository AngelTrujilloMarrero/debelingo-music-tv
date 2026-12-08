# Scheduler de `new-songs` (Cloudflare Worker)

Cron Trigger de Cloudflare Workers que dispara a diario el workflow
`new-songs` de GitHub (`workflow_dispatch` vía API). Existe porque el
`schedule` de GitHub Actions es _best-effort_: puede retrasarse horas o
descartarse en silencio, sin dejar rastro.

- Cron: `17 6 * * *` (06:17 UTC), en `wrangler.toml`.
- El Worker hace `POST /repos/{repo}/actions/workflows/new-songs.yml/dispatches`
  con reintentos (4 intentos, backoff 2/4/6 s).
- Plan gratuito de Workers: 100.000 requests/día y 10 ms de CPU por invocación
  (aquí sobra: 1 invocación al día).
- `.github/workflows/new-songs.yml` conserva su `schedule` como respaldo; si
  coinciden, el workflow puede correr dos veces el mismo día. El script
  conserva las `newVideoIds` ya marcadas cuando no hay novedades reales y la
  pasada anterior fue el mismo día (UTC), así que el 2º run no borra el aviso
  "X nuevas".

## Puesta en marcha

Requisitos: cuenta de Cloudflare (gratis) y Node.

1. **Token de GitHub** (fine-grained, en _Settings → Developer settings →
   Fine-grained tokens → Generate new token_):
   - Repository access: solo `AngelTrujilloMarrero/debelingo-music-tv`.
   - Permissions → Repository permissions → **Actions: Read and write**
     (la API de dispatch exige `actions:write`).
   - Caducidad: la que prefieras; si caduca, el Worker dará HTTP 401.

2. **Instalar dependencias y autenticarse**:

   ```bash
   cd scheduler
   npm install
   npx wrangler login
   ```

3. **Guardar el token como secreto** (se pide por stdin, no queda en el repo):

   ```bash
   npx wrangler secret put GITHUB_TOKEN
   ```

4. **Desplegar**:

   ```bash
   npm run deploy
   ```

## Probar

- En local (simula el cron):

  ```bash
  npx wrangler dev --test-scheduled
  # en otra terminal:
  curl "http://localhost:8787/__scheduled?cron=17+6+*+*+*"
  ```

- En producción: `npm run tail` para ver los logs del Worker, o
  _Workers & Pages → debelingo-new-songs-scheduler → Settings → Trigger Events_
  (Cron Events guarda las últimas 100 invocaciones).

- El workflow disparado aparece en
  `gh run list --workflow=new-songs.yml`.

## Notas

- Tras cambiar el cron puede tardar hasta ~15 min en propagarse; hasta
  entonces puede perderse alguna invocación.
- Si el token caduca o se revoca, el Worker fallará con HTTP 401: renueva el
  token y repite `npx wrangler secret put GITHUB_TOKEN`.
- El workflow también se puede lanzar a mano:
  `gh workflow run new-songs.yml`.
