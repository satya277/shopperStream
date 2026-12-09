export type CartLine = { productId: string; quantity: number };
const key = 'shopstream.cart.v1';
const validId = /^[A-Za-z0-9._-]{1,64}$/;

// Project known fields, never carrying prices or other catalogue data over the boundary.
export function readCart(): CartLine[] {
  const raw = sessionStorage.getItem(key);
  if (!raw) return [];
  const cart = JSON.parse(raw);
  if (cart?.version !== 1 || !Array.isArray(cart.lines)) throw new Error('This cart version cannot be opened.');
  const counts = new Map<string, number>();
  for (const line of cart.lines) {
    if (!line || typeof line.productId !== 'string' || !validId.test(line.productId) ||
      !Number.isSafeInteger(line.quantity) || line.quantity < 1) throw new Error('This cart could not be read.');
    const count = (counts.get(line.productId) ?? 0) + line.quantity;
    if (count > 2147483647) throw new Error('This quantity is too large.');
    counts.set(line.productId, count);
  }
  return Array.from(counts, ([productId, quantity]) => ({ productId, quantity }));
}

export function addOne(productId: string, stockLevel: number) {
  if (!validId.test(productId) || !Number.isInteger(stockLevel) || stockLevel < 0 || stockLevel > 2147483647)
    throw new Error('Invalid catalog item.');
  const lines = readCart();
  const existing = lines.find(line => line.productId === productId);
  if ((existing?.quantity ?? 0) >= stockLevel) throw new Error('Your cart already contains all available units.');
  if (existing) existing.quantity++;
  else lines.push({ productId, quantity: 1 });
  sessionStorage.setItem(key, JSON.stringify({ version: 1, lines }));
  return lines;
}

export function cartCount() {
  try { return readCart().reduce((sum, line) => sum + line.quantity, 0); }
  catch { return 0; }
}
