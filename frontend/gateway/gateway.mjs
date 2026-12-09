import http from 'node:http';
import { pathToFileURL } from 'node:url';

// Only these public resources pass the edge. In particular /api/actuator is not a route.
export function route(path) {
  if (/^\/api\/(search\/semantic|products\/[^/]+\/related)$/.test(path)) return ['DISCOVERY_URL', path.slice(4)];
  if (/^\/api\/(products|orders)(\/[^/]+)?$/.test(path)) return ['COMMERCE_URL', path.slice(4)];
  if (path === '/api' || path.startsWith('/api/')) return null;
  return [/^\/(cart|checkout|orders|checkout-assets)(\/|$)/.test(path) ? 'CHECKOUT_APP_URL' : 'DISCOVERY_APP_URL', path];
}

const hopByHop = ['connection','keep-alive','proxy-authenticate','proxy-authorization','te','trailer','transfer-encoding','upgrade'];
function forwardHeaders(headers) {
  const result = {...headers};
  for (const name of [...hopByHop, ...(headers.connection || '').toLowerCase().split(',').map(s => s.trim())]) delete result[name];
  return result;
}

export function createGateway(env) {
  const counts = new Map();
  return http.createServer(async (req, res) => {
    function error(status, code, message) {
      if (res.headersSent) return res.destroy();
      res.writeHead(status, {'content-type':'application/json','cache-control':'no-store'});
      res.end(JSON.stringify({code,message}));
    }
    let url;
    try { url = new URL(req.url, 'http://localhost'); }
    catch { return error(400,'INVALID_PATH','Invalid request path'); }
    if (url.pathname === '/healthz') return res.end('ok\n');
    if (url.pathname === '/metrics') {
      res.setHeader('content-type','text/plain; version=0.0.4');
      return res.end('# TYPE shopstream_browser_failures_total counter\n' +
        [...counts].map(([key,n]) => `shopstream_browser_failures_total{${key}} ${n}\n`).join(''));
    }
    if (url.pathname === '/api/telemetry') {
      if (req.method !== 'POST') return error(405,'METHOD','Use POST');
      let payload = '';
      try {
        for await (const chunk of req) {
          if (payload.length + chunk.length > 512) return error(413,'SIZE','Event too large');
          payload += chunk;
        }
        const {app,event} = JSON.parse(payload);
        if (!['checkout','discovery'].includes(app) || !['route_failure','submit_failure'].includes(event)) throw Error();
        const key = `app="${app}",event="${event}"`;
        counts.set(key,(counts.get(key) || 0) + 1);
        res.writeHead(204); return res.end();
      } catch { return error(400,'INVALID_EVENT','Invalid browser event'); }
    }
    const target = route(url.pathname);
    if (!target) return error(404,'NOT_FOUND','Unknown API resource');
    const upstream = new URL(env[target[0]]);
    const headers = forwardHeaders(req.headers);
    headers.host = upstream.host;
    const proxy = http.request({
      hostname:upstream.hostname, port:upstream.port || 80, method:req.method,
      path:target[1] + url.search, headers
    }, response => {
      const out = forwardHeaders(response.headers);
      if (url.pathname.startsWith('/api/')) out['cache-control'] = 'no-store';
      res.writeHead(response.statusCode, out);
      response.on('error', () => res.destroy());
      response.pipe(res);
    });
    proxy.setTimeout(30000, () => proxy.destroy(new Error('timeout')));
    proxy.on('error', () => error(502,'UPSTREAM_UNAVAILABLE','Service temporarily unavailable'));
    res.on('close', () => { if (!res.writableEnded) proxy.destroy(); });
    req.on('error', () => proxy.destroy());
    req.pipe(proxy);
  });
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href)
  createGateway(process.env).listen(Number(process.env.PORT || 8080),'0.0.0.0');
