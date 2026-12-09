// Records the real local stack. No intercepted APIs, fixture orders, or simulated search.
import {chromium,expect} from '@playwright/test';
import {setTimeout as delay} from 'node:timers/promises';
import {fileURLToPath} from 'node:url';
import {mkdir,rename} from 'node:fs/promises';
import {base,ready,quality} from './quality.mjs';
await ready();
const evaluations=await quality();
const out=fileURLToPath(new URL('../../demo/',import.meta.url));
await mkdir(out,{recursive:true});
const browser=await chromium.launch(process.env.BROWSER_CHANNEL?{channel:process.env.BROWSER_CHANNEL}:{});
const context=await browser.newContext({viewport:{width:1280,height:840},recordVideo:{dir:out,size:{width:1280,height:840}}});
const page=await context.newPage(),video=page.video();
const start=Date.now(), buyer=`walkthrough-${start}@example.test`;
const at=async seconds=>delay(Math.max(0,start+seconds*1000-Date.now()));
async function caption(title,body) {
  await page.evaluate(({title,body})=>{
    let box=document.querySelector('#walkthrough');
    if(!box){box=document.createElement('aside');box.id='walkthrough';document.body.appendChild(box);}
    box.style.cssText='position:fixed;bottom:10px;left:2%;right:2%;background:#102e27f5;color:#fff;z-index:2147483647;padding:12px 20px;border-radius:8px;font:18px/1.45 system-ui;pointer-events:none;box-shadow:0 2px 15px #0004';
    const strong=document.createElement('strong');strong.textContent=title+'  ·  ';strong.style.color='#e8ca85';
    box.replaceChildren(strong,document.createTextNode(body));
  },{title,body});
}
let trace;
page.on('request',req=>{if(req.method()==='POST'&&req.url().endsWith('/api/orders'))trace=req.headers().traceparent;});
const el=id=>page.getByTestId(id);
try {
  await page.goto(base);
  await caption('ShopStream / 01','A shopper describes an intent, explores a related item and places a stock-checked order. Watch for the handoff between the two independent route apps.');
  await at(18);
  await el('search-input').fill('gift for someone who runs');
  const gift=evaluations[1];
  await caption('The baseline',`GET /products?q=gift for someone who runs returned ${gift.keyword.length} literal matches. The same phrase goes to the semantic endpoint next.`);
  await at(39);
  await el('search-submit').click(); await el('search-result').first().waitFor();
  await caption('Semantic search',`Nomic embeds the query. pgvector compares it to indexed names, descriptions and tags. Live top three: ${gift.top3.join(' · ')}.`);
  await at(61);
  const compare=page.getByRole('button',{name:'Compare with keyword search'});
  await compare.click(); await expect(page.getByText('No keyword matches.')).toBeVisible();
  await caption('Quality gate', evaluations.map(x=>`${x.query}: ${x.top3[0]}`).join('   /   '));
  await at(82);
  await el('search-result').filter({hasText:/shorts|hoodie/i}).first().click();await el('related-item').first().waitFor();
  await caption('Product detail','Price and availability come from Commerce. The search database is rebuildable and cannot set a price.');
  await at(101);
  await el('related-item').first().scrollIntoViewIfNeeded();
  await caption('Similar products','These are three distinct peers in the same category, not claims about items frequently bought together. Select one to open its own product page.');
  await at(122);
  await el('related-item').first().click();await el('add-to-cart').click();
  await caption('The handoff','Add this related item. Discovery writes only its product ID and quantity to a versioned same-tab session cart.');
  await at(144);
  await el('cart-link').click(); await page.reload();await el('checkout-link').waitFor();
  await caption('Cart after refresh','Checkout is a separate build. It reads the cart contract and fetches live prices; no shared React state survives this navigation.');
  await at(162);
  await page.getByRole('button',{name:/increase .* quantity/i}).first().click();
  await caption('Review quantities','The subtotal is for review. The server will lock the products and calculate the final amount when the order commits.');
  await at(181);
  await el('checkout-link').click();await el('checkout-email').fill(buyer);
  await caption('Checkout','The exact cart and an idempotency key are saved before submission. A retry after a lost response retrieves the original order.');
  await at(202);
  await el('place-order').click();await el('order-number').waitFor();
  const number=await el('order-number').innerText();
  await caption('Order committed',`${number}: stock decrement, order lines, snapshot prices and subtotal were persisted in one local transaction.`);
  await at(221);
  await caption('W3C trace',`The checkout request carried trace ID ${trace?.split('-')[1]}. Commerce records checkout.placed with the same trace; no order or email metric labels.`);
  await at(240);
  await page.goto(`${base}/orders/lookup`);await el('lookup-number').fill(number);await el('lookup-email').fill(buyer);
  await caption('Retrieve the order','Use the public order number and the email used at checkout. An unmatched email produces the same not-found response as an unknown number.');
  await at(260);
  await el('lookup-submit').click();await expect(el('order-number')).toHaveText(number);
  await caption('Historical receipt','This is a new API read, not the original submit response. Each line contains its name, quantity and unit price at purchase.');
  await at(280);
  await caption('POC boundary','Real semantic retrieval, independent apps, atomic checkout and durable lookup. Customer verification, payments, shipping and production recovery are outside this demo.');
  await at(300);
  await context.close(); await rename(await video.path(),`${out}/shopstream.webm`);
  console.log('Recorded demo/shopstream.webm');
} finally { await browser.close(); }
