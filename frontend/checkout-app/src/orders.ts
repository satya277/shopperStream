import { canonical, intentKey, readCart, sameCart, writeCart, type CartLine } from './cart';
import { HttpError, request } from './http';

export type Order = {
  orderNumber: string; customerEmail: string; status: string; subtotal: number; createdAt: string;
  lines: { productId: string; productName: string; quantity: number; unitPrice: number }[];
};
type Intent = { key: string; body: { customerEmail: string; lines: CartLine[] } };
const record = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null;
const text = (value: unknown): value is string => typeof value === 'string' && value.trim().length > 0;
const price = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value) && value >= 0;
function orderRecord(value: unknown): Order {
  if (!record(value) || !text(value.orderNumber) || !text(value.customerEmail) || !text(value.status)
      || !text(value.createdAt) || !Number.isFinite(Date.parse(value.createdAt)) || !price(value.subtotal)
      || !Array.isArray(value.lines) || !value.lines.length || !value.lines.every(line => record(line)
        && text(line.productId) && text(line.productName) && typeof line.quantity === 'number'
        && Number.isSafeInteger(line.quantity) && line.quantity > 0 && price(line.unitPrice))) {
    throw new Error('The order record was incomplete.');
  }
  return value as Order;
}

function hex(bytes: number) {
  // getRandomValues is available even when browsing a local demo over plain HTTP.
  let value: string;
  do {
    value = Array.from(crypto.getRandomValues(new Uint8Array(bytes)), n => n.toString(16).padStart(2, '0')).join('');
  } while (/^0+$/.test(value));
  return value;
}

export function pendingIntent(lines: CartLine[]): Intent | null {
  const raw = sessionStorage.getItem(intentKey);
  if (!raw) return null;
  const intent = JSON.parse(raw);
  if (!intent || typeof intent.key !== 'string' || !intent.key || typeof intent.body?.customerEmail !== 'string')
    throw new Error('The previous order attempt could not be read. Look up your order before trying again.');
  return sameCart(intent.body.lines, lines) ? intent : null;
}

export async function placeOrder(lines: CartLine[], email: string): Promise<Order> {
  if (!lines.length || !sameCart(readCart(), lines)) throw new Error('Your cart changed. Review it before ordering.');
  const body = { customerEmail: email.trim().toLowerCase(), lines: canonical(lines) };
  const previous = pendingIntent(lines);
  const intent = previous?.body.customerEmail.toLowerCase() === body.customerEmail ? previous : { key: hex(16), body };
  // Persist the exact body before dispatch. Timeout, disconnect, reload, or stock depletion
  // must not change the intent: Commerce may have already committed the order.
  sessionStorage.setItem(intentKey, JSON.stringify(intent));
  const abort = new AbortController();
  const timeout = setTimeout(() => abort.abort(), 30000);
  try {
    const order = orderRecord(await request<unknown>('/api/orders', {
      method: 'POST', signal: abort.signal,
      headers: {
        'Content-Type': 'application/json', 'Idempotency-Key': intent.key,
        traceparent: `00-${hex(16)}-${hex(8)}-01`
      },
      body: JSON.stringify(intent.body)
    }));
    if (order.customerEmail.toLowerCase() !== intent.body.customerEmail.toLowerCase() || !sameCart(order.lines, intent.body.lines))
      throw new Error('The acknowledgement did not match the submitted order.');
    // A user could have navigated back and edited the cart while the network was pending.
    if (pendingIntent(readCart())?.key === intent.key) writeCart([]);
    return order;
  } catch (error) {
    // A definitive Commerce validation/stock rejection rolls back the transaction.
    // A proxy error, timeout or unreadable acknowledgement does NOT establish rollback.
    if (error instanceof HttpError && ['INVALID_REQUEST', 'PRODUCT_NOT_FOUND', 'INSUFFICIENT_STOCK'].includes(error.code)
        && (error.status === 400 || error.status === 404 || error.status === 409)
        && pendingIntent(readCart())?.key === intent.key) sessionStorage.removeItem(intentKey);
    throw error;
  } finally { clearTimeout(timeout); }
}

export const getOrder = (number: string, customerEmail: string, signal?: AbortSignal) =>
  request<unknown>(`/api/orders/${encodeURIComponent(number)}?${new URLSearchParams({ customerEmail })}`, { signal, cache: 'no-store' }).then(orderRecord);
export const orderHistory = (customerEmail: string, signal?: AbortSignal) =>
  request<unknown>(`/api/orders?${new URLSearchParams({ customerEmail })}`, { signal, cache: 'no-store' }).then(rows => {
    if (!Array.isArray(rows)) throw new Error('The order history could not be read.');
    return rows.map(orderRecord);
  });
