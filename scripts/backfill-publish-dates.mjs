// Backfill LOCAL de la fecha de creación/publicación EN YOUTUBE
// (`publishedAtMillis` + `dateSource`) para canciones guardadas en Firebase.
//
// Por qué local: desde GitHub Actions (IPs de datacenter) YouTube recorta el
// player innertube y la página watch (sin `microformat`/`publishDate`), así que
// el cron solo puede poner el año del shelf. Desde una IP residencial, el
// player innertube WEB sí devuelve `microformat.playerMicroformatRenderer.publishDate`.
//
// NO toca `addedAt`, `updatedAt`, `lastChecked` ni `newVideoIds`: solo `songs`
// (reordena cada artista por `publishedAtMillis` desc, `songs[0]` = más nueva).
//
// Uso (sin imprimir secretos):
//   export FIREBASE_SERVICE_ACCOUNT_JSON="$(cat ~/Downloads/*musicarecienteverbena*firebase-adminsdk*.json)"
//   export FIREBASE_DATABASE_URL="https://musicarecienteverbena-default-rtdb.europe-west1.firebasedatabase.app"
//   DRY_RUN=1 node scripts/backfill-publish-dates.mjs   # solo muestra
//   node scripts/backfill-publish-dates.mjs             # escribe

import { initializeApp, cert } from "firebase-admin/app";
import { getDatabase } from "firebase-admin/database";
import { execFile } from "node:child_process";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);
const DRY_RUN = process.env.DRY_RUN === "1";
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "{}");
const databaseURL = process.env.FIREBASE_DATABASE_URL;
if (!serviceAccount.type || !databaseURL) {
  console.error("Faltan FIREBASE_SERVICE_ACCOUNT_JSON / FIREBASE_DATABASE_URL");
  process.exit(1);
}
const app = initializeApp({ credential: cert(serviceAccount), databaseURL });
const db = getDatabase(app);

const isYearPlaceholder = (ms) => {
  if (ms == null) return false;
  const d = new Date(ms);
  return d.getUTCMonth() === 0 && d.getUTCDate() === 1 && d.getUTCHours() === 0
    && d.getUTCMinutes() === 0 && d.getUTCSeconds() === 0 && d.getUTCMilliseconds() === 0;
};

// Necesita fecha exacta si no hay ninguna o si la guardada es solo el año.
const needsExactDate = (song) =>
  song.publishedAtMillis == null ||
  song.dateSource === "year" ||
  (!song.dateSource && isYearPlaceholder(song.publishedAtMillis));

const parsePublishJson = (json) => {
  const micro = json.microformat?.playerMicroformatRenderer;
  const raw = micro?.publishDate || micro?.uploadDate
    || json.videoDetails?.publishDate || json.videoDetails?.uploadDate;
  if (!raw) return null;
  const ms = Date.parse(raw);
  return Number.isNaN(ms) ? null : ms;
};

const fetchViaInnertube = async (videoId) => {
  const url = `https://www.youtube.com/youtubei/v1/player?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8`;
  const body = JSON.stringify({
    context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl: "en", gl: "US" } },
    videoId,
  });
  try {
    const { stdout } = await execFileAsync("curl", [
      "-sS", "-m", "15", "-X", "POST", url,
      "-H", "Content-Type: application/json",
      "-H", `User-Agent: ${UA}`,
      "-d", body,
    ], { timeout: 25000, maxBuffer: 10 * 1024 * 1024 });
    return parsePublishJson(JSON.parse(stdout || "{}"));
  } catch { return null; }
};

const fetchViaWatch = async (videoId) => {
  try {
    const { stdout } = await execFileAsync("curl", [
      "-sL", "-m", "25", "-A", UA,
      `https://www.youtube.com/watch?v=${videoId}`,
    ], { timeout: 35000, maxBuffer: 20 * 1024 * 1024 });
    const html = String(stdout || "");
    const m = html.match(/"publishDate":"([^"]+)"/) || html.match(/"uploadDate":"([^"]+)"/);
    if (!m) return null;
    const ms = Date.parse(m[1]);
    return Number.isNaN(ms) ? null : ms;
  } catch { return null; }
};

