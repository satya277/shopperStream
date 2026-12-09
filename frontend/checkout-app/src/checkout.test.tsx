import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import App from './App';
import { cartKey, intentKey, readCart, writeCart } from './cart';
import { pendingIntent, placeOrder, type Order } from './orders';

const lines = [{ productId: 'p1', quantity: 1 }];
const email = 'shopper+demo@example.com';
const product = { id: 'p1', sku: '001', name: 'Coffee kettle', category: 'HOME', price: 39, stockLevel: 1, status: 'ACTIVE' };
const order: Order = { orderNumber: 'ORD-101', customerEmail: email, status: 'PLACED', subtotal: 39, createdAt: '2026-10-10T18:30:00Z', lines: [{ ...lines[0], productName: 'Coffee kettle', unitPrice: 39 }] };
const json = (body: unknown, status = 200) => Response.json(body, { status });
function mount(path: string) { return render(<MemoryRouter initialEntries={[path]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}><App/></MemoryRouter>); }
beforeEach(() => sessionStorage.clear());
afterEach(cleanup);

it('reads a discovery v1 cart with additive fields, aggregates duplicate lines, writes only the contract', () => {
  sessionStorage.setItem(cartKey, JSON.stringify({ version: 1, source: 'next', lines: [
    { productId: 'p1', quantity: 1, thumbnail: 'ignored' }, { productId: 'p1', quantity: 2, price: 99 }
  ] }));
  expect(readCart()).toEqual([{ productId: 'p1', quantity: 3 }]);
  writeCart(readCart());
  expect(JSON.parse(sessionStorage.getItem(cartKey)!)).toEqual({ version: 1, lines: [{ productId: 'p1', quantity: 3 }] });
});
it('submits the identical persisted intent after a lost response and refresh, even after the last unit is gone', async () => {
  sessionStorage.setItem(cartKey, JSON.stringify({ version: 1, lines }));
  let stockLevel = 1;
  const attempts: RequestInit[] = [];
  const telemetry: unknown[] = [];
  vi.stubGlobal('fetch', vi.fn(async (path: string, init?: RequestInit) => {
    if (path === '/api/products/p1') return json({ ...product, stockLevel });
    if (path === '/api/telemetry') { telemetry.push(JSON.parse(String(init?.body))); return json({}); }
    if (path === '/api/orders') {
      attempts.push(init!);
      if (attempts.length === 1) { stockLevel--; throw new TypeError('Response lost after commit'); }
      return json(order);
    }
    throw new Error('Unexpected request: ' + path);
  }));
  const first = mount('/cart');
  await screen.findByRole('link', { name: 'Coffee kettle' });
  fireEvent.click(screen.getByTestId('checkout-link'));
  await screen.findByRole('link', { name: 'Coffee kettle' });
  fireEvent.change(screen.getByTestId('checkout-email'), { target: { value: email } });
  fireEvent.click(screen.getByTestId('place-order'));
  await screen.findByRole('alert');
  expect(readCart()).toEqual(lines);
  first.unmount(); mount('/checkout');
  await screen.findByText('Only 0 available now');
  expect((screen.getByTestId('checkout-email') as HTMLInputElement).value).toBe(email);
  expect((screen.getByTestId('place-order') as HTMLButtonElement).disabled).toBe(false);
  fireEvent.click(screen.getByTestId('place-order'));
  expect((await screen.findByTestId('order-number')).textContent).toBe('ORD-101');
  expect(attempts).toHaveLength(2);
  const [a, b] = attempts.map(init => new Headers(init.headers));
  expect(a.get('Idempotency-Key')).toBeTruthy();
  expect(b.get('Idempotency-Key')).toBe(a.get('Idempotency-Key'));
  for (const header of [a, b]) expect(header.get('traceparent')).toMatch(/^00-(?!0{32})[a-f0-9]{32}-(?!0{16})[a-f0-9]{16}-01$/);
  expect(JSON.parse(String(attempts[0].body))).toEqual({ customerEmail: email, lines });
  expect(attempts[1].body).toBe(attempts[0].body);
  expect(readCart()).toEqual([]); expect(sessionStorage.getItem(intentKey)).toBeNull();
  expect(telemetry).toEqual([{ app: 'checkout', event: 'submit_failure' }]);
});
it('changes keys on email or cart edits including changing the quantity back', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('offline')));
  writeCart(lines);
  await expect(placeOrder(lines, email)).rejects.toThrow('offline');
  const original = pendingIntent(lines)!.key;
  await expect(placeOrder(lines, 'new@example.com')).rejects.toThrow('offline');
  expect(pendingIntent(lines)!.key).not.toBe(original);
  writeCart([{ productId: 'p1', quantity: 2 }]); writeCart(lines);
  expect(pendingIntent(lines)).toBeNull();
  await expect(placeOrder(lines, email)).rejects.toThrow('offline');
  expect(pendingIntent(lines)!.key).not.toBe(original);
});
it('prevents ordering with unavailable inventory when there is no previous attempt', async () => {
  writeCart(lines);
  vi.stubGlobal('fetch', vi.fn(async () => json({ ...product, stockLevel: 0 })));
  mount('/checkout');
  await screen.findByText('Only 0 available now');
  expect((screen.getByTestId('place-order') as HTMLButtonElement).disabled).toBe(true);
});
it('preserves the cart and displays the Commerce stock conflict on submit', async () => {
  writeCart(lines);
  vi.stubGlobal('fetch', vi.fn(async (url: string) => url === '/api/products/p1' ? json(product) : url === '/api/telemetry' ? json({}) :
    json({ code: 'INSUFFICIENT_STOCK', message: 'Not enough units.' }, 409)));
  mount('/checkout'); await screen.findByText('Coffee kettle');
  fireEvent.change(screen.getByTestId('checkout-email'), { target: { value: email } }); fireEvent.click(screen.getByTestId('place-order'));
  expect((await screen.findByRole('alert')).textContent).toContain('Not enough units.');
  expect(readCart()).toEqual(lines);
});
it('opens an email-scoped deep link and uses historical line prices, without a catalog call', async () => {
  const fetcher = vi.fn(async () => json(order));
  vi.stubGlobal('fetch', fetcher); mount('/orders/ORD-101');
  expect((screen.getByTestId('lookup-number') as HTMLInputElement).value).toBe('ORD-101');
  fireEvent.change(screen.getByTestId('lookup-email'), { target: { value: email } });
  fireEvent.click(screen.getByTestId('lookup-submit'));
  expect((await screen.findByTestId('order-number')).textContent).toBe('ORD-101');
  expect(fetcher).toHaveBeenCalledWith('/api/orders/ORD-101?customerEmail=shopper%2Bdemo%40example.com', expect.anything());
  expect(fetcher).toHaveBeenCalledTimes(1); expect(screen.getByText('1 × $39.00')).toBeTruthy();
});
it('opens order history by email and handles an empty history', async () => {
  const fetcher = vi.fn(async () => json([]));
  vi.stubGlobal('fetch', fetcher); mount('/orders/lookup');
  fireEvent.change(screen.getByTestId('lookup-email'), { target: { value: email } }); fireEvent.click(screen.getByTestId('lookup-submit'));
  await waitFor(() => expect(screen.getByText(/No orders found/)).toBeTruthy());
  expect(fetcher).toHaveBeenCalledWith('/api/orders?customerEmail=shopper%2Bdemo%40example.com', expect.anything());
});
