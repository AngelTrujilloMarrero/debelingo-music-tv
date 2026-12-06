import { useEffect, useId, useMemo, useState } from "react";
import type { Artist, ArtistInput } from "../types";
import {
  channelToArtist,
  searchChannels,
  type ChannelResult,
} from "../lib/channels";

type Props = {
  artists: Artist[];
  busy?: boolean;
  onPick: (input: ArtistInput) => Promise<void>;
};

function compactNumber(value: number): string {
  return new Intl.NumberFormat("es-ES", {
    notation: "compact",
    maximumFractionDigits: 1,
  }).format(value);
}

function channelMeta(channel: ChannelResult): string {
  const parts: string[] = [];
  if (channel.subscribers && channel.subscribers > 0) {
    parts.push(`${compactNumber(channel.subscribers)} suscriptores`);
  }
  if (channel.kind === "topic") {
    parts.push("Catálogo de YouTube Music");
  } else if (channel.kind === "vevo") {
    parts.push("Canal VEVO");
  } else {
    parts.push("Canal de YouTube");
  }
  return parts.join(" · ");
}

function Badges({ channel }: { channel: ChannelResult }) {
  return (
    <>
      {channel.kind === "topic" && (
        <span className="chip chip-music">Música</span>
      )}
      {channel.kind === "vevo" && <span className="chip chip-vevo">VEVO</span>}
      {channel.verified && (
        <span className="chip chip-verified">Verificado</span>
      )}
    </>
  );
}

export function ChannelPicker({ artists, busy = false, onPick }: Props) {
  const id = useId();
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<ChannelResult[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [searched, setSearched] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [picking, setPicking] = useState<string | null>(null);

  const cleanQuery = query.trim();

  const knownIds = useMemo(() => {
    const ids = new Set<string>();
    for (const artist of artists) {
      if (artist.browseId) ids.add(artist.browseId);
      const fromUrl = artist.url?.match(/UC[\w-]{22}/);
      if (fromUrl) ids.add(fromUrl[0]);
    }
    return ids;
  }, [artists]);

  useEffect(() => {
    if (cleanQuery.length < 2) {
      setResults([]);
      setError(null);
      setSearched(null);
      setLoading(false);
      return;
    }

    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      setLoading(true);
      setError(null);
      try {
        const channels = await searchChannels(cleanQuery, controller.signal);
        if (controller.signal.aborted) return;
        setResults(channels);
        setSearched(cleanQuery);
      } catch (cause) {
        if (controller.signal.aborted) return;
        setResults([]);
        setSearched(cleanQuery);
        setError(
          cause instanceof Error
            ? cause.message
            : "No se pudo buscar canales.",
        );
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    }, 450);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [cleanQuery, attempt]);

  async function pick(channel: ChannelResult) {
    if (busy || picking || knownIds.has(channel.id)) return;
    setPicking(channel.id);
    setError(null);
    try {
      await onPick(channelToArtist(channel));
      setQuery("");
      setResults([]);
      setSearched(null);
    } catch (cause) {
      setError(
        cause instanceof Error ? cause.message : "No se pudo añadir el canal.",
      );
    } finally {
      setPicking(null);
    }
  }

  return (
    <div className="channel-picker" aria-busy={loading}>
      <div className="channel-search">
        <label className="field" htmlFor={`${id}-query`}>
          <span>Buscar canal de YouTube</span>
          <div className="search-box">
            <input
              id={`${id}-query`}
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Daft Punk, Rosalía, The Weeknd…"
              autoComplete="off"
              spellCheck={false}
              aria-describedby={`${id}-hint`}
            />
            {loading && (
              <span className="search-spinner" aria-hidden="true" />
            )}
          </div>
        </label>
        <p className="channel-hint" id={`${id}-hint`}>
          Escribe al menos 2 letras. Los canales <strong>- Topic</strong> son el
          catálogo musical de YouTube Music: si aparecen, suelen ser la mejor
          opción para la TV.
        </p>
      </div>

      {error && (
        <div className="form-error channel-error">
          <span>{error}</span>
          {cleanQuery.length >= 2 && (
            <button
              className="link-btn"
              type="button"
              onClick={() => setAttempt((value) => value + 1)}
            >
              Reintentar
            </button>
          )}
        </div>
      )}

      {loading && results.length === 0 && !error && (
        <p className="channel-status" role="status">
          Buscando canales…
        </p>
      )}

      {results.length > 0 && (
        <>
          <p className="channel-status">
            {results.length} {results.length === 1 ? "canal" : "canales"} · elige
            el correcto
          </p>
          <ul className="channel-results">
            {results.map((channel) => {
              const already = knownIds.has(channel.id);
              const saving = picking === channel.id;
              return (
                <li className="channel-card" key={channel.id}>
                  <div className="channel-avatar" aria-hidden="true">
                    <span>{channel.channelName.slice(0, 1).toUpperCase()}</span>
                    {channel.thumbnail && (
                      <img
                        src={channel.thumbnail}
                        alt=""
                        loading="lazy"
                        referrerPolicy="no-referrer"
                        onError={(event) => {
                          event.currentTarget.style.visibility = "hidden";
                        }}
                      />
                    )}
                  </div>
                  <div className="channel-info">
                    <div className="channel-name-row">
                      <span className="channel-name">
                        {channel.channelName}
                      </span>
                      <Badges channel={channel} />
                    </div>
                    <span className="channel-meta">{channelMeta(channel)}</span>
                    {channel.description && (
                      <p className="channel-desc">{channel.description}</p>
                    )}
                    {channel.name !== channel.channelName && !already && (
                      <span className="channel-save">
                        Se guardará como «{channel.name}»
                      </span>
                    )}
                  </div>
                  <button
                    className="btn primary channel-add"
                    type="button"
                    disabled={busy || already || saving || picking !== null}
                    onClick={() => void pick(channel)}
                  >
                    {already ? "Ya añadido" : saving ? "Añadiendo…" : "Añadir"}
                  </button>
                </li>
              );
            })}
          </ul>
        </>
      )}

      {!loading &&
        !error &&
        results.length === 0 &&
        cleanQuery.length >= 2 &&
        searched === cleanQuery && (
          <p className="channel-empty">
            No se encontraron canales para «{cleanQuery}». Prueba con otro
            nombre o añade el enlace a mano.
          </p>
        )}
    </div>
  );
}
