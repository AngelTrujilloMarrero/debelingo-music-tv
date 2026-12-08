// Sonda temporal: comprueba desde GitHub Actions qué métodos devuelven la
// fecha exacta de publicación de YouTube (IPs de datacenter). Se elimina tras
// diagnosticar. Uso: node scripts/date-probe.mjs
const UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
const KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8";
const IDS = ["pK060iUFWXg", "HdRDXV-Qkdc", "tvThXiRCfZc"];

const microDate = (json) => {
  const micro = json?.microformat?.playerMicroformatRenderer;
  return micro?.publishDate || micro?.uploadDate || json?.videoDetails?.publishDate || null;
};

async function player(videoId, client) {
  try {
    const resp = await fetch(`https://www.youtube.com/youtubei/v1/player?key=${KEY}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "User-Agent": client.ua || UA },
      body: JSON.stringify({ context: { client }, videoId }),
      signal: AbortSignal.timeout(15000),
    });
    const text = await resp.text();
    let json = {};
    try { json = JSON.parse(text); } catch { /* no json */ }
    return {
      http: resp.status,
      status: json.playabilityStatus?.status ?? null,
      date: microDate(json),
      len: text.length,
    };
  } catch (e) { return { error: String(e?.message || e) }; }
}

async function nextDate(videoId, hl = "en") {
  try {
    const resp = await fetch(`https://www.youtube.com/youtubei/v1/next?key=${KEY}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "User-Agent": UA },
      body: JSON.stringify({
        context: { client: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl, gl: "US" } },
        videoId,
      }),
      signal: AbortSignal.timeout(15000),
    });
    const text = await resp.text();
    const dateText = text.match(/"dateText":\{"simpleText":"([^"]+)"/)?.[1] ?? null;
    return { http: resp.status, dateText, len: text.length };
  } catch (e) { return { error: String(e?.message || e) }; }
}

async function watchDate(videoId) {
  try {
    const resp = await fetch(`https://www.youtube.com/watch?v=${videoId}&hl=en&gl=US&bpctr=9999999999&has_verified=1`, {
      headers: {
        "User-Agent": UA,
        "Accept-Language": "en-US,en;q=0.9",
        Cookie: "CONSENT=YES+cb.20240101-00-p0.en+FX+000; SOCS=CAI",
      },
      signal: AbortSignal.timeout(25000),
    });
    const html = await resp.text();
    const m = html.match(/"publishDate":"([^"]+)"/) || html.match(/"uploadDate":"([^"]+)"/);
    return {
      http: resp.status,
      date: m?.[1] ?? null,
      bot: /not a bot|unusual traffic/i.test(html),
      len: html.length,
    };
  } catch (e) { return { error: String(e?.message || e) }; }
}

async function invidious(videoId) {
  const bases = ["https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://iv.melmac.space"];
  const out = {};
  for (const base of bases) {
    try {
      const resp = await fetch(`${base}/api/v1/videos/${videoId}`, { signal: AbortSignal.timeout(12000) });
      const text = await resp.text();
      let published = null;
      try { published = JSON.parse(text).published ?? null; } catch { /* no json */ }
      out[base] = { http: resp.status, published };
    } catch (e) { out[base] = { error: String(e?.message || e) }; }
  }
  return out;
}

for (const id of IDS) {
  console.log(`\n=== ${id} ===`);
  const clients = {
    WEB: { clientName: "WEB", clientVersion: "2.20240101.00.00", hl: "en", gl: "US" },
    ANDROID: {
      clientName: "ANDROID", clientVersion: "19.09.37", androidSdkVersion: 30,
      hl: "en", gl: "US", userAgent: "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip",
      ua: "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip",
    },
    IOS: {
      clientName: "IOS", clientVersion: "19.09.3", deviceModel: "iPhone14,3",
      hl: "en", gl: "US", userAgent: "com.google.ios.youtube/19.09.3 (iPhone14,3; U; CPU iOS 16_5 like Mac OS X)",
      ua: "com.google.ios.youtube/19.09.3 (iPhone14,3; U; CPU iOS 16_5 like Mac OS X)",
    },
    TVHTML5: { clientName: "TVHTML5", clientVersion: "7.20240101.13.00", hl: "en", gl: "US" },
    MWEB: { clientName: "MWEB", clientVersion: "2.20240101.01.00", hl: "en", gl: "US" },
  };
  for (const [name, client] of Object.entries(clients)) {
    console.log(`player ${name}:`, JSON.stringify(await player(id, client)));
  }
  console.log("next en:", JSON.stringify(await nextDate(id, "en")));
  console.log("next es:", JSON.stringify(await nextDate(id, "es")));
  console.log("watch:", JSON.stringify(await watchDate(id)));
  console.log("invidious:", JSON.stringify(await invidious(id)));
}
