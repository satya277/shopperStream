import { fireEvent, cleanup, render, screen, within, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import App from './App';
import fixture from './fixtures/commerce-consumer.json';
import { cartKey, intentKey, readCart } from './cart';
import { placeOrder } from './orders';

afterEach(() => { cleanup(); sessionStorage.clear(); });
const mount = (url: string) => render(<MemoryRouter initialEntries={[url]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}><App/></MemoryRouter>);
const saved = () => sessionStorage.setItem(cartKey, JSON.stringify(fixture.cartFromAdjacentDiscovery));

it('uses the live product for cart snapshots and keeps the adjacent reader compatible after quantity edits', async () => {
  saved();
  vi.stubGlobal('fetch', vi.fn(async () => Response.json(fixture.product)));
  mount('/cart');
  const summary = screen.getByRole('complementary');
  await within(summary).findByText('$49.99');
  fireEvent.click(screen.getByRole('button', { name: /increase ceramic pour-over set quantity/i }));
  await within(summary).findByText('$99.98');
  expect(JSON.parse(sessionStorage.getItem(cartKey)!)).toEqual({ version: 1, lines: [{ productId: 'PRD-005', quantity: 2 }] });
  fireEvent.click(screen.getByRole('button', { name: /decrease ceramic pour-over set quantity/i }));
  await within(summary).findByText('$49.99');
  fireEvent.click(screen.getByRole('button', { name: /remove ceramic pour-over set/i }));
  await screen.findByRole('heading', { name: /your cart is empty/i });
  expect(readCart()).toEqual([]);
});

it('uses the provider order record directly and keeps historical prices after an uppercase email lookup', async () => {
  const fetcher = vi.fn(async (path: string) => {
    const url = new URL(path, 'https://store.test');
    expect(url.searchParams.get('customerEmail')?.toLowerCase()).toBe(fixture.order.customerEmail);
    expect(url.pathname).toBe(`/api/orders/${fixture.order.orderNumber}`);
    return Response.json(fixture.order);
  });
  vi.stubGlobal('fetch', fetcher);
  mount('/orders/lookup');
  fireEvent.change(screen.getByLabelText(/order number/i), { target: { value: fixture.order.orderNumber } });
  fireEvent.change(screen.getByLabelText(/email address/i), { target: { value: fixture.order.customerEmail.toUpperCase() } });
  fireEvent.click(screen.getByRole('button', { name: /find order/i }));
  expect((await screen.findByTestId('order-number')).textContent).toBe(fixture.order.orderNumber);
  screen.getByText('1 × $41.50');
  expect(fetcher).toHaveBeenCalledTimes(1);
});

it('does not consume the cart or rotate the key after a truncated successful response', async () => {
  saved();
  const fetcher = vi.fn().mockResolvedValueOnce(Response.json({ orderNumber: fixture.order.orderNumber })).mockResolvedValueOnce(Response.json(fixture.order));
  vi.stubGlobal('fetch', fetcher);
  const lines = readCart();
  await expect(placeOrder(lines, fixture.order.customerEmail)).rejects.toThrow(/incomplete/i);
  expect(readCart()).toEqual(lines);
  const key = JSON.parse(sessionStorage.getItem(intentKey)!).key;
  expect(await placeOrder(lines, fixture.order.customerEmail)).toMatchObject(fixture.order);
  expect(new Headers(fetcher.mock.calls[1][1].headers).get('Idempotency-Key')).toBe(key);
  expect(readCart()).toEqual([]);
});

it('treats a definitive stock rejection differently from a lost response and reports only the failure category', async () => {
  saved();
  const events: unknown[] = [];
  let stockLevel = 2;
  vi.stubGlobal('fetch', async (path: string, init?: RequestInit) => {
    if (path === '/api/telemetry') { events.push(JSON.parse(String(init?.body))); return new Response(null, { status: 204 }); }
    if (path === `/api/products/${fixture.product.id}`) return Response.json({ ...fixture.product, stockLevel });
    stockLevel = 0;
    return Response.json({ code: 'INSUFFICIENT_STOCK', message: 'Not enough stock is available.' }, { status: 409 });
  });
  mount('/checkout');
  await screen.findByText(fixture.product.name);
  fireEvent.change(screen.getByLabelText(/email address/i), { target: { value: fixture.order.customerEmail } });
  fireEvent.click(screen.getByRole('button', { name: /place order/i }));
  await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/not enough stock/i));
  await screen.findByText(/Only 0 available now/);
  expect((screen.getByTestId('place-order') as HTMLButtonElement).disabled).toBe(true);
  expect(sessionStorage.getItem(intentKey)).toBeNull();
  expect(readCart()).toHaveLength(1);
  expect(events).toEqual([{ app: 'checkout', event: 'submit_failure' }]);
});
