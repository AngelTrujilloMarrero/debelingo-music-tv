import type { ArtistInput } from "../types";

export type ChannelKind = "topic" | "vevo" | "channel";

export type ChannelResult = {
  /** ID de canal de YouTube (UC…). */
  id: string;
  /** Nombre limpio que se guardará como artista. */
  name: string;
  /** Nombre original del canal, tal y como lo devuelve YouTube. */
  channelName: string;
  thumbnail?: string;
  description?: string;
  subscribers?: number;
  verified: boolean;
  kind: ChannelKind;
  /** Posición original del resultado, para conservar la relevancia. */
  rank: number;
};

const LAST_GOOD_KEY = "debelingo.channel.instance";
const INSTANCES_CACHE_KEY = "debelingo.channel.instances";
const INSTANCES_CACHE_TTL = 6 * 60 * 60 * 1000;
const INSTANCE_LIST_URL =
  "https://api.invidious.io/instances.json?sort_by=type,users";

/**
 * Instancias públicas de Invidious con API y CORS. La primera es la que
 * funciona hoy; el resto son alternativas por si esa cae.
 */
const KNOWN_INSTANCES = [
  "https://yt.chocolatemoo53.com",
  "https://yewtu.be",
  "https://invidious.nerdvpn.de",
  "https://inv.nadeko.net",
  "https://invidious.f5.si",
];

const YT_API_KEY = (
  import.meta.env.VITE_YOUTUBE_API_KEY as string | undefined
)?.trim();

function readStorage(key: string): string | null {
  try {
    return window.localStorage.getItem(key);
  } catch {
    return null;
  }
}

function writeStorage(key: string, value: string | null) {
  try {
    if (value) window.localStorage.setItem(key, value);
    else window.localStorage.removeItem(key);
  } catch {
    // Sin localStorage (modo privado estricto): se ignora.
  }
}

function unique(values: Array<string | null | undefined>): string[] {
  return [...new Set(values.filter((value): value is string => !!value))];
}

function instanceOrder(): string[] {
  const configured = (
    import.meta.env.VITE_INVIDIOUS_INSTANCE as string | undefined
  )?.trim();
  return unique([configured, readStorage(LAST_GOOD_KEY), ...KNOWN_INSTANCES]);
}

function cleanBaseUrl(value: string): string {
  return value.replace(/\/+$/, "");
}

function absolutize(url: string, base: string): string {
  if (url.startsWith("//")) return `https:${url}`;
  if (url.startsWith("/")) return `${cleanBaseUrl(base)}${url}`;
  return url;
}

function pickThumbnail(value: unknown, base: string): string | undefined {
  if (!Array.isArray(value)) return undefined;

  let best: { url: string; width: number } | undefined;
  for (const item of value) {
    if (!item || typeof item !== "object") continue;
    const candidate = item as { url?: unknown; width?: unknown };
    if (typeof candidate.url !== "string" || !candidate.url) continue;
    const width = typeof candidate.width === "number" ? candidate.width : 0;
    if (!best || width > best.width) {
      best = { url: candidate.url, width };
    }
  }

  return best ? absolutize(best.url, base) : undefined;
}

function classify(channelName: string): ChannelKind {
  if (/\s-\sTopic$/i.test(channelName)) return "topic";
  if (/VEVO$/i.test(channelName)) return "vevo";
  return "channel";
}

function cleanArtistName(channelName: string): string {
  const cleaned = channelName
    .replace(/\s+-\s+Topic$/i, "")
    .replace(/VEVO$/i, "")
    .replace(/\s{2,}/g, " ")
    .trim();
  return cleaned || channelName;
}

function kindWeight(kind: ChannelKind): number {
  if (kind === "topic") return 0;
  if (kind === "vevo") return 1;
  return 2;
}

