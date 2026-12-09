import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { readCart, writeCart, type CartLine } from './cart';
import { HttpError, money, report } from './http';
import { hydrate, isAvailable, subtotal, type CartItem } from './inventory';
import { pendingIntent, placeOrder } from './orders';

type CartState = { lines: CartLine[]; problem?: string };
function read(): CartState {
  try { return { lines: readCart() }; }
  catch { return { lines: [], problem: 'Your saved cart could not be opened. Check your browser’s storage settings or start an empty cart.' }; }
}
function CartIcon() {
  return <svg viewBox="0 0 64 64" width="56" height="56" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2"><path d="M13 21h38l4 34H9z"/><path d="M23 27V18a9 9 0 0 1 18 0v9m-19 9c6-6 13 5 21-1"/></svg>;
}
function EmptyBag() {
  return <div className="empty"><CartIcon/><h2>Your cart is empty.</h2><p>Explore the collection and add something you’ll use every day.</p><a href="/" className="primary">Browse the collection ↗</a></div>;
}
function Line({ line, item, edit }: { line: CartLine; item?: CartItem; edit?: (count: number) => void }) {
  const { productId, quantity } = line;
  const name = item?.product.name || productId;
  return <li className="line"><div className={`tile ${(item?.product.category || '').toLowerCase()}`} aria-hidden="true">
    <svg viewBox="0 0 60 60" fill="none" stroke="currentColor" strokeWidth="1.5"><path d="m9 23 21-12 21 12v23L30 57 9 45z" transform="translate(0 -3)"/><path d="m9 20 21 12 21-12M30 32v22M20 14l21 12v9"/></svg></div>
    <div className="line-copy"><span className="eyebrow">{item?.product.category || 'ITEM'}</span><a href={`/products/${encodeURIComponent(productId)}`}>{name}</a>
      {item && <span>{money(item.product.price)} each</span>}
      {item && !isAvailable(item) && <span className="warning">{item.product.status === 'ACTIVE' ? `Only ${item.product.stockLevel} available now` : 'Currently unavailable'}</span>}
      {edit ? <div className="line-actions"><div className="stepper">
        <button type="button" aria-label={`Decrease ${name} quantity`} disabled={quantity <= 1} onClick={() => edit(quantity - 1)}>−</button>
        <span aria-label="Quantity">{quantity}</span>
        <button type="button" aria-label={`Increase ${name} quantity`} disabled={!item || item.product.stockLevel <= quantity} onClick={() => edit(quantity + 1)}>+</button>
      </div><button className="text-button quiet" type="button" onClick={() => edit(0)}>Remove<span className="sr-only"> {name}</span></button></div> : <span>Quantity: {quantity}</span>}
    </div><strong>{item ? money(item.product.price * quantity) : '—'}</strong></li>;
}

