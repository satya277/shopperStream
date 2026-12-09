import {test} from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import {createGateway,route} from './gateway.mjs';

test('public resources, deep links, and asset paths have one owner',()=>{
  for (const [path,owner] of [['/api/products/a/related','DISCOVERY_URL'],['/api/search/semantic','DISCOVERY_URL'],
    ['/api/orders/ORD-1','COMMERCE_URL'],['/api/products','COMMERCE_URL'],['/checkout','CHECKOUT_APP_URL'],
    ['/orders/lookup','CHECKOUT_APP_URL'],['/checkout-assets/x.js','CHECKOUT_APP_URL'],['/products/a','DISCOVERY_APP_URL'],
    ['/discovery-assets/x.js','DISCOVERY_APP_URL']]) {
    assert.deepEqual(route(path),[owner,path.startsWith('/api/')?path.slice(4):path]);
  }
  assert.equal(route('/api/actuator/health'),null);
});

test('proxy preserves request identity, provider status and safe telemetry', async(t)=>{
  const listen=async(s)=>{
    await new Promise(resolve=>s.listen(0,'127.0.0.1',resolve));
    t.after(()=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections();}));
    return `http://127.0.0.1:${s.address().port}`;
  };
  let observed;
  const upstream=await listen(http.createServer(async(req,res)=>{
    let body=''; for await(const chunk of req) body+=chunk;
    observed={path:req.url,key:req.headers['idempotency-key'],trace:req.headers.traceparent,body};
    res.writeHead(409,{'content-type':'application/json'}); res.end('{"code":"INSUFFICIENT_STOCK"}');
  }));
  const base=await listen(createGateway({COMMERCE_URL:upstream}));
  const trace='00-00112233445566778899aabbccddeeff-0011223344556677-01';
  const reply=await fetch(`${base}/api/orders`,{method:'POST',headers:{'Idempotency-Key':'retry',traceparent:trace},body:'{}'});
  assert.equal(reply.status,409);
  assert.equal(reply.headers.get('cache-control'),'no-store');
  assert.deepEqual(observed,{path:'/orders',key:'retry',trace,body:'{}'});
  for(const [event,status] of [['route_failure',204],['buyer@example.test',400]]) {
    const r=await fetch(`${base}/api/telemetry`,{method:'POST',body:JSON.stringify({app:'checkout',event})});
    assert.equal(r.status,status);
  }
  const metrics=await (await fetch(`${base}/metrics`)).text();
  assert.match(metrics,/route_failure"\} 1/);assert.doesNotMatch(metrics,/@/);
});
