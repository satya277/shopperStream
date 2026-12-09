import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { getOrder, orderHistory, type Order } from './orders';
import { money, report } from './http';

const receiptPath = (number: string) => `/orders/${encodeURIComponent(number)}`;
const placedOn = (date: string) => new Date(date).toLocaleString('en-US', { year: 'numeric', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit' });

function Receipt({ order, confirmed }: { order: Order; confirmed: boolean }) {
  return <><div className="receipt-head"><div className="stamp" aria-hidden="true">✓</div><div>
    <span className="eyebrow">SHOPSTREAM / ORDER RECORD</span><h1>{confirmed ? 'Order confirmed.' : 'Your order.'}</h1><p>Keep your order number and email for future lookup.</p></div></div>
    <div className="layout"><section className="panel"><div className="panel-head"><span className="eyebrow">01 / RECEIPT</span><h2>Order details</h2></div>
      <dl className="facts"><div><dt>Order number</dt><dd data-testid="order-number">{order.orderNumber}</dd></div><div><dt>Status</dt><dd><span className="tag">{order.status}</span></dd></div>
        <div><dt>Placed on</dt><dd><time dateTime={order.createdAt}>{placedOn(order.createdAt)}</time></dd></div><div><dt>Customer email</dt><dd>{order.customerEmail}</dd></div></dl>
      <ul className="lines">{order.lines.map(line => <li className="receipt-line" key={line.productId}><div><strong>{line.productName}</strong><p>{line.quantity} × {money(line.unitPrice)}</p></div><strong>{money(line.quantity * line.unitPrice)}</strong></li>)}</ul>
      <div className="subtotal"><span>Order subtotal</span><strong>{money(order.subtotal)}</strong></div>
    </section><aside className="summary"><span className="eyebrow">02 / NEXT STEPS</span><h2>Back to browsing?</h2><p>Discover more goods for everyday life.</p><a className="primary wide" href="/">Explore the collection ↗</a><Link className="text-link" to="/orders/lookup">Look up another order</Link></aside></div>
  </>;
}

export function Lookup({ initialNumber = '' }: { initialNumber?: string }) {
  const [number, setNumber] = useState(initialNumber);
  const [email, setEmail] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [history, setHistory] = useState<Order[]>();
  const [historyEmail, setHistoryEmail] = useState('');
  const active = useRef<AbortController>();
  const navigate = useNavigate();
  useEffect(() => () => { active.current?.abort(); active.current = undefined; }, []);
  async function submit(event: FormEvent) {
    event.preventDefault();
    active.current?.abort();
    const request = new AbortController();
    active.current = request;
    const timeout = setTimeout(() => request.abort(), 20000);
    setBusy(true); setError(''); setHistory(undefined);
    const customer = email.trim(), orderNumber = number.trim();
    try {
      if (orderNumber) {
        const order = await getOrder(orderNumber, customer, request.signal);
        if (active.current === request) navigate(receiptPath(order.orderNumber), { state: { email: customer, order } });
      } else {
        const rows = await orderHistory(customer, request.signal);
        if (active.current === request) { setHistory(rows); setHistoryEmail(customer); }
      }
    } catch (e) {
      if (active.current === request) {
        setError(request.signal.aborted ? 'Order lookup timed out. Try again.' : e instanceof Error ? e.message : 'Order lookup failed.');
        report('submit_failure');
      }
    } finally { clearTimeout(timeout); if (active.current === request) { active.current = undefined; setBusy(false); } }
  }
  return <><div className="intro"><span className="eyebrow kicker"><i/> SHOPSTREAM / CUSTOMER DESK</span><h1>Find an order.</h1>
    <p>Enter the email you used at checkout. Add an order number to open a specific receipt.</p></div>
    <div className="layout"><section className="panel lookup"><span className="eyebrow">01 / ORDER LOOKUP</span><h2>Your details</h2>
      <form onSubmit={submit}><label htmlFor="order-no">Order number <span>(optional)</span></label>
        <input id="order-no" data-testid="lookup-number" value={number} maxLength={120} onChange={e => setNumber(e.target.value)}/>
        <label htmlFor="order-email">Email address</label><input id="order-email" type="email" autoComplete="email" required maxLength={254} data-testid="lookup-email" value={email} onChange={e => setEmail(e.target.value)}/>
        {error && <p className="notice" role="alert">{error}</p>}
        <button className="primary" data-testid="lookup-submit" type="submit" disabled={busy}>{busy ? 'Looking up…' : 'Find order'} <span aria-hidden="true">→</span></button>
      </form></section><aside className="summary"><span className="eyebrow">02 / GOOD TO KNOW</span><h2>No number handy?</h2>
        <p>Leave the order number blank to see the order history for your email.</p></aside></div>
    {history && <section className="panel history" aria-live="polite"><span className="eyebrow">RESULTS</span><h2>Order history</h2>
      {history.length ? <ul className="lines">{history.map(order => <li key={order.orderNumber} className="receipt-line"><div><Link to={receiptPath(order.orderNumber)} state={{ email: historyEmail, order }}>{order.orderNumber}</Link><p>{placedOn(order.createdAt)} · {order.status}</p></div><strong>{money(order.subtotal)}</strong></li>)}</ul> : <p>No orders found for that email address.</p>}</section>}
  </>;
}

export function OrderPage() {
  const { orderNumber = '' } = useParams();
  const location = useLocation();
  const state = location.state as { email?: string; order?: Order; confirmed?: boolean } | null;
  const order = state?.order;
  if (order && order.orderNumber === orderNumber && order.customerEmail === state?.email?.trim().toLowerCase())
    return <Receipt order={order} confirmed={state?.confirmed === true}/>;
  return <Lookup initialNumber={orderNumber}/>;
}
