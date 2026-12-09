import { Component, useCallback, useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Link, NavLink, Route, Routes, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { addOne, cartCount } from './cart';
import { money, product, products, related, report, search, type Listing, type Product } from './catalog';
import { HeroPlate, Mark, Plate } from './Artwork';
import { Resource } from './Resource';
import { KeywordComparison } from './KeywordComparison';

const productPath = (id: string) => `/products/${encodeURIComponent(id)}`;
const searchPath = (q: string) => `/search?${new URLSearchParams({ q })}`;
const prompts = ['Morning coffee ritual', 'Gift for someone who runs', 'Wireless listening for commuting'];

function SearchBox({ initial = '' }: { initial?: string }) {
  const [query, set] = useState(initial);
  const navigate = useNavigate();
  function submit(e: FormEvent) {
    e.preventDefault();
    if (query.trim()) navigate(searchPath(query.trim()));
  }
  return <form className="searchbox" role="search" onSubmit={submit}>
    <label className="sr-only" htmlFor="find">Describe what you’re looking for</label>
    <svg aria-hidden="true" width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><circle cx="10" cy="10" r="6.5"/><path d="m15 15 6 6"/></svg>
    <input id="find" data-testid="search-input" type="search" value={query} required maxLength={500}
      placeholder="Try “morning coffee ritual”" onChange={e => set(e.target.value)}/>
    <button data-testid="search-submit" type="submit">Search <span aria-hidden="true">↗</span></button>
  </form>;
}

function Card({ item, id, note, testId }: { item: Listing; id: string; note?: string; testId?: string }) {
  return <li><Link className="card" to={productPath(id)} data-testid={testId}>
    <Plate name={item.name} category={item.category}/>
    <div className="card-copy"><span className="eyebrow">{item.category}</span><h3>{item.name}</h3>
      {note && <p>{note}</p>}
      <div className="card-foot"><strong>{money(item.price)}</strong>
        <span className={item.stockLevel > 0 ? 'stock' : 'out'}>{item.stockLevel > 0 ? 'In stock' : 'Sold out'}</span>
      </div>
    </div></Link></li>;
}

function Home() {
  const [params, set] = useSearchParams();
  const category = params.get('category') || '';
  const rawPage = Number(params.get('page'));
  const page = Number.isSafeInteger(rawPage) && rawPage >= 0 ? rawPage : 0;
  const load = useCallback((signal: AbortSignal) => products(page, category, signal), [page, category]);
  function filter(cat: string, index = 0) {
    const next = new URLSearchParams();
    if (cat) next.set('category', cat);
    if (index) next.set('page', String(index));
    set(next);
  }
  return <>
    <section className="hero"><div>
      <span className="eyebrow kicker"><i/> SHOPSTREAM FIELD GUIDE</span>
      <h1>Find your next<br/><em>everyday essential.</em></h1>
      <p>Goods for the way you live. Search by an idea, a routine, or the person you have in mind.</p>
      <SearchBox/><div className="suggestions"><span>Try</span>{prompts.slice(0, 2).map(p => <Link key={p} to={searchPath(p)}>{p}</Link>)}</div>
    </div><HeroPlate/></section>
    <section aria-labelledby="collection"><div className="section-head"><div><span className="eyebrow">01 / BROWSE</span><h2 id="collection">The collection</h2></div>
      <label className="filter">Category <select value={category} onChange={e => filter(e.target.value)}>
        <option value="">All categories</option><option value="ELECTRONICS">Electronics</option><option value="APPAREL">Apparel</option><option value="HOME">Home</option><option value="DRINKWARE">Drinkware</option><option value="BEVERAGES">Food &amp; drink</option><option value="BEAUTY">Fragrance</option>
      </select></label></div>
      <Resource key={`${page}|${category}`} label="the collection" load={load}>{data => <>
        {data.content.length ? <ul className="cards">{data.content.map(p => <Card key={p.id} item={p} id={p.id} note={p.shortDescription}/>)}</ul> : <p className="notice">No items on this page. <button className="text-button" onClick={() => filter('')}>View all goods</button></p>}
        {data.totalPages > 1 && <nav aria-label="Collection pages" className="pagination">
          <button disabled={!page} onClick={() => filter(category, page - 1)}>Previous</button>
          Page {page + 1} of {data.totalPages}
          <button disabled={page >= data.totalPages - 1} onClick={() => filter(category, page + 1)}>Next</button></nav>}
      </>}</Resource></section>
  </>;
}

function SearchPage() {
  const [params] = useSearchParams();
  const query = params.get('q')?.trim() || '';
  const load = useCallback((signal: AbortSignal) => search(query, signal), [query]);
  return <><section className="intro"><span className="eyebrow kicker"><i/> DISCOVERY / SEARCH</span><h1>Search the collection.</h1>
    <p>Tell us what you have in mind. We’ll find the closest matches.</p><SearchBox key={query} initial={query}/></section>
    {!query ? <div className="notice">Need an idea? <Link to={searchPath(prompts[1])}>{prompts[1]} ↗</Link></div> :
      <Resource key={query} label="search results" load={load}>{data => <>
        <div className="section-head"><div><span className="eyebrow">{data.results.length} MATCHES</span><h2>Results for “{query}”</h2></div>
          {data.searchMode === 'KEYWORD_FALLBACK' && <span className="badge" data-testid="fallback-badge" role="status">Keyword fallback</span>}</div>
        {data.searchMode === 'KEYWORD_FALLBACK' && <p>{data.results.length ?
          'Semantic search is temporarily unavailable. These results match your keywords.' :
          'Semantic search is temporarily unavailable, and no catalog items match those keywords.'}</p>}
        {data.results.length ? <ul className="cards">{data.results.map(p => <Card key={p.productId} id={p.productId} item={p} testId="search-result"/>)}</ul> :
          <p className="notice" role="status" data-testid="no-relevant-results">
            {data.searchMode === 'SEMANTIC' ? 'No sufficiently relevant items were found in this catalog.' : 'No keyword matches were found in this catalog.'}
            {' '}Try a broader phrase or <Link to="/">browse all goods</Link>.
          </p>}
        <KeywordComparison query={query}/>
      </>}</Resource>}
  </>;
}

function ProductInfo({ item, refresh }: { item: Product; refresh: () => void }) {
  const [feedback, setFeedback] = useState<{ ok: boolean; message: string }>();
  const available = item.stockLevel > 0 && item.status.toUpperCase() === 'ACTIVE';
  return <section className="detail"><Plate detail name={item.name} category={item.category}/>
    <div><span className="eyebrow">{item.category} / {item.sku}</span><h1>{item.name}</h1>
      <p className="lead">{item.shortDescription}</p><p>{item.description}</p>
      <div className="tags">{item.tags.map(t => <span key={t}>{t}</span>)}</div>
      <div className="detail-price"><strong>{money(item.price)}</strong><span className={available ? 'stock' : 'out'}>{available ? `${item.stockLevel} available` : 'Currently unavailable'}</span></div>
      <button className="primary" data-testid="add-to-cart" disabled={!available} onClick={() => {
        try { addOne(item.id, item.stockLevel); refresh(); setFeedback({ ok: true, message: `${item.name} added to cart.` }); }
        catch (error) { report('submit_failure'); setFeedback({ ok: false, message: error instanceof Error ? error.message : 'Couldn’t save your cart.' }); }
      }}>Add to cart <span aria-hidden="true">＋</span></button>
      {feedback && <p role={feedback.ok ? 'status' : 'alert'}>{feedback.message} <a href="/cart">View cart →</a></p>}
    </div></section>;
}

function ProductPage({ refresh }: { refresh: () => void }) {
  const { id = '' } = useParams();
  const loadProduct = useCallback((signal: AbortSignal) => product(id, signal), [id]);
  const loadRelated = useCallback((signal: AbortSignal) => related(id, signal), [id]);
  return <><nav className="crumb" aria-label="Breadcrumb"><Link to="/">Collection</Link><span>/</span> Product details</nav>
    <Resource key={id} load={loadProduct} label="the product">{item => <>
      <ProductInfo item={item} refresh={refresh}/>
      <section><div className="section-head"><div><span className="eyebrow">02 / RELATED GOODS</span><h2>You might also like</h2></div></div>
        <Resource load={loadRelated} label="related products">{data => data.results.length ?
          <ul className="cards related">{data.results.map(p => <Card key={p.productId} id={p.productId} item={p} note={p.reason} testId="related-item"/>)}</ul> :
          <p className="notice">No similar items yet. <Link to="/">Explore the collection</Link>.</p>}</Resource>
      </section>
    </>}</Resource></>;
}

class Boundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() { return { failed: true }; }
  componentDidCatch() { report('route_failure'); }
  render() { return this.state.failed ? <div className="notice" role="alert"><h1>This page couldn’t be displayed.</h1><a href="/">Return to the collection</a></div> : this.props.children; }
}

