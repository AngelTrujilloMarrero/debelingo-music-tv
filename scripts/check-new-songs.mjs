// Daily check: latest singles/EPs per artist → /artists/{id}/songs (max 10)
// + /artists/{id}/newVideoIds (max 10) + lastChecked. Firebase Admin (service account).
// NOTE: `songs[0]` = most recent *by shelf order*; app also sorts by publishDate when known.
// YouTube scraping is best-effort and NOT verified here.

import admin from "firebase-admin";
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

admin.initializeApp({ credential: admin.credential.cert(serviceAccount), databaseURL });
const db = admin.database();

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
    const resp = await fetch(url, { headers: { "User-Agent": UA } });
    if (!resp.ok) { console.log(`fetchPublishDate http=${resp.status} videoId=${videoId}`); return null; }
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


const parsePublishJson = (json, videoId) => {
  const micro = json.microformat?.playerMicroformatRenderer;
  const raw = micro?.publishDate || micro?.uploadDate
    || json.videoDetails?.publishDate || json.videoDetails?.uploadDate
    || json.microformat?.publishedAt || json.microformat?.uploadDate
    || json.videoDetails?.publishedAt;
  if (!raw) return null;
  const ms = Date.parse(raw);
  return Number.isNaN(ms) ? null : ms;
};

const fetchPublishDate = async (videoId) => {
  if (!videoId) return null;
  const url = `https://www.youtube.com/youtubei/v1/player?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8`;
  const body = JSON.stringify({
    context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl: "es", gl: "ES" } },
    videoId,
  });
  // 1) curl (local funciona; Node fetch en CI a veces no recibe microformat)
  try {
    const { stdout } = await execFileAsync("curl", [
      "-sS", "-X", "POST", url,
      "-H", "Content-Type: application/json",
      "-H", `User-Agent: ${UA}`,
      "-d", body,
    ], { maxBuffer: 10 * 1024 * 1024 });
    const ms = parsePublishJson(JSON.parse(stdout || "{}"), videoId);
    if (ms != null) return ms;
  } catch (e) { /* siguiente */ }
  // 2) Node fetch
  try {
    const resp = await fetch(url, { method: "POST", headers: { "Content-Type": "application/json", "User-Agent": UA }, body });
    if (resp.ok) {
      const json = await resp.json();
      const ms = parsePublishJson(json, videoId);
      if (ms != null) return ms;
      console.log(`fetchPublishDate no raw videoId=${videoId} keys=${Object.keys(json).join(",")}`);
    }
  } catch { /* ignore */ }
  return null;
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
  const latest = await fetchSingles(artist, MAX);

  // si el scrape falla, NO borramos lo guardado
  const merged = (latest.length ? latest : existing).slice(0, MAX);

  // fecha real → orden cronológico de salida (más reciente → más vieja).
  for (const s of merged) {
    if (s.publishedAtMillis == null) s.publishedAtMillis = await fetchPublishDate(s.videoId);
    if (s.publishedAtMillis == null && s.year) s.publishedAtMillis = Date.UTC(s.year, 0, 1);
  }
  merged.sort((a, b) => (b.publishedAtMillis ?? 0) - (a.publishedAtMillis ?? 0));

  const newVideoIds = latest.filter((s) => !existingIds.has(s.videoId)).map((s) => s.videoId).slice(0, MAX);

  const songs = merged.map((s, i) => ({
    videoId: s.videoId,
    title: s.title || s.name || "",
    artist: name,
    uploader: name,
    url: s.url || `https://music.youtube.com/watch?v=${s.videoId}`,
    publishedAtMillis: s.publishedAtMillis ?? null,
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
  console.log(`${name}: latest=${latest.length} kept=${songs.length} new=${newVideoIds.length}`);
}

await db.ref("meta/newSongs").update({ totalNew, checkedAt: Date.now() });
console.log(`TOTAL new=${totalNew}`);
process.exit(0);
