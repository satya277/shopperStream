export type Listing = { name: string; price: number; stockLevel: number; category: string };
export type Product = Listing & {
  id: string; sku: string; shortDescription: string; description: string; tags: string[]; status: string;
};
type Page = { content: Product[]; page: number; size: number; totalPages: number; totalElements: number };
type Search = { query: string; searchMode: 'SEMANTIC' | 'KEYWORD_FALLBACK'; results: (Listing & { productId: string; score: number })[] };
type Related = { type: 'SIMILAR'; results: (Listing & { productId: string; reason: string })[] };

export function report(event: 'route_failure' | 'submit_failure') {
  void fetch('/api/telemetry', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ app: 'discovery', event }), keepalive: true
  }).catch(() => {});
}

async function json<T>(url: string, signal: AbortSignal, body?: unknown): Promise<T> {
  const response = await fetch(url, body === undefined ? { signal } : {
    method: 'POST', signal, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body)
  });
  if (!response.ok) {
    const error = await response.json().catch(() => null);
    throw new Error(error?.message || `Request failed (${response.status}).`);
  }
  return response.json();
}

export const products = (page: number, category: string, signal: AbortSignal, q = '') =>
  json<Page>(`/api/products?${new URLSearchParams({ page: String(page), size: '20', q, category })}`, signal);
export const product = (id: string, signal: AbortSignal) => json<Product>(`/api/products/${encodeURIComponent(id)}`, signal);
export const related = (id: string, signal: AbortSignal) =>
  json<Related>(`/api/products/${encodeURIComponent(id)}/related?type=SIMILAR`, signal);
export const search = (query: string, signal: AbortSignal) => json<Search>('/api/search/semantic', signal, { query, limit: 12 });
export const money = (price: number) => price.toLocaleString('en-US', { style: 'currency', currency: 'USD' });