function sortChannels(channels: ChannelResult[]): ChannelResult[] {
  return [...channels].sort(
    (a, b) =>
      kindWeight(a.kind) - kindWeight(b.kind) ||
      Number(b.verified) - Number(a.verified) ||
      a.rank - b.rank,
  );
}

/** Convierte un canal en el artista que se guarda en Firebase. */
export function channelToArtist(channel: ChannelResult): ArtistInput {
  return {
    name: channel.name,
    browseId: channel.id,
    url: `https://music.youtube.com/channel/${channel.id}`,
  };
}

async function fetchJson(
  url: string,
  signal: AbortSignal | undefined,
  timeoutMs = 9000,
): Promise<unknown> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  const forwardAbort = () => controller.abort();

  signal?.addEventListener("abort", forwardAbort, { once: true });

  try {
    const response = await fetch(url, {
      signal: controller.signal,
      headers: { Accept: "application/json" },
    });
    if (!response.ok) {
      throw new Error(`El servidor respondió ${response.status}`);
    }
    return await response.json();
  } finally {
    window.clearTimeout(timer);
    signal?.removeEventListener("abort", forwardAbort);
  }
}

type InvidiousChannel = {
  type?: unknown;
  author?: unknown;
  authorId?: unknown;
  authorThumbnails?: unknown;
  subCount?: unknown;
  authorVerified?: unknown;
  description?: unknown;
};

function mapInvidiousChannel(
  raw: unknown,
  base: string,
  index: number,
): ChannelResult | null {
  if (!raw || typeof raw !== "object") return null;
  const channel = raw as InvidiousChannel;
  if (channel.type !== "channel") return null;

  const id = typeof channel.authorId === "string" ? channel.authorId.trim() : "";
  const channelName =
    typeof channel.author === "string" ? channel.author.trim() : "";
  if (!/^UC[\w-]{22}$/.test(id) || !channelName) return null;

  return {
    id,
    name: cleanArtistName(channelName),
    channelName,
    thumbnail: pickThumbnail(channel.authorThumbnails, base),
    description:
      typeof channel.description === "string"
        ? channel.description.replace(/\s+/g, " ").trim() || undefined
        : undefined,
    subscribers:
      typeof channel.subCount === "number" ? channel.subCount : undefined,
    verified: channel.authorVerified === true,
    kind: classify(channelName),
    rank: index,
  };
}

async function searchInvidious(
  base: string,
  query: string,
  signal?: AbortSignal,
): Promise<ChannelResult[]> {
  const url =
    `${cleanBaseUrl(base)}/api/v1/search?` +
    new URLSearchParams({
      q: query,
      type: "channel",
      region: "ES",
    }).toString();

  const data = await fetchJson(url, signal);
  if (!Array.isArray(data)) {
    throw new Error("La búsqueda devolvió una respuesta inesperada");
  }

  const seen = new Set<string>();
  const channels: ChannelResult[] = [];
  data.forEach((raw, index) => {
    const channel = mapInvidiousChannel(raw, base, index);
    if (!channel || seen.has(channel.id)) return;
    seen.add(channel.id);
    channels.push(channel);
  });

  return sortChannels(channels);
}

type YouTubeSearchResponse = {
  items?: Array<{
    id?: { channelId?: string };
    snippet?: {
      title?: string;
      channelTitle?: string;
      description?: string;
      thumbnails?: {
        high?: { url?: string };
        medium?: { url?: string };
        default?: { url?: string };
      };
    };
  }>;
};

