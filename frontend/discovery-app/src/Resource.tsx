import { useEffect, useState, type ReactNode } from 'react';
import { report } from './catalog';

type Props<T> = { load: (signal: AbortSignal) => Promise<T>; label: string; children: (value: T) => ReactNode };
export function Resource<T>({ load, label, children }: Props<T>) {
  const [revision, retry] = useState(0);
  const [result, set] = useState<{ value: T } | { error: string } | null>(null);
  useEffect(() => {
    let active = true;
    const request = new AbortController();
    const timer = setTimeout(() => request.abort(), 30000);
    set(null);
    load(request.signal)
      .then(value => { if (active) set({ value }); })
      .catch(error => {
        if (!active) return;
        report('route_failure');
        set({ error: request.signal.aborted ? 'The request timed out.' : error.message || 'Check your connection.' });
      })
      .finally(() => clearTimeout(timer));
    return () => { active = false; clearTimeout(timer); request.abort(); };
  }, [load, revision]);
  if (!result) return <p className="notice" role="status">Loading {label}…</p>;
  if ('error' in result) return <div className="notice"><p role="alert">Couldn’t load {label}. {result.error}</p>
    <button className="text-button" onClick={() => retry(n => n + 1)}>Try again</button></div>;
  return <>{children(result.value)}</>;
}