export default function App() {
  const location = useLocation();
  const destination = location.pathname === '/search' ? location.pathname + location.search : location.pathname;
  const lastDestination = useRef(destination);
  const [count, setCount] = useState(cartCount);
  useEffect(() => {
    const sync = () => setCount(cartCount());
    window.addEventListener('pageshow', sync);
    return () => window.removeEventListener('pageshow', sync);
  }, []);
  useEffect(() => {
    document.title = `${location.pathname === '/' ? 'The collection' : location.pathname === '/search' ? 'Search' : 'Product details'} · ShopStream`;
  }, [location.pathname]);
  useEffect(() => {
    if (lastDestination.current !== destination) document.getElementById('main')?.focus();
    lastDestination.current = destination;
  }, [destination]);
  return <><a href="#main" className="skip">Skip to content</a><header><div className="bar">
    <Link to="/" className="brand"><Mark/>ShopStream</Link>
    <nav aria-label="Main"><NavLink to="/" end>Collection</NavLink><NavLink to="/search">Search</NavLink><a className="order-nav" href="/orders/lookup">Order lookup</a></nav>
    <a className="bag" href="/cart" data-testid="cart-link">Cart <span>{count}</span></a>
  </div></header>
    <main id="main" tabIndex={-1}><Boundary key={location.pathname + location.search}><Routes>
      <Route path="/" element={<Home/>}/><Route path="/search" element={<SearchPage/>}/>
      <Route path="/products/:id" element={<ProductPage refresh={() => setCount(cartCount())}/>}/>
      <Route path="*" element={<div className="intro"><span className="eyebrow">404</span><h1>Page not found.</h1><Link to="/">Back to the collection</Link></div>}/>
    </Routes></Boundary></main><footer><strong>ShopStream</strong><span>THE EVERYDAY COLLECTION</span><a href="/orders/lookup">Find an order ↗</a></footer>
  </>;
}
