// Run against the local demo stack. Retains databases, model and the sample order.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {setTimeout as delay} from 'node:timers/promises';
import {base, ready} from './quality.mjs';

const root = fileURLToPath(new URL('../../', import.meta.url));
const apps = ['commerce','discovery','discovery-app','checkout-app','gateway'];
function compose(...args) {
  return execFileSync('docker',['compose',...args],{cwd:root,encoding:'utf8',timeout:900000}).trim();
}
function identities() {
  const raw=compose('ps','--format','json');
  const rows=raw.startsWith('[')?JSON.parse(raw):raw.split('\n').filter(Boolean).map(row=>JSON.parse(row));
  return Object.fromEntries(rows.map(s=>[s.Service,s.ID]));
}
async function eventually(fn) {
  const end=Date.now()+180000;
  for (;;) {
    try { return await fn(); } catch(e) { if(Date.now()>end) throw e; await delay(1500); }
  }
}
await ready();
const email=`release-${crypto.randomUUID()}@example.test`;
const ack=await fetch(`${base}/api/orders`,{method:'POST',headers:{'Content-Type':'application/json','Idempotency-Key':crypto.randomUUID()},
  body:JSON.stringify({customerEmail:email,lines:[{productId:'PRD-002',quantity:1}]})});
assert.equal(ack.status,201);
const original=await ack.json();
for (const app of apps) {
  const before=identities();
  assert.ok(before[app],`Missing service: ${app}`);
  compose('build',app);
  compose('up','-d','--no-deps','--force-recreate',app);
  await eventually(async()=>{
    for (const [url,contains] of [['/products/PRD-002','discovery-assets/'],['/orders/lookup','checkout-assets/']]) {
      const r=await fetch(base+url); assert.equal(r.status,200); assert.ok((await r.text()).includes(contains));
    }
    const r=await fetch(`${base}/api/orders/${original.orderNumber}?${new URLSearchParams({customerEmail:email})}`);
    assert.equal(r.status,200); assert.deepEqual(await r.json(),original);
  });
  await ready();
  const after=identities();
  assert.notEqual(after[app],before[app]);
  for (const sibling of Object.keys(before).filter(x=>x!==app)) assert.equal(after[sibling],before[sibling],`${app} release replaced ${sibling}`);
  console.log(`${app}: replaced independently; order and routes survived`);
}