export function Bag({ checkout }: { checkout: boolean }) {
  const [cart, setCart] = useState(read);
  const [email, setEmail] = useState(() => {
    try { return pendingIntent(cart.lines)?.body.customerEmail || ''; } catch { return ''; }
  });
  const [live, setLive] = useState<{ items?: CartItem[]; error?: string }>({});
  const [revision, retry] = useState(0);
  const [message, setMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const busy = useRef(false);
  const navigate = useNavigate();
  const lines = cart.lines;
  const intent = !cart.problem ? pendingIntent(lines) : null;
  const canReplay = !!intent && intent.body.customerEmail.toLowerCase() === email.trim().toLowerCase();
  const available = !!live.items && live.items.every(isAvailable);
  const hasShortage = !!live.items && !available;
  useEffect(() => {
    if (cart.problem) report('route_failure');
  }, [cart.problem]);
  // A full-document link can come back from the browser's page cache without remounting.
  useEffect(() => {
    const restore = (event: PageTransitionEvent) => {
      if (event.persisted) { setCart(read()); setLive({}); setMessage(''); }
    };
    window.addEventListener('pageshow', restore);
    return () => window.removeEventListener('pageshow', restore);
  }, []);
  useEffect(() => {
    if (!lines.length) return;
    let active = true;
    const request = new AbortController();
    const timeout = setTimeout(() => request.abort(), 15000);
    setLive({});
    hydrate(lines, request.signal).then(items => { if (active) setLive({ items }); })
      .catch(error => {
        if (active) { report('route_failure'); setLive({ error: error.message || 'Check your connection.' }); }
      }).finally(() => clearTimeout(timeout));
    return () => { active = false; clearTimeout(timeout); request.abort(); };
  }, [lines, revision]);

  function update(next: CartLine[]) {
    try { setCart({ lines: writeCart(next) }); setLive({}); setMessage(''); }
    catch { report('submit_failure'); setMessage('Couldn’t save your cart. Check that browser storage is enabled.'); }
  }
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy.current || (!available && !canReplay)) return;
    busy.current = true; setSubmitting(true); setMessage('');
    try {
      const order = await placeOrder(lines, email);
      navigate(`/orders/${encodeURIComponent(order.orderNumber)}`, { replace: true, state: { email: order.customerEmail, order, confirmed: true } });
    } catch (error) {
      report('submit_failure');
      setMessage(error instanceof HttpError && error.status < 500 ?
        `${error.message}${error.status === 409 ? ' Review the quantities in your cart.' : ''}` :
        'We couldn’t confirm your order. Retry with the same email and cart to safely recover the result.');
      retry(n => n + 1);
    } finally { busy.current = false; setSubmitting(false); }
  }

  return <><nav className="crumb" aria-label="Checkout steps"><a href="/">Collection</a><span>/</span>{checkout ? <><Link to="/cart">Cart</Link><span>/</span>Checkout</> : 'Cart'}</nav>
    <div className="intro"><span className="eyebrow kicker"><i/> SHOPSTREAM / {checkout ? '02' : '01'}</span>
      <h1>{checkout ? 'Checkout.' : 'Your cart.'}</h1><p>{checkout ? 'Confirm your details and place your order.' : 'A final look at your everyday essentials.'}</p></div>
    {message && <div className="notice" role="alert">{message}</div>}
    {cart.problem ? <div className="notice" role="alert">{cart.problem} <button className="text-button" onClick={() => update([])}>Start an empty cart</button></div> :
      !lines.length ? <EmptyBag/> : <div className="layout"><section className="panel" aria-labelledby="items-title">
        <div className="panel-head"><span className="eyebrow">01 / BAG CONTENTS</span><h2 id="items-title">Your items <small>{lines.reduce((n, l) => n + l.quantity, 0)}</small></h2></div>
        {live.error ? <div className="notice"><p role="alert">Couldn’t refresh product details. {live.error}</p><button className="text-button" onClick={() => retry(n => n + 1)}>Try again</button></div> :
          !live.items && <p className="inline-status" role="status">Checking current prices and stock…</p>}
        <ul className="lines">{lines.map(line => <Line key={line.productId} line={line} item={live.items?.find(i => i.productId === line.productId)}
          edit={checkout ? undefined : count => update(lines.map(l => l.productId === line.productId ? { ...l, quantity: count } : l).filter(l => l.quantity > 0))}/>)}</ul>
        {checkout ? <Link to="/cart" className="text-link">← Edit cart</Link> : <a className="text-link" href="/">← Continue shopping</a>}
      </section><aside className="summary">
        <span className="eyebrow">02 / ORDER REVIEW</span><h2>Order summary</h2>
        <div className="subtotal"><span>Subtotal</span><strong>{live.items ? money(subtotal(live.items)) : '—'}</strong></div>
        {hasShortage && <p className="warning">Availability has changed since these items were added.</p>}
        {checkout ? <form onSubmit={submit}><label htmlFor="checkout-email">Email address</label>
          <input type="email" autoComplete="email" required maxLength={254} id="checkout-email" data-testid="checkout-email" value={email} onChange={e => setEmail(e.target.value)} disabled={submitting}/>
          <p>Use this email to find your order later.</p>
          {canReplay && <p className="replay" role="status">An earlier attempt is saved. Retry to confirm its outcome, even if stock has changed.</p>}
          <button type="submit" className="primary wide" data-testid="place-order" disabled={submitting || (!available && !canReplay)}>{submitting ? 'Confirming order…' : canReplay ? 'Retry order' : 'Place order'} <span aria-hidden="true">→</span></button>
        </form> : <><p>Prices and stock are checked again at checkout.</p><Link className="primary wide" to="/checkout" data-testid="checkout-link">Continue to checkout <span aria-hidden="true">→</span></Link></>}
      </aside></div>}
  </>;
}
