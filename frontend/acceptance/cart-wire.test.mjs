// Test-only consumer harness, never bundled into either application.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import * as discover from '../discovery-app/src/cart.ts';
import * as checkout from '../checkout-app/src/cart.ts';
const key='shopstream.cart.v1';
test('both deployed readers accept v1 extensions; both writers project the same wire format',()=>{
  const entries=new Map();
  globalThis.sessionStorage={
    getItem:k=>entries.get(k)??null,setItem:(k,v)=>entries.set(k,String(v)),removeItem:k=>entries.delete(k)
  };
  const line={productId:'PRD-005',quantity:1};
  entries.set(key,JSON.stringify({version:1,nextMinor:true,lines:[{...line,oldPrice:0},line]}));
  assert.deepEqual(discover.readCart(),checkout.readCart());
  discover.addOne(line.productId,5);
  assert.deepEqual(checkout.readCart(),[{...line,quantity:3}]);
  checkout.writeCart([line]);
  assert.deepEqual(discover.readCart(),[line]);
  assert.deepEqual(JSON.parse(entries.get(key)),{version:1,lines:[line]});
  for(const lines of [[{...line,quantity:2147483647},line],[{...line,productId:'bad/id'}]]) {
    const raw=JSON.stringify({version:1,lines});entries.set(key,raw);
    for(const read of [discover.readCart,checkout.readCart]) assert.throws(read);
    assert.equal(entries.get(key),raw);
  }
});
