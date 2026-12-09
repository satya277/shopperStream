import {test, expect} from '@playwright/test';
import Ajv from 'ajv';
import {parse} from 'yaml';
import {readFileSync} from 'node:fs';

// Check what both apps actually receive via the edge against the released provider schemas.
// Resolve only document-local OpenAPI refs; no network schema fetches.
const validators={};
for (const provider of ['commerce','discovery']) {
  const doc=parse(readFileSync(new URL(`../../../backend/${provider}-service/openapi.yaml`,import.meta.url),'utf8'));
  const ajv=new Ajv({strict:false,validateFormats:false,multipleOfPrecision:8});
  const root=`https://shopstream.invalid/${provider}`;
  ajv.addSchema({$id:root,components:doc.components});
  validators[provider]=(path,method,status)=>{
    const responses=doc.paths[path][method].responses;
    let response=responses[String(status)]||responses.default;
    if(response.$ref) response=doc.components.responses[response.$ref.split('/').pop()];
    const schema=JSON.parse(JSON.stringify(response.content['application/json'].schema),(k,v)=>k==='$ref'?`${root}${v}`:v);
    return ajv.compile(schema);
  };
}
test('consumer requests and responses match provider-owned HTTP contracts', async({request})=>{
  async function check(provider,path,method,url,status,opts={}){
    const response=await request[method]('/api'+url,opts);
    expect(response.status(),url).toBe(status);
    const body=await response.json(), schema=validators[provider](path,method,status);
    expect(schema(body),JSON.stringify(schema.errors)).toBe(true);
    return body;
  }
  await check('commerce','/products','get','/products?page=0&size=2',200);
  await check('commerce','/products/{id}','get','/products/PRD-001',200);
  await check('commerce','/products/{id}','get','/products/PRD-015',200);
  await check('commerce','/products/{id}','get','/products/PRD-019',200);
  await check('commerce','/products/{id}','get','/products/PRD-023',200);
  await check('discovery','/products/{id}/related','get','/products/PRD-005/related',200);
  await check('discovery','/search/semantic','post','/search/semantic',200,{data:{query:'coffee',limit:3}});
  await check('discovery','/search/semantic','post','/search/semantic',400,{data:{query:''}});
  const buyer=`contract-${crypto.randomUUID()}@example.test`;
  const opts={data:{customerEmail:buyer,lines:[{productId:'PRD-002',quantity:1}]},headers:{'Idempotency-Key':crypto.randomUUID()}};
  const order=await check('commerce','/orders','post','/orders',201,opts);
  await check('commerce','/orders','post','/orders',200,opts);
  await check('commerce','/orders','get',`/orders?customerEmail=${buyer}`,200);
  await check('commerce','/orders/{orderNumber}','get',`/orders/${order.orderNumber}?customerEmail=${buyer}`,200);
});
