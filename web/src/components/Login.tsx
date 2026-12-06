import { useState, type FormEvent } from "react";
import { signInWithEmailAndPassword } from "firebase/auth";
import { auth } from "../firebase";

const MESSAGES: Record<string, string> = {
  "auth/invalid-email": "El email no tiene un formato válido.",
  "auth/user-not-found": "No existe ningún usuario con ese email.",
  "auth/wrong-password": "La contraseña no es correcta.",
  "auth/invalid-credential": "Email o contraseña incorrectos.",
  "auth/operation-not-allowed":
    "Activa el proveedor Email/Password en Firebase Console → Authentication → Sign-in method.",
  "auth/too-many-requests": "Demasiados intentos. Espera un minuto y vuelve a probar.",
  "auth/network-request-failed": "Sin conexión. Revisa tu red.",
};

export function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      await signInWithEmailAndPassword(auth, email.trim(), password);
    } catch (cause) {
      const code = (cause as { code?: string }).code ?? "";
      setError(MESSAGES[code] ?? (cause as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="login-wrap">
      <form className="login-card" onSubmit={submit}>
        <div className="brand-mark" aria-hidden="true">
          ♪
        </div>
        <h1>DeBelingo Music TV</h1>
        <p className="muted">Panel interno para gestionar los artistas de la TV.</p>

        <label className="field">
          <span>Email</span>
          <input
            type="email"
            autoComplete="username"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            placeholder="tu@email.com"
            required
          />
        </label>

        <label className="field">
          <span>Contraseña</span>
          <input
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            placeholder="••••••••"
            required
          />
        </label>

        {error && <p className="form-error">{error}</p>}

        <button className="btn primary block" type="submit" disabled={busy}>
          {busy ? "Entrando…" : "Entrar"}
        </button>

        <p className="login-hint">
          Crea el usuario una sola vez en Firebase Console → Authentication →
          Users. No hay registro público.
        </p>
      </form>
    </div>
  );
}
