import {test, expect} from '@playwright/test';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {ready, quality} from '../quality.mjs';
const cwd=fileURLToPath(new URL('../../../',import.meta.url));
const compose=(...args)=>execFileSync('docker',['compose',...args],{cwd,encoding:'utf8',timeout:120000});
const email=()=>`demo-${crypto.randomUUID()}@example.test`;
test('real model ranks the expanded catalog and explains recommendations',async()=>{await quality();});

test('two apps, refreshed cart, lost acknowledgement, trace and scoped lookup', async({page,request})=>{
  const buyer=email();
  await page.goto('/');
  await page.getByTestId('search-input').fill('gift for someone who runs');
  await page.getByTestId('search-submit').click();
  await page.getByTestId('search-result').filter({hasText:/shorts|hoodie/i}).first().click();
  const source=page.url();
  await page.getByTestId('related-item').first().click();
  await expect(page).not.toHaveURL(source);
  const id=page.url().split('/').pop();
  await expect(page.getByTestId('related-item')).toHaveCount(3);
  await page.getByTestId('add-to-cart').click();
  await page.getByTestId('cart-link').click();
  await page.reload();
  const cart=await page.evaluate(()=>JSON.parse(sessionStorage.getItem('shopstream.cart.v1')));
  expect(cart).toEqual({version:1,lines:[{productId:id,quantity:1}]});
  await page.getByTestId('checkout-link').click();
  await page.getByTestId('checkout-email').fill(buyer);
  const attempts=[]; let first;
  await page.route('**/api/orders',async route=>{
    if(route.request().method()!=='POST') return route.continue();
    const h=route.request().headers(); attempts.push(h);
    if(attempts.length===1){
      const committed=await route.fetch(); expect(committed.status()).toBe(201);
      first=await committed.json(); return route.abort('connectionreset');
    }
    return route.continue();
  });
  await page.getByTestId('place-order').click();
  await expect(page.getByRole('alert')).toBeVisible();
  await page.reload();
  await expect(page.getByTestId('checkout-email')).toHaveValue(buyer);
  await page.getByTestId('place-order').click();
  await expect(page.getByTestId('order-number')).toHaveText(first.orderNumber);
  expect(attempts).toHaveLength(2);
  expect(attempts[1]['idempotency-key']).toBe(attempts[0]['idempotency-key']);
  const trace=attempts[0].traceparent.split('-')[1];
  if(process.env.CHECK_COMPOSE==='1') {
    const placed=compose('logs','--no-color','commerce').split('\n').some(line=>line.includes(trace)&&line.includes('checkout.placed'));
    expect(placed,'browser trace is present on the committed Commerce event').toBe(true);
    console.log(`Browser trace ${trace} matched Commerce checkout.placed; retry returned the same order.`);
  }
  const order=first.orderNumber;
  await page.goto('/orders/lookup');
  await page.getByTestId('lookup-number').fill(order);
  await page.getByTestId('lookup-email').fill(buyer);
  await page.getByTestId('lookup-submit').click();
  await expect(page.getByTestId('order-number')).toHaveText(order);
  expect((await request.get(`/api/orders/${order}?customerEmail=${email()}`)).status()).toBe(404);
  expect(await (await request.get(`/api/orders?customerEmail=${buyer}`)).json()).toEqual([first]);
  expect(await (await request.get('/metrics')).text()).toContain('app="checkout",event="submit_failure"');
});

test('provider outage is visible, measured, and cannot block checkout', async({page,request})=>{
  test.skip(process.env.CHECK_COMPOSE!=='1','Stops only the explicitly selected local Compose provider');
  test.setTimeout(300000);
  const metrics=`http://127.0.0.1:${process.env.DISCOVERY_PORT||18082}/actuator/metrics/discovery.search.latency?tag=mode:KEYWORD_FALLBACK`;
  const count=async()=>{const r=await fetch(metrics); return r.ok?(await r.json()).measurements.find(m=>m.statistic==='COUNT').value:0;};
  const before=await count();
  try {
    compose('stop','ollama');
    await page.goto('/search?q=coffee');
    await expect(page.getByTestId('fallback-badge')).toBeVisible({timeout:30000});
    await expect(page.getByTestId('search-result').first()).toBeVisible();
    const after=await count();
    expect(after).toBeGreaterThan(before);
    const placed=await request.post('/api/orders',{headers:{'Idempotency-Key':crypto.randomUUID()},
      data:{customerEmail:email(),lines:[{productId:'PRD-002',quantity:1}]}});
    expect(placed.status()).toBe(201);
    console.log(`Provider stopped: fallback badge visible, fallback count ${before} → ${after}, checkout HTTP 201.`);
  } finally { compose('start','ollama'); await ready(180000); }
});
