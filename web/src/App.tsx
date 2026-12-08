import { useEffect, useMemo, useState } from "react";
import { onAuthStateChanged, signOut, type User } from "firebase/auth";
import { auth } from "./firebase";
import {
  addArtist,
  deleteArtist,
  listenArtists,
  updateArtist,
} from "./lib/artists";
import type { Artist, ArtistInput } from "./types";
import { Login } from "./components/Login";
import { ArtistForm } from "./components/ArtistForm";
import { ArtistRow } from "./components/ArtistRow";
import { ChannelPicker } from "./components/ChannelPicker";

/**
 * Inicio de la ventana de la lista: 00:00 UTC del 1 de enero del año anterior,
 * la misma «últimos 2 años naturales» que usa la cola de la TV.
 */
function recentWindowStartMillis(now: Date = new Date()): number {
  return Date.UTC(now.getUTCFullYear() - 1, 0, 1);
}

/**
 * Si la fecha es solo un año (placeholder 1-ene o dateSource=year), no hay un
 * día exacto: se formatea como año suelto.
 */
function isYearOnlyDate(song: {
  publishedAtMillis?: number | null;
  dateSource?: string | null;
}): { yearOnly: boolean; year?: number } {
  if (!song.publishedAtMillis) return { yearOnly: true };
  const d = new Date(song.publishedAtMillis);
  const isJan1 =
    d.getUTCMonth() === 0 &&
    d.getUTCDate() === 1 &&
    d.getUTCHours() === 0 &&
    d.getUTCMinutes() === 0 &&
    d.getUTCSeconds() === 0;
  // Solo es "año suelto" si lo dice dateSource=year, o si es un 1-ene sin
  // fuente (datos antiguos). Una fecha exacta real (p. ej. youtube-next) que
  // caiga en 1 de enero debe mostrarse como día/mes/año.
  const yearOnly = song.dateSource === "year" || (!song.dateSource && isJan1);
  return { yearOnly, year: d.getUTCFullYear() };
}

