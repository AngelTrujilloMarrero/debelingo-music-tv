export type Artist = {
  id: string;
  name: string;
  browseId?: string;
  url?: string;
  addedAt?: number;
  updatedAt?: number;
  songs?: Song[];
  newVideoIds?: string[];
  lastChecked?: number;
};

export type Song = {
  videoId: string;
  title: string;
  artist?: string;
  uploader?: string;
  url?: string;
  publishedAtMillis?: number | null;
  /** youtube-innertube | youtube-watch | youtube-api | year (solo año del shelf). */
  dateSource?: string | null;
  publishedYear?: number | null;
  durationSeconds?: number;
  isNew?: boolean;
  order?: number;
};

/** Fecha de salida más reciente del artista (`songs[0]` / max). */
export function latestReleaseMillis(artist: Artist): number {
  const ts = (artist.songs ?? [])
    .map((s) => s.publishedAtMillis ?? 0)
    .filter((n) => n > 0);
  return ts.length ? Math.max(...ts) : 0;
}

export type ArtistInput = {
  name: string;
  browseId?: string;
  url?: string;
};
