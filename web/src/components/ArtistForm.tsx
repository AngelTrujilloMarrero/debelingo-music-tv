import { useId, useState, type FormEvent } from "react";
import type { ArtistInput } from "../types";
import { parseArtistRef, ytMusicSearchUrl } from "../lib/artists";

type Props = {
  initial?: Partial<ArtistInput>;
  busy?: boolean;
  submitLabel?: string;
  autoFocus?: boolean;
  onSubmit: (input: ArtistInput) => Promise<void>;
  onCancel?: () => void;
};

export function ArtistForm({
  initial,
  busy = false,
  submitLabel = "Añadir artista",
  autoFocus = true,
  onSubmit,
  onCancel,
}: Props) {
  const id = useId();
  const [name, setName] = useState(initial?.name ?? "");
  const [reference, setReference] = useState(
    initial?.browseId ?? initial?.url ?? "",
  );
  const [error, setError] = useState<string | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const cleanName = name.trim();
    if (!cleanName) {
      setError("El nombre del artista es obligatorio.");
      return;
    }

    const parsed = parseArtistRef(reference);
    if (reference.trim() && !parsed.browseId && !parsed.url) {
      setError(
        "Eso no parece un enlace de YouTube Music ni un ID de canal (UC…).",
      );
      return;
    }

    setError(null);
    try {
      await onSubmit({ name: cleanName, ...parsed });
      if (!initial) {
        setName("");
        setReference("");
      }
    } catch (cause) {
      setError((cause as Error).message);
    }
  }

  return (
    <form className="artist-form" onSubmit={submit}>
      <label className="field" htmlFor={`${id}-name`}>
        <span>Nombre del artista *</span>
        <input
          id={`${id}-name`}
          value={name}
          onChange={(event) => setName(event.target.value)}
          placeholder="Daft Punk"
          autoComplete="off"
          autoFocus={autoFocus && !initial}
        />
      </label>

      <label className="field" htmlFor={`${id}-ref`}>
        <span>
          Enlace o ID de YouTube Music{" "}
          <span className="muted">(opcional, recomendado)</span>
        </span>
        <input
          id={`${id}-ref`}
          value={reference}
          onChange={(event) => setReference(event.target.value)}
          placeholder="https://music.youtube.com/channel/UC…  ·  UC…"
          autoComplete="off"
          spellCheck={false}
        />
      </label>

      <div className="field-help">
        <a href={ytMusicSearchUrl(name)} target="_blank" rel="noreferrer">
          Buscar «{name.trim() || "…"}» en YouTube Music ↗
        </a>
        <span>
          Abre el artista, copia el enlace y pégalo aquí. Así la TV no tiene que
          adivinar entre homónimos.
        </span>
      </div>

      {error && <p className="form-error">{error}</p>}

      <div className="form-actions">
        <button className="btn primary" type="submit" disabled={busy}>
          {busy ? "Guardando…" : submitLabel}
        </button>
        {onCancel && (
          <button
            className="btn ghost"
            type="button"
            onClick={onCancel}
            disabled={busy}
          >
            Cancelar
          </button>
        )}
      </div>
    </form>
  );
}
