export class HttpError extends Error {
  constructor(readonly status: number, readonly retryAfter: number) {
    super(`HTTP ${status}`)
  }
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`/api/${path}`, init)
  if (!response.ok) throw new HttpError(response.status, Number(response.headers.get('Retry-After')))
  return response.status === 204 ? (undefined as T) : response.json()
}
