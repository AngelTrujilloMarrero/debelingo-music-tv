// Sonda temporal: API browse de YouTube Music desde GitHub Actions.
const KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8";
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const H = { "Content-Type": "application/json", "User-Agent": UA, "X-YouTube-Client-Name": "67", "X-YouTube-Client-Version": "1.20240101.01.00", Origin: "https://music.youtube.com", Referer: "https://music.youtube.com/" };
const ctx = { client: { clientName: "WEB_REMIX", clientVersion: "1.20240101.01.00", hl: "es", gl: "ES" } };
async function browse(browseId, params) {
  const r = await fetch(`https://music.youtube.com/youtubei/v1/browse?key=${KEY}&prettyPrint=false`, {
    method: "POST", headers: H, body: JSON.stringify({ context: ctx, browseId, ...(params ? { params } : {}) }),
    signal: AbortSignal.timeout(20000),
  });
  return { status: r.status, text: await r.text() };
}
const artist = await browse("MPADUCpB_98tUTs3zSiOxZuGPnOA");
console.log("artist", artist.status, "len", artist.text.length, "album2025", artist.text.includes("Better Late Than Never"), "MPREb", [...artist.text.matchAll(/MPREb_/g)].length);
const album = await browse("MPREb_h7uq4OoLc2M");
const ids = [...new Set([...album.text.matchAll(/"videoId":"([A-Za-z0-9_-]{11})"/g)].map(m => m[1]))];
console.log("album", album.status, "len", album.text.length, "videoIds", ids.length, ids.slice(0, 5));
