// Daily check: latest singles/EPs per artist → /artists/{id}/songs (max 10)
// + /artists/{id}/newVideoIds (max 10) + lastChecked. Firebase Admin (service account).
// Si el mismo día ya hubo una pasada sin novedades, conserva los ids marcados
// como nuevos (evita que el 2º run del día borre el aviso "X nuevas").
// NOTE: `songs[0]` = most recent *by shelf order*; app also sorts by publishDate when known.
// YouTube scraping is best-effort and NOT verified here.

import { initializeApp, cert } from "firebase-admin/app";
import { getDatabase } from "firebase-admin/database";
import { execFile } from "node:child_process";
import { promisify } from "node:util";
const execFileAsync = promisify(execFile);

const serviceAccount = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "{}");
const databaseURL = process.env.FIREBASE_DATABASE_URL;
const MAX = 10;
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

if (!serviceAccount.type || !databaseURL) {
  console.error("Faltan FIREBASE_SERVICE_ACCOUNT_JSON / FIREBASE_DATABASE_URL");
  process.exit(1);
}

const app = initializeApp({ credential: cert(serviceAccount), databaseURL });
const db = getDatabase(app);

const canonicalChannelId = (raw) => {
  const v = String(raw || "").trim();
  if (!v) return null;
  let m = v.match(/MPAD(UC[A-Za-z0-9_-]{22})/);
  if (m) return m[1];
  m = v.match(/(?:\/channel\/|\/browse\/|^)(UC[A-Za-z0-9_-]{22})/);
  if (m) return m[1];
  m = v.match(/MPAD(UC[A-Za-z0-9_-]+)/);
  if (m) return m[1];
  m = v.match(/(?:\/channel\/|\/browse\/|^)(UC[A-Za-z0-9_-]+)/);
  if (m) return m[1];
  if (v.startsWith("MPADUC")) return "UC" + v.slice(6).split("?")[0];
  return null;
};

const httpGet = async (url) => {
  try {
    const resp = await fetch(url, { headers: { "User-Agent": UA }, signal: AbortSignal.timeout(20000) });
    if (!resp.ok) return null;
    return await resp.text();
  } catch { return null; }
};

const extractInitialData = (html) => {
  const pushIdx = html.lastIndexOf("initialData.push");
  const searchFrom = pushIdx >= 0 ? pushIdx : 0;
  for (const from of [searchFrom, 0]) {
    let dataIdx = html.indexOf("data:", from);
    while (dataIdx >= 0) {
      let p = dataIdx + 5;
      while (p < html.length && /\s/.test(html[p])) p++;
      let startKey, endKey;
      if (html.startsWith("\\x27", p)) { startKey = "\\x27"; endKey = "\\x27"; }
      else if (html.startsWith("\\x22", p)) { startKey = "\\x22"; endKey = "\\x22"; }
      else if (html[p] === "'") { startKey = "'"; endKey = "'"; }
      else if (html[p] === '"') { startKey = '"'; endKey = '"'; }
      if (startKey) {
        const start = p + startKey.length;
        const end = html.indexOf(endKey, start);
        if (end >= 0) return decodeXhh(html.slice(start, end));
      }
      dataIdx = html.indexOf("data:", dataIdx + 5);
    }
  }
  return decodeXhh(html);
};
const decodeXhh = (s) => s.replace(/\\x([0-9A-Fa-f]{2})/g, (_, h) => String.fromCharCode(parseInt(h, 16)));

