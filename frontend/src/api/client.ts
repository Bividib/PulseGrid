export type ErrorEnvelope = {
  code: string;
  message: string;
  fieldErrors?: Record<string, string>;
  requestId?: string;
};
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly body: ErrorEnvelope,
  ) {
    super(body.message);
  }
}
export class AuthRequiredError extends ApiError {}
export const AUTH_REQUIRED_EVENT = "pulsegrid:auth-required";
let csrf: Promise<{ headerName: string; token: string }> | undefined;
export function resetCsrf() {
  csrf = undefined;
}
async function csrfToken() {
  return (csrf ??= fetch("/api/auth/csrf", { credentials: "include" }).then(
    async (r) => {
      if (!r.ok) throw new Error("Unable to initialize request security.");
      return r.json();
    },
  ).catch((error) => {
    csrf = undefined;
    throw error;
  }));
}
export async function apiRequest<T>(path: string, init: RequestInit = {}) {
  const method = (init.method ?? "GET").toUpperCase();
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  if (init.body && !headers.has("Content-Type"))
    headers.set("Content-Type", "application/json");
  if (!["GET", "HEAD", "OPTIONS"].includes(method)) {
    const token = await csrfToken();
    headers.set(token.headerName, token.token);
  }
  const response = await fetch(path, {
    ...init,
    method,
    headers,
    credentials: "include",
  });
  if (!response.ok) {
    let body: ErrorEnvelope = {
      code: "request.failed",
      message: `Request failed (${response.status}).`,
    };
    try {
      body = await response.json();
    } catch {}
    const E = response.status === 401 ? AuthRequiredError : ApiError;
    if (response.status === 401)
      window.dispatchEvent(new Event(AUTH_REQUIRED_EVENT));
    throw new E(response.status, body);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}
