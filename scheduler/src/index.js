// Gatillo diario del workflow `new-songs` de GitHub mediante un Cron Trigger
// de Cloudflare Workers. El cron de GitHub Actions no es fiable (best-effort:
// retrasa y descarta runs en silencio), así que el schedule vive aquí.
// Despliegue y secretos: ver scheduler/README.md.

const GITHUB_API = "https://api.github.com";
const MAX_ATTEMPTS = 4;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function dispatchWorkflow(env) {
  if (!env.GITHUB_TOKEN) throw new Error("Falta el secreto GITHUB_TOKEN");
  if (!env.GITHUB_REPO) throw new Error("Falta la variable GITHUB_REPO");

  const workflow = env.WORKFLOW_FILE || "new-songs.yml";
  const ref = env.GITHUB_REF || "main";
  const url = `${GITHUB_API}/repos/${env.GITHUB_REPO}/actions/workflows/${encodeURIComponent(workflow)}/dispatches`;

  let lastError;
  for (let attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
    try {
      const resp = await fetch(url, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.GITHUB_TOKEN}`,
          Accept: "application/vnd.github+json",
          "X-GitHub-Api-Version": "2022-11-28",
          "User-Agent": "debelingo-new-songs-scheduler",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ ref }),
      });

      // Éxito: GitHub responde 204 No Content.
      if (resp.ok) {
        console.log(`OK dispatch ${env.GITHUB_REPO}/${workflow}@${ref} (intento ${attempt})`);
        return;
      }

      const body = (await resp.text()).slice(0, 300);
      lastError = new Error(`HTTP ${resp.status}: ${body}`);

      // 4xx (salvo 429) son errores de configuración (token, permisos, ref):
      // reintentar no los arregla.
      if (resp.status !== 429 && resp.status < 500) break;
    } catch (err) {
      lastError = err;
    }

    console.warn(`intento ${attempt} falló: ${lastError.message}`);
    if (attempt < MAX_ATTEMPTS) await sleep(2000 * attempt);
  }

  // Propagar el error marca la invocación como fallida (visible en Cron
  // Events del dashboard), en vez de perderlo en los logs.
  throw lastError ?? new Error("dispatch failed");
}

export default {
  async scheduled(controller, env) {
    console.log(
      `cron=${controller.cron} scheduledTime=${new Date(controller.scheduledTime).toISOString()}`,
    );
    await dispatchWorkflow(env);
  },
};
