import { request } from './http';
import type { CartLine } from './cart';

type Summary = { id: string; sku: string; name: string; category: string; price: number; stockLevel: number; status: string };
export type CartItem = CartLine & { product: Summary };
export function hydrate(lines: CartLine[], signal: AbortSignal) {
  return Promise.all(lines.map(async line => ({
    ...line, product: await request<Summary>(`/api/products/${encodeURIComponent(line.productId)}`, { signal })
  })));
}
export function isAvailable({ product, quantity }: CartItem) {
  return product.status === 'ACTIVE' && product.stockLevel >= quantity;
}
export const subtotal = (items: CartItem[]) => items.reduce((sum, item) => sum + Math.round(item.product.price * 100) * item.quantity, 0) / 100;
