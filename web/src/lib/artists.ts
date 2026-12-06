import {
  onValue,
  push,
  ref,
  remove,
  serverTimestamp,
  set,
  update,
  type Unsubscribe,
} from "firebase/database";
import { db } from "../firebase";
import type { Artist, ArtistInput } from "../types";

const artistsRef = () => ref(db, "artists");

function asText(value: unknown): string | undefined {
  return typeof value === "string" && value.trim() ? value.trim() : undefined;
}

function asNumber(value: unknown): number | undefined {
  return typeof value === "number" ? value : undefined;
}

/** Acepta tanto el formato nuevo ({ name, browseId }) como strings sueltos. */
function normalizeArtist(id: string, raw: unknown): Artist | null {
  if (typeof raw === "string") {
    const name = raw.trim();
    return name ? { id, name } : null;
  }
  if (!raw || typeof raw !== "object") return null;

  const value = raw as Record<string, unknown>;
  const name = asText(value.name) ?? asText(value.artist);
  if (!name) return null;

  return {
    id,
    name,
    browseId: asText(value.browseId) ?? asText(value.channelId),
    url: asText(value.url),
    addedAt: asNumber(value.addedAt),
    updatedAt: asNumber(value.updatedAt),
  };
}

export function listenArtists(
  onData: (artists: Artist[]) => void,
  onError: (error: Error) => void,
): Unsubscribe {
  return onValue(
    artistsRef(),
    (snapshot) => {
      const value = snapshot.val() as Record<string, unknown> | null;
      if (!value) {
        onData([]);
        return;
      }

      const artists = Object.entries(value)
        .map(([id, raw]) => normalizeArtist(id, raw))
        .filter((artist): artist is Artist => artist !== null)
        .sort((a, b) =>
          a.name.localeCompare(b.name, "es", { sensitivity: "base" }),
        );

      onData(artists);
    },
    onError,
  );
}

export async function addArtist(input: ArtistInput): Promise<void> {
  const newRef = push(artistsRef());
  await set(newRef, {
    name: input.name.trim(),
    ...(input.browseId ? { browseId: input.browseId } : {}),
    ...(input.url ? { url: input.url } : {}),
    addedAt: serverTimestamp(),
  });
}

export async function updateArtist(
  id: string,
  input: ArtistInput,
): Promise<void> {
  await update(ref(db, `artists/${id}`), {
    name: input.name.trim(),
    browseId: input.browseId ?? null,
    url: input.url ?? null,
    updatedAt: serverTimestamp(),
  });
}

export async function deleteArtist(id: string): Promise<void> {
  await remove(ref(db, `artists/${id}`));
}

const UC_ID = /\b(UC[\w-]{22})\b/;

/**
 * Saca el ID de canal (UC…) de un enlace de YouTube Music, o acepta un ID
 * pegado directamente. Devuelve {} si el texto no es un enlace/ID válido.
 */
export function parseArtistRef(raw: string): {
  browseId?: string;
  url?: string;
} {
  const value = raw.trim();
  if (!value) return {};

  const uc = value.match(UC_ID);
  if (uc) return { browseId: uc[1] };

  if (/^https?:\/\//i.test(value)) return { url: value };
  if (value.startsWith("@")) return { url: `https://www.youtube.com/${value}` };

  return {};
}

export function ytMusicSearchUrl(name: string): string {
  const query = name.trim() || "música";
  return `https://music.youtube.com/search?q=${encodeURIComponent(query)}`;
}
