// Sonda temporal: comprueba desde GitHub Actions si el endpoint `next` de
// YouTube devuelve la fecha exacta (dateText). Se elimina tras diagnosticar.
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8";
const IDS = ["_W8164oJJiA", "0XW4MVte-aE", "2-NkuLjtGNY", "1ZogzdKgtOA", "N0YOdotjHwo", "RCwkz4H2XiA", "pK060iUFWXg"];

async function nextDate(videoId, hl = "en") {
  try {
    const resp = await fetch(`https://www.youtube.com/youtubei/v1/next?key=${KEY}&prettyPrint=false`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "User-Agent": UA },
      body: JSON.stringify({
        context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl, gl: "US" } },
        videoId,
      }),
      signal: AbortSignal.timeout(20000),
    });
    const text = await resp.text();
    const m = text.match(/"dateText":\s*\{\s*"simpleText":\s*"([^"]+)"/);
    return { http: resp.status, dateText: m?.[1] ?? null, len: text.length };
  } catch (e) { return { error: String(e?.message || e) }; }
}

for (const id of IDS) {
  console.log(id, JSON.stringify(await nextDate(id)));
}
