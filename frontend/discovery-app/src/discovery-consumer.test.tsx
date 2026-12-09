import { fireEvent, cleanup, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import App from './App';
import fixture from './fixtures/discovery-consumer.json';
import { readCart } from './cart';

afterEach(() => { cleanup(); sessionStorage.clear(); });
const success = (data: unknown) => Response.json(data);
const page = (content: unknown[]) => ({ content, page: 0, size: 12, totalPages: content.length ? 1 : 0, totalElements: content.length });
const mount = (url: string) => render(<MemoryRouter initialEntries={[url]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}><App/></MemoryRouter>);

it('follows search → keyword comparison → detail → related detail → adjacent checkout cart', async () => {
  const fetcher = vi.fn(async (path: string, init?: RequestInit) => {
    const url = new URL(path, 'https://store.test');
    expect(path.startsWith('/api/')).toBe(true);
    if (url.pathname === '/api/products') return success(page(url.searchParams.get('q') ? [] : [fixture.product]));
    if (url.pathname === '/api/search/semantic') {
      expect(init?.method).toBe('POST');
      expect(JSON.parse(String(init?.body))).toMatchObject({ query: fixture.query });
      return success(fixture.search);
    }
    if (url.pathname.endsWith('/related')) {
      expect(url.searchParams.get('type')).toBe('SIMILAR');
      return success(url.pathname.includes(fixture.product.id) ? fixture.related : {
        type: 'SIMILAR', results: [{ ...fixture.product, productId: fixture.product.id, reason: 'Same category: apparel' }]
      });
    }
    return success(url.pathname.endsWith(fixture.peer.id) ? fixture.peer : fixture.product);
  });
  vi.stubGlobal('fetch', fetcher);
  sessionStorage.setItem('shopstream.cart.v1', JSON.stringify(fixture.cartFromAdjacentCheckout));
  mount('/');
  await screen.findByRole('heading', { name: fixture.product.name });
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: fixture.query } });
  fireEvent.click(screen.getByRole('button', { name: 'Search' }));
  const result = await screen.findByTestId('search-result');
  fireEvent.click(screen.getByRole('button', { name: 'Compare with keyword search' }));
  await screen.findByText('No keyword matches.');
  expect(fetcher.mock.calls.some(([url]) => url.startsWith('/api/products?') && new URL(url, 'https://store.test').searchParams.get('q') === fixture.query)).toBe(true);
  fireEvent.click(result);
  const related = await screen.findByTestId('related-item');
  within(related).getByText(fixture.related.results[0].reason);
  fireEvent.click(related);
  await screen.findByRole('heading', { name: fixture.peer.name, level: 1 });
  expect(await screen.findByTestId('related-item')).toHaveProperty('pathname', `/products/${fixture.product.id}`);
  fireEvent.click(screen.getByRole('button', { name: /Add to cart/i }));
  // This frozen older reader knows no extension fields; no display data may leak into the cart.
  expect(JSON.parse(sessionStorage.getItem('shopstream.cart.v1')!)).toEqual({ version: 1, lines: [{ productId: fixture.peer.id, quantity: 3 }] });
  expect(screen.getByTestId('cart-link').getAttribute('href')).toBe('/cart');
  expect(readCart()).toEqual([{ productId: fixture.peer.id, quantity: 3 }]);
});

it('keeps the query and allows retry when search fails, then identifies a degraded HTTP 200', async () => {
  let requests = 0;
  const events: unknown[] = [];
  vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
    if (url === '/api/telemetry') { events.push(JSON.parse(String(init.body))); return new Response(null, { status: 204 }); }
    if (++requests === 1) throw Error('Connection interrupted.');
    return success({ ...fixture.search, searchMode: 'KEYWORD_FALLBACK' });
  });
  mount(`/search?q=${encodeURIComponent(fixture.query)}`);
  await screen.findByRole('alert');
  fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
  expect((await screen.findByTestId('fallback-badge')).textContent).toMatch(/keyword fallback/i);
  expect(events).toEqual([{ app: 'discovery', event: 'route_failure' }]);
});

it('never overwrites an unknown cart version when adding a product', async () => {
  const events: unknown[] = [];
  vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
    if (url === '/api/telemetry') { events.push(JSON.parse(String(init.body))); return new Response(null, { status: 204 }); }
    return success(url.includes('/related') ? fixture.related : fixture.product);
  });
  const raw = JSON.stringify({ version: 2, lines: [], future: 1 });
  sessionStorage.setItem('shopstream.cart.v1', raw);
  mount(`/products/${fixture.product.id}`);
  fireEvent.click(await screen.findByRole('button', { name: /add to cart/i }));
  await screen.findByRole('alert');
  expect(sessionStorage.getItem('shopstream.cart.v1')).toBe(raw);
  expect(events).toEqual([{ app: 'discovery', event: 'submit_failure' }]);
});