async function searchYouTubeApi(
  query: string,
  signal?: AbortSignal,
): Promise<ChannelResult[]> {
  if (!YT_API_KEY) return [];

  const url = new URL("https://www.googleapis.com/youtube/v3/search");
  url.searchParams.set("part", "snippet");
  url.searchParams.set("type", "channel");
  url.searchParams.set("maxResults", "20");
  url.searchParams.set("q", query);
  url.searchParams.set("key", YT_API_KEY);

  const data = (await fetchJson(url.toString(), signal)) as YouTubeSearchResponse;
  const items = Array.isArray(data.items) ? data.items : [];
  const seen = new Set<string>();
  const channels: ChannelResult[] = [];

  items.forEach((item, index) => {
    const id = item.id?.channelId;
    const channelName = (item.snippet?.title ?? item.snippet?.channelTitle)?.trim();
    if (!id || !/^UC[\w-]{22}$/.test(id) || !channelName || seen.has(id)) return;
    seen.add(id);

    const thumbnails = item.snippet?.thumbnails;
    channels.push({
      id,
      name: cleanArtistName(channelName),
      channelName,
      thumbnail:
        thumbnails?.high?.url ??
        thumbnails?.medium?.url ??
        thumbnails?.default?.url,
      description: item.snippet?.description?.trim() || undefined,
      verified: false,
      kind: classify(channelName),
      rank: index,
    });
  });

  return sortChannels(channels);
}

type CachedInstances = { at: number; list: string[] };

function readInstancesCache(): string[] {
  try {
    const raw = window.localStorage.getItem(INSTANCES_CACHE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw) as CachedInstances;
    if (
      !parsed ||
      typeof parsed.at !== "number" ||
      !Array.isArray(parsed.list) ||
      Date.now() - parsed.at > INSTANCES_CACHE_TTL
    ) {
      return [];
    }
    return parsed.list.filter((value): value is string => typeof value === "string");
  } catch {
    return [];
  }
}

async function discoverInstances(
  signal?: AbortSignal,
): Promise<string[]> {
  const cached = readInstancesCache();
  if (cached.length) return cached;

  try {
    const data = await fetchJson(INSTANCE_LIST_URL, signal, 6000);
    if (!Array.isArray(data)) return [];

    const list = unique(
      data
        .filter((entry): entry is [string, Record<string, unknown>] => Array.isArray(entry))
        .map(([, meta]) => {
          if (!meta || typeof meta !== "object") return null;
          if (meta.type !== "https" || meta.api !== true) return null;
          return typeof meta.uri === "string" ? meta.uri : null;
        }),
    );

    if (list.length) {
      writeStorage(
        INSTANCES_CACHE_KEY,
        JSON.stringify({ at: Date.now(), list } satisfies CachedInstances),
      );
    }
    return list;
  } catch {
    return [];
  }
}

/**
 * Busca canales de YouTube. Usa la API oficial si hay clave configurada
 * (VITE_YOUTUBE_API_KEY) y, si no, instancias públicas de Invidious.
 */
export async function searchChannels(
  query: string,
  signal?: AbortSignal,
): Promise<ChannelResult[]> {
  const cleanQuery = query.trim();
  if (cleanQuery.length < 2) return [];

  if (YT_API_KEY) {
    try {
      return await searchYouTubeApi(cleanQuery, signal);
    } catch (error) {
      if (signal?.aborted) throw error;
      // Si la clave falla, seguimos con Invidious.
    }
  }

  let lastError: unknown;

  for (const base of instanceOrder()) {
    try {
      const channels = await searchInvidious(base, cleanQuery, signal);
      writeStorage(LAST_GOOD_KEY, base);
      return channels;
    } catch (error) {
      if (signal?.aborted) throw error;
      lastError = error;
    }
  }

  for (const base of await discoverInstances(signal)) {
    if (instanceOrder().includes(base)) continue;
    try {
      const channels = await searchInvidious(base, cleanQuery, signal);
      writeStorage(LAST_GOOD_KEY, base);
      return channels;
    } catch (error) {
      if (signal?.aborted) throw error;
      lastError = error;
    }
  }

  if (lastError) {
    console.warn("[buscador de canales] todas las fuentes fallaron", lastError);
  }
  throw new Error(
    "No se pudo buscar canales. Revisa tu conexión, reintenta o añade el enlace a mano.",
  );
}