// `next` responde desde IPs de datacenter y trae `dateText` (día exacto).
const parseDateText = (text) => {
  const raw = String(text || "").match(/"dateText":\s*\{\s*"simpleText":\s*"([^"]+)"/)?.[1];
  if (!raw) return null;
  const cleaned = raw.replace(/^(?:Premiered|Streamed live on|Started streaming on|Uploaded|Live on)\s+/i, "");
  // Solo día ("Dec 7, 2026"): forzar UTC (en local CEST restaba un día).
  const ms = /^[A-Z][a-z]{2} \d{1,2}, \d{4}$/.test(cleaned)
    ? Date.parse(`${cleaned} 00:00:00 UTC`)
    : Date.parse(cleaned);
  return Number.isNaN(ms) ? null : ms;
};

const fetchViaNext = async (videoId) => {
  const url = `https://www.youtube.com/youtubei/v1/next?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8&prettyPrint=false`;
  const body = JSON.stringify({
    context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl: "en", gl: "US" } },
    videoId,
  });
  try {
    const { stdout } = await execFileAsync("curl", [
      "-sS", "-m", "20", "-X", "POST", url,
      "-H", "Content-Type: application/json",
      "-H", `User-Agent: ${UA}`,
      "-d", body,
    ], { timeout: 25000, maxBuffer: 20 * 1024 * 1024 });
    return parseDateText(stdout);
  } catch { return null; }
};

const fetchExact = async (videoId) => {
  const viaInnertube = await fetchViaInnertube(videoId);
  if (viaInnertube != null) return { publishedAtMillis: viaInnertube, dateSource: "youtube-innertube" };
  const viaWatch = await fetchViaWatch(videoId);
  if (viaWatch != null) return { publishedAtMillis: viaWatch, dateSource: "youtube-watch" };
  const viaNext = await fetchViaNext(videoId);
  if (viaNext != null) return { publishedAtMillis: viaNext, dateSource: "youtube-next" };
  return { publishedAtMillis: null, dateSource: null };
};

const mapWithConcurrency = async (items, limit, fn) => {
  let idx = 0;
  const workers = Array.from({ length: Math.max(1, Math.min(limit, items.length || 1)) }, async () => {
    while (idx < items.length) {
      const cur = items[idx++];
      await fn(cur);
    }
  });
  await Promise.all(workers);
};

const snap = await db.ref("artists").once("value");
const artists = snap.val() || {};

// Recolectar canciones que necesitan fecha exacta.
const tasks = [];
for (const [id, artist] of Object.entries(artists)) {
  if (!artist || typeof artist !== "object" || !Array.isArray(artist.songs)) continue;
  for (const song of artist.songs) {
    if (!song?.videoId) continue;
    if (needsExactDate(song)) {
      tasks.push({ artistId: id, song });
    }
  }
}
console.log(`${DRY_RUN ? "[DRY_RUN] " : ""}canciones a completar: ${tasks.length}`);

const results = new Map(); // videoId -> {publishedAtMillis, dateSource}
await mapWithConcurrency(tasks, 4, async (task) => {
  if (results.has(task.song.videoId)) return;
  const exact = await fetchExact(task.song.videoId);
  results.set(task.song.videoId, exact);
});

let exactCount = 0;
let failCount = 0;
const samples = [];
for (const { song } of tasks) {
  const r = results.get(song.videoId);
  if (r?.publishedAtMillis != null) {
    exactCount++;
    if (samples.length < 5) samples.push(`${song.title} -> ${new Date(r.publishedAtMillis).toISOString()} (${r.dateSource})`);
  } else failCount++;
}
console.log(`exactas obtenidas: ${exactCount}, fallidas: ${failCount}`);
for (const s of samples) console.log("  " + s);

if (DRY_RUN) {
  console.log("[DRY_RUN] no se escribe nada");
  process.exit(0);
}

// Escribir solo `songs` por artista, reordenado por fecha exacta desc.
for (const [id, artist] of Object.entries(artists)) {
  if (!artist || typeof artist !== "object" || !Array.isArray(artist.songs) || !artist.songs.length) continue;
  let changed = false;
  const songs = artist.songs.map((song) => {
    const r = results.get(song.videoId);
    if (r?.publishedAtMillis != null && needsExactDate(song)) {
      changed = true;
      return {
        ...song,
        publishedAtMillis: r.publishedAtMillis,
        dateSource: r.dateSource,
        publishedYear: new Date(r.publishedAtMillis).getUTCFullYear(),
      };
    }
    return song;
  });
  if (!changed) continue;
  songs.sort((a, b) => (b.publishedAtMillis ?? 0) - (a.publishedAtMillis ?? 0));
  songs.forEach((s, i) => { s.order = i; });
  await db.ref(`artists/${id}/songs`).set(songs);
  console.log(`updated ${artist.name || id}: songs=${songs.length}`);
}
console.log("DONE");
process.exit(0);