// best-effort: musicTwoRowItemRenderer + musicResponsiveListItemRenderer
const parseSingles = (data, limit) => {
  const SHELFS = ["Singles y EPs", "Singles & EPs", "Singles and EPs", "Singles"];
  const shelfStart = SHELFS.map((s) => data.indexOf(`"${s}"`)).filter((i) => i >= 0).sort((a, b) => a - b)[0];
  if (shelfStart == null || shelfStart < 0) return [];
  const region = data.slice(shelfStart, shelfStart + 200000);
  const out = []; const seen = new Set();

  const push = (name, browseId, videoId, year) => {
    if (!name || name === "Más") return;
    const key = browseId || videoId;
    if (!key || key === "MPAD" || seen.has(key)) return;
    seen.add(key); out.push({ name, browseId, videoId, year });
  };

  for (const block of region.split('"musicTwoRowItemRenderer"').slice(1)) {
    const id = block.match(/"browseEndpoint":\{\s*"browseId":"(MPREb_[A-Za-z0-9_-]+)"/)?.[1];
    const name = block.match(/"title":\{\s*"runs":\[\{\s*"text":"([^"]*)"/)?.[1] || block.match(/"title":\{"runs":\[\{"text":"([^"]*)"/)?.[1];
    const year = Number(block.match(/"subtitle":\{[\s\S]*?(\d{4})/)?.[1]) || null;
      push(unescapeJson(name), id, null, year);
    if (out.length >= limit) break;
  }
  if (out.length < limit) {
    for (const block of region.split('"musicResponsiveListItemRenderer"').slice(1)) {
      const id = block.match(/"browseId":"(MPREb_[A-Za-z0-9_-]+)"/)?.[1];
      const videoId = block.match(/"videoId":"([A-Za-z0-9_-]{11})"/)?.[1];
      const name = block.match(/"text":"([^"]+)"/)?.[1];
      push(unescapeJson(name), id, videoId, Number(block.match(/"subtitle":\{[\s\S]*?(\d{4})/)?.[1]) || null);
      if (out.length >= limit) break;
    }
  }
  return out.slice(0, limit);
};
const unescapeJson = (s) => (s ? s.replace(/\\"/g, '"').replace(/\\\\/g, "\\").replace(/\\\//g, "/") : s);

const resolveSingleTrack = async (browseId) => {
  if (!browseId) return null;
  const html = await httpGet(`https://music.youtube.com/browse/${browseId}?hl=es`);
  if (!html) return null;
  const decoded = decodeXhh(html);
  return decoded.match(/"videoId"\s*:\s*"([A-Za-z0-9_-]{11})"/)?.[1] || null;
};


const parsePublishJson = (json) => {
  const micro = json.microformat?.playerMicroformatRenderer;
  const raw = micro?.publishDate || micro?.uploadDate
    || json.videoDetails?.publishDate || json.videoDetails?.uploadDate
    || json.microformat?.publishedAt || json.microformat?.uploadDate
    || json.videoDetails?.publishedAt;
  if (!raw) return null;
  const ms = Date.parse(raw);
  return Number.isNaN(ms) ? null : ms;
};

const isYearPlaceholder = (ms) => {
  if (ms == null) return false;
  const d = new Date(ms);
  return d.getUTCMonth() === 0 && d.getUTCDate() === 1 && d.getUTCHours() === 0
    && d.getUTCMinutes() === 0 && d.getUTCSeconds() === 0 && d.getUTCMilliseconds() === 0;
};

// Necesita fecha exacta si no hay ninguna o si la guardada es solo el año.
// Una fecha exacta real que caiga en 1-ene (dateSource != year) se respeta.
const needsExactDate = (song) =>
  song.publishedAtMillis == null ||
  song.dateSource === "year" ||
  (!song.dateSource && isYearPlaceholder(song.publishedAtMillis));

const sameUtcDay = (a, b) => {
  if (a == null || b == null) return false;
  const da = new Date(a);
  const db = new Date(b);
  return da.getUTCFullYear() === db.getUTCFullYear()
    && da.getUTCMonth() === db.getUTCMonth()
    && da.getUTCDate() === db.getUTCDate();
};

const fetchViaInnertube = async (videoId) => {
  const url = `https://www.youtube.com/youtubei/v1/player?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8`;
  const body = JSON.stringify({
    context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl: "en", gl: "US" } },
    videoId,
  });
  try {
    const { stdout } = await execFileAsync("curl", [
      "-sS", "-m", "12", "-X", "POST", url,
      "-H", "Content-Type: application/json",
      "-H", `User-Agent: ${UA}`,
      "-d", body,
    ], { timeout: 20000, maxBuffer: 10 * 1024 * 1024 });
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

// `next` (datos de la página del vídeo) SÍ responde desde IPs de datacenter,
// a diferencia de player/watch. Devuelve `dateText` con el día exacto (sin hora).
const parseDateText = (text) => {
  const raw = String(text || "").match(/"dateText":\s*\{\s*"simpleText":\s*"([^"]+)"/)?.[1];
  if (!raw) return null;
  const cleaned = raw.replace(/^(?:Premiered|Streamed live on|Started streaming on|Uploaded|Live on)\s+/i, "");
  // `dateText` es solo día ("Dec 7, 2026"): forzamos UTC para que el resultado
  // no dependa de la zona horaria del runner (en local CEST restaba un día).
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

// Fecha de creación/publicación EN YOUTUBE (no addedAt/lastChecked).
const fetchPublishDate = async (videoId) => {
  const viaInnertube = await fetchViaInnertube(videoId);
  if (viaInnertube != null) return { publishedAtMillis: viaInnertube, dateSource: "youtube-innertube" };
  const viaWatch = await fetchViaWatch(videoId);
  if (viaWatch != null) return { publishedAtMillis: viaWatch, dateSource: "youtube-watch" };
  const viaNext = await fetchViaNext(videoId);
  if (viaNext != null) return { publishedAtMillis: viaNext, dateSource: "youtube-next" };
  return { publishedAtMillis: null, dateSource: null };
};

// Opcional: YOUTUBE_DATA_API_KEY (secret) -> fecha exacta oficial en lote.
const fetchPublishDatesViaDataApi = async (ids) => {
  const map = new Map();
  const key = process.env.YOUTUBE_DATA_API_KEY;
  if (!key || !ids.length) return map;
  for (let i = 0; i < ids.length; i += 50) {
    const chunk = ids.slice(i, i + 50);
    try {
      const resp = await fetch(
        `https://www.googleapis.com/youtube/v3/videos?part=snippet&id=${chunk.join(",")}&key=${key}`,
        { signal: AbortSignal.timeout(20000) },
      );
      if (!resp.ok) { console.log(`dataApi http=${resp.status}`); continue; }
      const json = await resp.json();
      for (const item of json.items || []) {
        const ms = Date.parse(item.snippet?.publishedAt || "");
        if (!Number.isNaN(ms)) map.set(item.id, ms);
      }
    } catch { /* siguiente lote */ }
  }
  return map;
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

const fetchSingles = async (artist, limit = MAX) => {
  const channelId = canonicalChannelId(artist.browseId || artist.channelId) || canonicalChannelId(artist.url);
  if (!channelId) return [];
  const mpad = `MPAD${channelId}`;
  const urls = [
    `https://music.youtube.com/browse/${mpad}?params=ggMIegYIAhoCAQI%3D`,
    `https://music.youtube.com/browse/${mpad}?hl=es`,
    `https://music.youtube.com/channel/${channelId}?hl=es`,
  ];
  for (const url of urls) {
    const html = await httpGet(url);
    if (!html) continue;
    const data = extractInitialData(html);
    if (!data) { console.log(`fetchSingles no data url=${url}`); continue; }
    const parsed = parseSingles(data, limit);
    console.log(`fetchSingles url=${url} dataLen=${data.length} singles=${data.includes("Singles y EPs")||data.includes("Singles & EPs")} twoRow=${data.includes("musicTwoRowItemRenderer")} responsive=${data.includes("musicResponsiveListItemRenderer")} MPREb=${data.includes("MPREb_")} parsed=${parsed.length}`);
    if (parsed.length) {
      const hits = [];
      for (const s of parsed) {
        const videoId = s.videoId || (await resolveSingleTrack(s.browseId));
        if (!videoId) continue;
        hits.push({ videoId, title: s.name, url: `https://music.youtube.com/watch?v=${videoId}`, year: s.year ?? null });
        if (hits.length >= limit) break;
      }
      if (hits.length) return hits;
    }
  }
  return [];
};

// YouTube Music (InnerTube): sí responde desde IPs de datacenter. Se usa como
// respaldo para leer la discografía cuando el shelf de singles está obsoleto.
const YTM_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8";
const ytmBrowse = async (browseId) => {
  try {
    const resp = await fetch(`https://music.youtube.com/youtubei/v1/browse?key=${YTM_KEY}&prettyPrint=false`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "User-Agent": UA,
        "X-YouTube-Client-Name": "67",
        "X-YouTube-Client-Version": "1.20240101.01.00",
        Origin: "https://music.youtube.com",
        Referer: "https://music.youtube.com/",
      },
      body: JSON.stringify({
        context: { client: { clientName: "WEB_REMIX", clientVersion: "1.20240101.01.00", hl: "es", gl: "ES" } },
        browseId,
      }),
      signal: AbortSignal.timeout(20000),
    });
    if (!resp.ok) return null;
    return await resp.json();
  } catch { return null; }
};

const runsText = (value) =>
  Array.isArray(value?.runs) ? value.runs.map((r) => r.text).filter(Boolean).join("") : "";

const collectRenderers = (node, key, out = []) => {
  if (!node || typeof node !== "object") return out;
  if (Array.isArray(node)) { node.forEach((item) => collectRenderers(item, key, out)); return out; }
  if (node[key]) out.push(node[key]);
  Object.values(node).forEach((value) => collectRenderers(value, key, out));
  return out;
};

const parseReleases = (json) => {
  const seen = new Set();
  const releases = [];
  for (const item of collectRenderers(json, "musicTwoRowItemRenderer")) {
    const browseId = item.navigationEndpoint?.browseEndpoint?.browseId;
    if (!browseId?.startsWith("MPREb_") || seen.has(browseId)) continue;
    seen.add(browseId);
    const subtitle = runsText(item.subtitle);
    const year = Number((subtitle.match(/\b(\d{4})\b/) || [])[1]) || null;
    releases.push({ browseId, title: runsText(item.title), year });
  }
  return releases;
};

const parseTracks = (json, fallbackTitle) => {
  const seen = new Set();
  const tracks = [];
  for (const item of collectRenderers(json, "musicResponsiveListItemRenderer")) {
    const videoId = item.playlistItemData?.videoId
      ?? item.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint?.videoId;
    if (!videoId || seen.has(videoId)) continue;
    seen.add(videoId);
    const title = (item.flexColumns ?? [])
      .map((col) => runsText(col.musicResponsiveListItemFlexColumnRenderer?.text))
      .filter(Boolean)[0] || fallbackTitle;
    tracks.push({ videoId, title });
  }
  return tracks;
};

// Respaldo: álbumes/singles recientes de la discografía (p. ej. Romeo Santos,
// cuyo shelf "Singles y EPs" se quedó en 2024 pero publicó un álbum en 2025).
const fetchDiscographyTracks = async (artist, limit, cutoffYear) => {
  const channelId = canonicalChannelId(artist.browseId || artist.channelId) || canonicalChannelId(artist.url);
  if (!channelId) return [];
  const json = await ytmBrowse(`MPAD${channelId}`);
  if (!json) return [];
  const releases = parseReleases(json)
    .filter((release) => release.year == null || release.year >= cutoffYear)
    .sort((a, b) => (b.year ?? 0) - (a.year ?? 0))
    .slice(0, 5);
  const hits = [];
  const seen = new Set();
  for (const release of releases) {
    const albumJson = await ytmBrowse(release.browseId);
    if (!albumJson) continue;
    for (const track of parseTracks(albumJson, release.title)) {
      if (seen.has(track.videoId)) continue;
      seen.add(track.videoId);
      hits.push({ videoId: track.videoId, title: track.title, url: `https://music.youtube.com/watch?v=${track.videoId}`, year: release.year ?? null });
      if (hits.length >= limit) return hits;
    }
  }
  return hits;
};

const snap = await db.ref("artists").once("value");
const artists = snap.val() || {};
let totalNew = 0;

for (const [id, artist] of Object.entries(artists)) {
  if (typeof artist === "string") continue; // no channel → no podemos comprobar novedades
  const name = artist.name || artist.artist || "";
  const channelId = canonicalChannelId(artist.browseId || artist.channelId) || canonicalChannelId(artist.url);
  if (!name || !channelId) { console.log(`skip ${id} ${name}: no canal UC`); continue; }

  const existing = Array.isArray(artist.songs) ? artist.songs : [];
  const existingIds = new Set(existing.map((s) => s.videoId || s.id).filter(Boolean));
  const cutoffYear = new Date().getUTCFullYear() - 1;
  let latest = await fetchSingles(artist, MAX);

  // Si el shelf de singles no tiene nada de los últimos 2 años, usar la
  // discografía (álbumes incluidos). Hay artistas cuyo shelf está congelado.
  const hasRecentSingle = latest.some((s) => s.year == null || s.year >= cutoffYear);
  if (!hasRecentSingle) {
    const discography = await fetchDiscographyTracks(artist, MAX, cutoffYear);
    if (discography.length) {
      console.log(`${name}: sin singles recientes; usando discografía (${discography.length})`);
      latest = discography;
    }
  }

  // si el scrape falla, NO borramos lo guardado
  const merged = (latest.length ? latest : existing).slice(0, MAX);

  // Fecha de creación/publicación EN YOUTUBE (`publishedAtMillis`), NO
  // addedAt/lastChecked. Si solo se conoce el año del shelf: placeholder 1-ene
  // con dateSource=year (la web muestra solo el año) y se reintenta la exacta.
  // Reutilizar fecha exacta ya guardada (mismo videoId) para no volver a pedirla.
  const existingById = new Map(existing.map((s) => [s.videoId || s.id, s]));
  for (const s of merged) {
    const prev = existingById.get(s.videoId);
    if (prev?.publishedAtMillis != null && !needsExactDate(prev)) {
      s.publishedAtMillis = prev.publishedAtMillis;
      s.dateSource = prev.dateSource ?? "youtube";
      s.year = s.year ?? prev.publishedYear ?? null;
    }
  }

  const needsExact = merged.filter(needsExactDate);
  const apiDates = needsExact.length
    ? await fetchPublishDatesViaDataApi(needsExact.map((s) => s.videoId))
    : new Map();
  await mapWithConcurrency(needsExact, 4, async (s) => {
    if (apiDates.has(s.videoId)) {
      s.publishedAtMillis = apiDates.get(s.videoId);
      s.dateSource = "youtube-api";
      return;
    }
    const exact = await fetchPublishDate(s.videoId);
    if (exact.publishedAtMillis != null) {
      s.publishedAtMillis = exact.publishedAtMillis;
      s.dateSource = exact.dateSource;
    } else if (s.year) {
      s.publishedAtMillis = Date.UTC(s.year, 0, 1);
      s.dateSource = "year";
    }
    // si no: conserva placeholder/null anterior
  });
  merged.sort((a, b) => (b.publishedAtMillis ?? 0) - (a.publishedAtMillis ?? 0));

  // "Nuevas" de esta pasada: ids del shelf que no estaban guardados.
  const detectedNew = latest
    .filter((s) => !existingIds.has(s.videoId))
    .map((s) => s.videoId)
    .slice(0, MAX);

  // Un 2º run el mismo día (Worker de Cloudflare + respaldo de GitHub) no debe
  // borrar el aviso "X nuevas": si no hay novedades reales y la última
  // comprobación fue hoy (UTC), o el scrape falló, se conservan las marcadas,
  // limitadas a las que siguen en la lista. Al día siguiente sin novedades,
  // el contador vuelve a 0.
  const previousNew = Array.isArray(artist.newVideoIds) ? artist.newVideoIds.filter(Boolean) : [];
  const mergedIds = new Set(merged.map((s) => s.videoId));
  const keepPrevious = detectedNew.length === 0
    && previousNew.length > 0
    && (latest.length === 0 || sameUtcDay(artist.lastChecked, Date.now()));
  const newVideoIds = detectedNew.length
    ? detectedNew
    : keepPrevious
      ? previousNew.filter((videoId) => mergedIds.has(videoId)).slice(0, MAX)
      : [];

  const songs = merged.map((s, i) => ({
    videoId: s.videoId,
    title: s.title || s.name || "",
    artist: name,
    uploader: name,
    url: s.url || `https://music.youtube.com/watch?v=${s.videoId}`,
    publishedAtMillis: s.publishedAtMillis ?? null,
    dateSource: s.dateSource ?? null,
    publishedYear: s.year ?? (s.publishedAtMillis ? new Date(s.publishedAtMillis).getUTCFullYear() : null),
    durationSeconds: s.durationSeconds ?? -1,
    isNew: newVideoIds.includes(s.videoId),
    // `songs[0]` = primera para el artista
    order: i,
  }));

  // `songs[0]` primero dentro del artista.
  const artistUpdate = {
    songs,
    newVideoIds,
    lastChecked: Date.now(),
    newSongsCount: newVideoIds.length,
  };
  await db.ref(`artists/${id}`).update(artistUpdate);
  totalNew += newVideoIds.length;
  console.log(`${name}: latest=${latest.length} kept=${songs.length} new=${detectedNew.length} flagged=${newVideoIds.length}`);
}

await db.ref("meta/newSongs").update({ totalNew, checkedAt: Date.now() });
console.log(`TOTAL new=${totalNew}`);
process.exit(0);
