import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import App from './App';
import { addOne, readCart } from './cart';

const key = 'shopstream.cart.v1', path = '/api/products/p1';
const product = { id: 'p1', name: 'Pour-over', category: 'HOME', sku: 'C1', price: 39, stockLevel: 3, tags: ['coffee'], status: 'ACTIVE', description: 'For slow mornings.', shortDescription: 'Hand-brew coffee' };
const other = { ...product, id: 'p2', name: 'Coffee kettle' };
const json = (body: unknown, status = 200) => Response.json(body, { status });
function mount(route: string) { render(<MemoryRouter initialEntries={[route]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}><App/></MemoryRouter>); }
beforeEach(() => sessionStorage.clear());
afterEach(cleanup);

it('projects additive cart versions down to IDs and quantities; refresh can read the handoff', () => {
  sessionStorage.setItem(key, JSON.stringify({ version: 1, newField: true, lines: [{ productId: 'old', quantity: 2, price: 999 }] }));
  addOne('old', 4); addOne('new', 2);
  expect(JSON.parse(sessionStorage.getItem(key)!)).toEqual({ version: 1, lines: [{ productId: 'old', quantity: 3 }, { productId: 'new', quantity: 1 }] });
  expect(readCart()).toHaveLength(2);
  expect(() => addOne('old', 3)).toThrow('available');
});
it('does not silently overwrite an unsupported cart version', () => {
  sessionStorage.setItem(key, '{"version":2,"lines":[]}');
  expect(() => addOne('p1', 1)).toThrow();
  expect(sessionStorage.getItem(key)).toBe('{"version":2,"lines":[]}');
});
it('navigates search → fallback results → related detail → cross-app cart', async () => {
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    if (url === '/api/products?page=0&size=20&q=&category=') return json({ content: [product], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    if (url === '/api/search/semantic') {
      expect(init?.method).toBe('POST');
      expect(JSON.parse(String(init?.body))).toEqual({ query: 'coffee', limit: 12 });
      return json({ query: 'coffee', searchMode: 'KEYWORD_FALLBACK', results: [{ ...product, productId: 'p1', score: 0.9 }] });
    }
    if (url === path) return json(product);
    if (url === `${path}/related?type=SIMILAR`) return json({ type: 'SIMILAR', results: [{ ...other, productId: 'p2', reason: 'Shared brewing routine' }] });
    if (url === '/api/products/p2') return json(other);
    if (url === '/api/products/p2/related?type=SIMILAR') return json({ type: 'SIMILAR', results: [] });
    throw new Error('Unexpected request: ' + url);
  });
  vi.stubGlobal('fetch', fetcher); mount('/');
  await screen.findByText('Hand-brew coffee');
  fireEvent.change(screen.getByTestId('search-input'), { target: { value: 'coffee' } });
  fireEvent.click(screen.getByTestId('search-submit'));
  expect(await screen.findByTestId('fallback-badge')).toBeTruthy();
  fireEvent.click(screen.getByTestId('search-result'));
  const related = await screen.findByTestId('related-item');
  expect(related.textContent).toContain('Shared brewing routine');
  fireEvent.click(related);
  await screen.findByRole('heading', { name: 'Coffee kettle' });
  fireEvent.click(screen.getByTestId('add-to-cart'));
  expect(readCart()).toEqual([{ productId: 'p2', quantity: 1 }]);
  expect(screen.getByTestId('cart-link').getAttribute('href')).toBe('/cart');
  expect(fetcher.mock.calls.some(([url]) => url === '/api/telemetry')).toBe(false);
});
it('renders retryable route failure; telemetry never contains the search query', async () => {
  let first = true;
  const fetcher = vi.fn(async (url: string) => {
    if (url === '/api/telemetry') return json({});
    if (first) { first = false; return json({ code: 'UNAVAILABLE', message: 'Please retry.' }, 503); }
    return json({ query: 'private', results: [], searchMode: 'SEMANTIC' });
  });
  vi.stubGlobal('fetch', fetcher); mount('/search?q=private');
  expect((await screen.findByRole('alert')).textContent).toContain('Please retry.');
  expect(fetcher).toHaveBeenCalledWith('/api/telemetry', expect.objectContaining({ body: '{"app":"discovery","event":"route_failure"}' }));
  fireEvent.click(screen.getByText('Try again'));
  await waitFor(() => expect(screen.getByTestId('no-relevant-results').textContent).toMatch(/No sufficiently relevant items/));
});
it('exposes the added drinkware, beverage, and fragrance categories in collection filters', async () => {
  const fetcher = vi.fn(async () => json({ content: [product], page: 0, size: 20, totalElements: 1, totalPages: 1 }));
  vi.stubGlobal('fetch', fetcher); mount('/');
  await screen.findByText('Hand-brew coffee');
  fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'BEVERAGES' } });
  await waitFor(() => expect(fetcher).toHaveBeenLastCalledWith(
    '/api/products?page=0&size=20&q=&category=BEVERAGES',
    expect.objectContaining({ signal: expect.any(AbortSignal) })
  ));
  fireEvent.change(screen.getByLabelText('Category'), { target: { value: 'DRINKWARE' } });
  await waitFor(() => expect(fetcher).toHaveBeenLastCalledWith(
    '/api/products?page=0&size=20&q=&category=DRINKWARE',
    expect.objectContaining({ signal: expect.any(AbortSignal) })
  ));
  expect(screen.getByRole('option', { name: 'Drinkware' }).getAttribute('value')).toBe('DRINKWARE');
  expect(screen.getByRole('option', { name: 'Fragrance' }).getAttribute('value')).toBe('BEAUTY');
});