export default function App() {
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [artists, setArtists] = useState<Artist[]>([]);
  const [listError, setListError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(
    () =>
      onAuthStateChanged(auth, (nextUser) => {
        setUser(nextUser);
        setAuthReady(true);
      }),
    [],
  );

  useEffect(() => {
    if (!user) {
      setArtists([]);
      return;
    }
    setListError(null);
    return listenArtists(setArtists, (error) => setListError(error.message));
  }, [user]);

  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(() => setMessage(null), 4500);
    return () => window.clearTimeout(timer);
  }, [message]);

  const withReference = useMemo(
    () => artists.filter((artist) => artist.browseId || artist.url).length,
    [artists],
  );

  // El panel de artistas se muestra alfabéticamente (ignorando tildes/mayúsculas).
  const sortedArtists = useMemo(
    () =>
      [...artists].sort((a, b) =>
        a.name.localeCompare(b.name, "es", { sensitivity: "base" }),
      ),
    [artists],
  );

  const windowStartYear = new Date().getUTCFullYear() - 1;

  // Lista SIMPLE global (no por artista): cronológica de salida, más reciente → más vieja.
  // Solo se muestran las canciones creadas en los últimos 2 años naturales.
  const allSongs = useMemo(() => {
    const cutoffMillis = recentWindowStartMillis();
    const rows = artists
      .flatMap((artist) =>
        (artist.songs ?? []).map((song) => ({
          ...song,
          artistName: song.artist ?? artist.name,
          artistId: artist.id,
          isNew: song.isNew || (artist.newVideoIds ?? []).includes(song.videoId),
        })),
      )
      // Sin fecha utilizable no se puede garantizar que esté dentro de la ventana.
      .filter(
        (song) =>
          song.publishedAtMillis != null &&
          song.publishedAtMillis >= cutoffMillis,
      );
    rows.sort((a, b) => (b.publishedAtMillis ?? 0) - (a.publishedAtMillis ?? 0));
    return rows;
  }, [artists]);

  // Fecha de creación EN YOUTUBE. Si solo hay año (placeholder 1-ene / dateSource=year),
  // se muestra solo el año, no un 1 de enero inventado.
  const formatSongDate = (song: { publishedAtMillis?: number | null; dateSource?: string | null; publishedYear?: number | null }) => {
    if (!song.publishedAtMillis) return song.publishedYear ? String(song.publishedYear) : "sin fecha";
    const { yearOnly, year } = isYearOnlyDate(song);
    if (yearOnly) return String(song.publishedYear ?? year);
    // Las fechas de `youtube-next` son solo día (00:00 UTC): formatear en UTC
    // evita que en husos negativos (Latinoamérica) se muestre el día anterior.
    return new Date(song.publishedAtMillis).toLocaleDateString("es-ES", { day: "2-digit", month: "short", year: "numeric", timeZone: "UTC" });
  };

  async function handleAdd(input: ArtistInput) {
    const browseId = input.browseId?.trim();
    const duplicate =
      (browseId && artists.some((artist) => artist.browseId === browseId)) ||
      (!browseId &&
        input.url &&
        artists.some((artist) => artist.url === input.url));

    if (duplicate) {
      setMessage(`«${input.name}» ya está en la lista.`);
      return;
    }

    setBusy(true);
    try {
      await addArtist(input);
      setMessage(`«${input.name}» añadido a la lista.`);
    } catch (cause) {
      setMessage(`No se pudo añadir: ${(cause as Error).message}`);
      throw cause;
    } finally {
      setBusy(false);
    }
  }

  async function handleUpdate(id: string, input: ArtistInput) {
    setBusy(true);
    try {
      await updateArtist(id, input);
      setMessage(`«${input.name}» actualizado.`);
    } finally {
      setBusy(false);
    }
  }

  async function handleDelete(artist: Artist) {
    if (!window.confirm(`¿Borrar a «${artist.name}» de la lista?`)) return;
    setBusy(true);
    try {
      await deleteArtist(artist.id);
      setMessage(`«${artist.name}» borrado.`);
    } catch (cause) {
      setMessage(`No se pudo borrar: ${(cause as Error).message}`);
    } finally {
      setBusy(false);
    }
  }

  if (!authReady) {
    return <div className="boot">Cargando panel…</div>;
  }

  if (!user) {
    return <Login />;
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="brand-logo" aria-hidden="true">
            ♪
          </span>
          <div>
            <strong>DeBelingo Music TV</strong>
            <span className="muted">Panel de artistas</span>
          </div>
        </div>
        <div className="user">
          <span className="muted">{user.email}</span>
          <button
            className="btn ghost"
            type="button"
            onClick={() => void signOut(auth)}
          >
            Salir
          </button>
        </div>
      </header>

      <main>
        <section className="panel">
          <div className="panel-head">
            <h2>Añadir artistas</h2>
            <span className="muted">
              Busca el canal, elígelo y se guarda su ID para la TV
            </span>
          </div>
          <ChannelPicker artists={artists} busy={busy} onPick={handleAdd} />
          <details className="manual-add">
            <summary>Añadir a mano (enlace o ID de YouTube Music)</summary>
            <ArtistForm
              busy={busy}
              onSubmit={handleAdd}
              autoFocus={false}
            />
          </details>
        </section>

        {message && <div className="notice">{message}</div>}
        {listError && (
          <div className="notice error">
            No se pudo leer la lista: {listError}
          </div>
        )}

        <section className="panel">
          <div className="panel-head">
            <h2>
              Canciones <span className="count">{allSongs.length}</span>
            </h2>
            <span className="muted">
              últimos 2 años (desde {windowStartYear}) · más reciente → más
              antigua
            </span>
          </div>
          {allSongs.length === 0 ? (
            <p className="empty">Sin canciones de los últimos 2 años. El workflow `new-songs` rellena `songs`.</p>
          ) : (
            <ol className="artist-songs songs-global">
              {allSongs.map((song, i) => (
                <li key={`${song.artistId}:${song.videoId}`} className="artist-song">
                  <span className="song-order">{i + 1}</span>
                  {song.url ? <a href={song.url} target="_blank" rel="noreferrer">{song.title}</a> : <span>{song.title}</span>}
                  <span className="muted">· {song.artistName}</span>
                  {song.isNew && <span className="chip chip-ok">nueva</span>}
                  <span className="song-date">
                    {formatSongDate(song)}
                  </span>
                </li>
              ))}
            </ol>
          )}
        </section>

        <section className="panel">
          <div className="panel-head">
            <h2>
              Artistas <span className="count">{artists.length}</span>
            </h2>
            <span className="muted">
              orden alfabético · {withReference} con enlace ·{" "}
              {artists.length - withReference} solo nombre
            </span>
          </div>

          {artists.length === 0 ? (
            <p className="empty">
              Todavía no hay artistas. Añade el primero arriba: la TV los leerá
              en cuanto abras la app.
            </p>
          ) : (
            <ul className="artist-list">
              {sortedArtists.map((artist) => (
                <ArtistRow
                  key={artist.id}
                  artist={artist}
                  busy={busy}
                  onSave={handleUpdate}
                  onDelete={handleDelete}
                />
              ))}
            </ul>
          )}
        </section>

        <details className="panel">
          <summary>Cómo funciona y qué espera la TV</summary>
          <ol className="steps">
            <li>
              Busca el canal arriba y pulsa «Añadir». Se guarda en{" "}
              <code>/artists</code> con su ID (UC…). La TV solo lee: no puede
              modificar nada.
            </li>
            <li>
              Cada artista se guarda como{" "}
              <code>{`{ name, browseId?, url?, addedAt }`}</code>. También se
              aceptan strings sueltos antiguos.
            </li>
            <li>
              Los canales «- Topic» son el catálogo de YouTube Music y evitan
              confusiones con homónimos. Si el buscador no encuentra el
              artista, abre YouTube Music, copia su enlace y pégalo en «Añadir
              a mano».
            </li>
            <li>
              La TV buscará las novedades de cada artista y repartirá las 100
              canciones entre todos (si hay 100 artistas, una por artista).
            </li>
          </ol>
        </details>
      </main>
    </div>
  );
}
