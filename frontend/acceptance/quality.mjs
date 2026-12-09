// Real model quality gate: deliberately rejects a healthy HTTP 200 in fallback mode.
import assert from 'node:assert/strict';
import {setTimeout as delay} from 'node:timers/promises';
import {pathToFileURL} from 'node:url';
export const base = process.env.SHOPSTREAM_URL || `http://127.0.0.1:${process.env.SHOPSTREAM_PORT || 8080}`;
const cases = [
  {query:'wireless listening for commuting',expected:['PRD-001'],category:'ELECTRONICS'},
  {query:'gift for someone who runs',expected:['PRD-004','PRD-008'],category:'APPAREL'},
  {query:'morning coffee ritual',expected:['PRD-005'],category:'HOME'},
  {query:'coffee',expected:['PRD-005','PRD-024'],excludeCategory:'BEAUTY'}
];
const minimumSemanticScore = 0.64;
export async function search(query,limit=3) {
  const res = await fetch(`${base}/api/search/semantic`, {method:'POST',
    headers:{'content-type':'application/json'},body:JSON.stringify({query,limit}),signal:AbortSignal.timeout(32000)});
  assert.equal(res.status,200); return res.json();
}
export async function ready(timeout=300000) {
  const end = Date.now()+timeout;
  let last;
  do {
    try { last = (await search('earbuds',1)).searchMode; if (last === 'SEMANTIC') return; }
    catch (e) { last = e.message; }
    await delay(2000);
  } while (Date.now()<end);
  throw Error(`Semantic readiness timed out (last response: ${last})`);
}
export async function quality() {
  const results=[];
  for (const {query,expected,category,excludeCategory} of cases) {
    const literal = await fetch(`${base}/api/products?${new URLSearchParams({q:query})}`).then(r=>r.json());
    const data = await search(query);
    const top3=data.results.map(x=>x.productId);
    const result={query,keyword:literal.content.map(x=>x.id),mode:data.searchMode,top3};
    console.log(JSON.stringify(result));
    assert.equal(data.searchMode,'SEMANTIC');
    assert.ok(data.results.every(item=>item.score>=minimumSemanticScore),`${query}: semantic results below relevance threshold`);
    assert.ok(top3.some(x=>expected.includes(x)),`${query}: ${top3}`);
    if (category) assert.ok(data.results.every(item=>item.category===category),
      `${query}: results must stay in the intended category ${category}`);
    if (excludeCategory) assert.ok(data.results.every(item=>item.category!==excludeCategory),
      `${query}: weak neighbors from ${excludeCategory} must be excluded`);
    for (let i=1;i<data.results.length;i++) assert.ok(data.results[i-1].score>=data.results[i].score);
    results.push(result);
  }
  const unsupported = await search('Toy Automobile',12);
  assert.equal(unsupported.searchMode,'SEMANTIC');
  assert.deepEqual(unsupported.results,[],'unsupported intent must not receive weak nearest-neighbor products');
  console.log(JSON.stringify({query:'Toy Automobile',mode:unsupported.searchMode,resultCount:unsupported.results.length}));
  const party = await search('Some apparel for a Party',12);
  assert.equal(party.searchMode,'SEMANTIC');
  assert.ok(party.results.every(item=>item.category==='APPAREL' && item.score>=minimumSemanticScore),
    'explicit apparel intent must exclude other categories and weak neighbors');
  assert.ok(party.results.every(item=>item.productId!=='PRD-011'),
    'the weakly related work apron must not appear for party apparel');
  console.log(JSON.stringify({query:'Some apparel for a Party',mode:party.searchMode,
    results:party.results.map(({productId,name,score})=>({productId,name,score}))}));
  const drinks = await search('something to drink',12);
  assert.equal(drinks.searchMode,'SEMANTIC');
  assert.ok(drinks.results.length > 0,'the expanded catalog has drinkable products');
  assert.ok(drinks.results.every(item=>item.category==='BEVERAGES' && item.score>=minimumSemanticScore),
    'explicit drink intent must return beverages, not drinkware');
  assert.ok(drinks.results.every(item=>item.productId!=='PRD-005'),
    'drinkware must not appear as a drink');
  console.log(JSON.stringify({query:'something to drink',mode:drinks.searchMode,
    results:drinks.results.map(({productId,name,score})=>({productId,name,score}))}));
  const drinkware = await search('something to drink in',12);
  assert.equal(drinkware.searchMode,'SEMANTIC');
  assert.ok(drinkware.results.length > 0,'the expanded catalog has drinkware products');
  assert.ok(drinkware.results.every(item=>item.category==='DRINKWARE' && item.score>=minimumSemanticScore),
    'container intent must return drinkware, not beverages or unrelated products');
  console.log(JSON.stringify({query:'something to drink in',mode:drinkware.searchMode,
    results:drinkware.results.map(({productId,name,score})=>({productId,name,score}))}));
  const perfume = await search('perfume',12);
  assert.equal(perfume.searchMode,'SEMANTIC');
  assert.ok(perfume.results.length > 0,'the expanded catalog has fragrance products');
  assert.ok(perfume.results.every(item=>item.category==='BEAUTY' && item.score>=minimumSemanticScore),
    'explicit perfume intent must return fragrance products');
  console.log(JSON.stringify({query:'perfume',mode:perfume.searchMode,
    results:perfume.results.map(({productId,name,score})=>({productId,name,score}))}));
  for (const id of ['PRD-001','PRD-004','PRD-005','PRD-015','PRD-019','PRD-023']) {
    const {results}=await fetch(`${base}/api/products/${id}/related?type=SIMILAR`).then(r=>r.json());
    assert.ok(results.length>=3 && results.length<=6);
    assert.equal(new Set(results.map(x=>x.productId)).size,results.length);
    for (const r of results) { assert.notEqual(r.productId,id); assert.ok(r.reason && typeof r.price==='number'); }
  }
  return results;
}
if (process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href) { await ready(); await quality(); }
