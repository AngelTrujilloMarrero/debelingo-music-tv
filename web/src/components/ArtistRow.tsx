import { useState } from "react";
import type { Artist, ArtistInput } from "../types";
import { ArtistForm } from "./ArtistForm";

type Props = {
  artist: Artist;
  busy: boolean;
  onSave: (id: string, input: ArtistInput) => Promise<void>;
  onDelete: (artist: Artist) => Promise<void>;
};

function formatSongDate(timestamp?: number | null): string | null {
  if (!timestamp) return null;
  try {
    return new Date(timestamp).toLocaleDateString("es-ES", { day: "2-digit", month: "short", year: "numeric" });
  } catch { return null; }
}

function sortedSongs(artist: Artist) {
  return [...(artist.songs ?? [])].sort((a, b) => (b.publishedAtMillis ?? 0) - (a.publishedAtMillis ?? 0)).slice(0, 10);
}

function formatDate(timestamp?: number): string | null {
  if (!timestamp) return null;
  try {
    return new Date(timestamp).toLocaleDateString("es-ES", {
      day: "2-digit",
      month: "short",
      year: "numeric",
    });
  } catch {
    return null;
  }
}

export function ArtistRow({ artist, busy, onSave, onDelete }: Props) {
  const [editing, setEditing] = useState(false);

  if (editing) {
    return (
      <li className="artist-row editing">
        <ArtistForm
          initial={artist}
          busy={busy}
          submitLabel="Guardar cambios"
          onSubmit={async (input) => {
            await onSave(artist.id, input);
            setEditing(false);
          }}
          onCancel={() => setEditing(false)}
        />
      </li>
    );
  }

  const reference = artist.browseId ?? artist.url ?? null;
  const added = formatDate(artist.addedAt);

  return (
    <li className="artist-row">
      <div className="artist-main">
        <div className="artist-title">
          <span className="artist-name">{artist.name}</span>
          <span
            className={`chip ${reference ? "chip-ok" : "chip-warn"}`}
            title={
              reference
                ? "La TV puede abrir el artista directamente"
                : "La TV tendrá que buscar por nombre"
            }
          >
            {artist.browseId ? "ID" : artist.url ? "Enlace" : "Solo nombre"}
          </span>
        </div>

        {reference ? (
          <span className="artist-ref" title={reference}>
            {reference}
          </span>
        ) : (
          <span className="artist-ref warn">
            Sin enlace: puede confundirse con otro artista homónimo.
          </span>
        )}

        {added && <span className="artist-date">Añadido el {added}</span>}

        {/* Canciones guardadas (máx. 10): más reciente → más vieja. */}
        {sortedSongs(artist).length > 0 ? (
          <ol className="artist-songs">
            {sortedSongs(artist).map((song, i) => (
              <li key={song.videoId} className="artist-song">
                <span className="song-order">{i + 1}</span>
                {song.url ? (
                  <a href={song.url} target="_blank" rel="noreferrer">{song.title}</a>
                ) : (
                  <span>{song.title}</span>
                )}
                {song.isNew && <span className="chip chip-ok">nueva</span>}
                {formatSongDate(song.publishedAtMillis) && (
                  <span className="song-date">{formatSongDate(song.publishedAtMillis)}</span>
                )}
              </li>
            ))}
          </ol>
        ) : (
          <span className="artist-ref warn">Sin canciones guardadas todavía.</span>
        )}
      </div>

      <div className="artist-actions">
        <button
          className="btn ghost"
          type="button"
          onClick={() => setEditing(true)}
          disabled={busy}
        >
          Editar
        </button>
        <button
          className="btn danger"
          type="button"
          onClick={() => onDelete(artist)}
          disabled={busy}
        >
          Borrar
        </button>
      </div>
    </li>
  );
}
