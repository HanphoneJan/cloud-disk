/** API base URL — configured via VITE_API_BASE_URL env var, empty string for same-origin fallback. */
export function getBaseUrl(): string {
  return import.meta.env.VITE_API_BASE_URL ?? ''
}
