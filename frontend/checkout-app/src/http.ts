export class HttpError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); }
}

export async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(path, options);
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new HttpError(response.status, body?.code || 'REQUEST_FAILED', body?.message || `Request failed (${response.status}).`);
  }
  return response.json();
}

export function report(event: 'route_failure' | 'submit_failure') {
  void fetch('/api/telemetry', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ app: 'checkout', event }), keepalive: true
  }).catch(() => {});
}

export const money = (value: number) => value.toLocaleString('en-US', { style: 'currency', currency: 'USD' });
