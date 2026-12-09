export type CartLine = { productId: string; quantity: number };
export const cartKey = 'shopstream.cart.v1';
export const intentKey = 'shopstream.checkout.intent.v1';

export function normalize(lines: unknown): CartLine[] {
  if (!Array.isArray(lines)) throw new Error('Unrecognized cart data.');
  const counts = new Map<string, number>();
  for (const line of lines) {
    if (!line || typeof line.productId !== 'string' || !/^[A-Za-z0-9._-]{1,64}$/.test(line.productId) ||
      !Number.isSafeInteger(line.quantity) || line.quantity < 1) throw new Error('Unrecognized cart item.');
    const count = (counts.get(line.productId) ?? 0) + line.quantity;
    if (count > 2147483647) throw new Error('Quantity is too large.');
    counts.set(line.productId, count);
  }
  return Array.from(counts, ([productId, quantity]) => ({ productId, quantity }));
}

export function readCart(): CartLine[] {
  const raw = sessionStorage.getItem(cartKey);
  if (raw === null) return [];
  const cart = JSON.parse(raw);
  if (cart?.version !== 1) throw new Error('This cart version cannot be opened.');
  return normalize(cart.lines);
}

export function canonical(lines: CartLine[]) {
  return normalize(lines).sort((a, b) => a.productId < b.productId ? -1 : a.productId > b.productId ? 1 : 0);
}
export function sameCart(a: CartLine[], b: CartLine[]) {
  return JSON.stringify(canonical(a)) === JSON.stringify(canonical(b));
}
export function writeCart(lines: CartLine[]) {
  const next = normalize(lines);
  sessionStorage.setItem(cartKey, JSON.stringify({ version: 1, lines: next }));
  sessionStorage.removeItem(intentKey);
  return next;
}
