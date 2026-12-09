import { Component, useEffect, useRef, type ReactNode } from 'react';
import { Link, NavLink, Route, Routes, useLocation } from 'react-router-dom';
import { Bag } from './Bag';
import { Lookup, OrderPage } from './Receipts';
import { report } from './http';

class Boundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() { return { failed: true }; }
  componentDidCatch() { report('route_failure'); }
  render() {
    return this.state.failed ? <div className="notice" role="alert"><h1>This page couldn’t be displayed.</h1>
      <p>If you were placing an order, look it up before trying again.</p><Link to="/orders/lookup">Find an order</Link></div> : this.props.children;
  }
}
export default function App() {
  const { pathname, key } = useLocation();
  const previous = useRef(key);
  useEffect(() => {
    if (previous.current !== key) document.getElementById('main')?.focus();
    previous.current = key;
  }, [key]);
  useEffect(() => {
    document.title = `${pathname === '/cart' ? 'Your cart' : pathname === '/checkout' ? 'Checkout' : pathname === '/orders/lookup' ? 'Order lookup' : 'Order details'} · ShopStream`;
  }, [pathname]);
  return <><a href="#main" className="skip">Skip to content</a><header><div className="bar">
    <a className="brand" href="/"><svg aria-hidden="true" width="33" height="33" viewBox="0 0 36 36"><rect width="36" height="36" rx="10" fill="#205948"/><g stroke="#fff9e8" strokeWidth="2.6" fill="none" strokeLinecap="round"><path d="M7 15c7-8 14 7 22-1M7 21c7-8 14 7 22-1"/></g></svg>ShopStream</a>
    <nav aria-label="Main"><a href="/">Collection</a><a href="/search">Search</a><NavLink to="/orders/lookup">Order lookup</NavLink></nav>
    <NavLink className="bag" to="/cart" data-testid="cart-link">Cart</NavLink>
  </div></header>
    <main id="main" tabIndex={-1}><Boundary key={key}><Routes>
      <Route path="/cart" element={<Bag checkout={false}/>}/><Route path="/checkout" element={<Bag checkout/>}/>
      <Route path="/orders/lookup" element={<Lookup/>}/><Route path="/orders/:orderNumber" element={<OrderPage/>}/>
      <Route path="*" element={<div className="intro"><span className="eyebrow">404</span><h1>Page not found.</h1><a href="/">Back to the collection</a></div>}/>
    </Routes></Boundary></main><footer><strong>ShopStream</strong><span>THE EVERYDAY COLLECTION</span><Link to="/orders/lookup">Find an order ↗</Link></footer>
  </>;
}
