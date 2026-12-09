import { useCallback, useState } from 'react';
import { Link } from 'react-router-dom';
import { products, money } from './catalog';
import { Resource } from './Resource';

/** On demand: comparing exact catalog matches never delays or replaces the semantic results. */
export function KeywordComparison({ query }: { query: string }) {
  const [open, setOpen] = useState(false);
  const load = useCallback((signal: AbortSignal) => products(0, '', signal, query), [query]);
  // Commerce accepts 200 characters; do not silently compare two different queries.
  if (query.length > 200) return null;
  return <section className="notice" aria-label="Keyword comparison">
    <button className="text-button" type="button" aria-expanded={open} aria-controls="comparison"
      onClick={() => setOpen(value => !value)}>{open ? 'Hide keyword comparison' : 'Compare with keyword search'}</button>
    <div id="comparison" hidden={!open}>{open && <Resource label="keyword comparison" load={load}>{page =>
      <><h3>Keyword results for “{query}”</h3>
        <p>These matches look for the literal phrase in the catalog, without semantic ranking.</p>
        {page.content.length > 0 ? <ul>{page.content.map(p => <li key={p.id}>
          <Link to={`/products/${encodeURIComponent(p.id)}`}>{p.name}</Link> · {money(p.price)}
        </li>)}</ul> : <p>No keyword matches.</p>}
        {page.totalElements > page.content.length && <p>Showing {page.content.length} of {page.totalElements} matches.</p>}
      </>}</Resource>}</div>
  </section>;
}
