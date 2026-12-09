import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {base, ready, quality} from './quality.mjs';
import {setTimeout as delay} from 'node:timers/promises';
const cwd=fileURLToPath(new URL('../..',import.meta.url));
const start=performance.now();
execFileSync('docker',['compose','up','-d','--build'],{cwd,stdio:'inherit'});
await ready(360000);
for(const [path,prefix] of [['/','discovery'],['/cart','checkout'],['/orders/lookup','checkout'],['/products/PRD-001','discovery']]){
  const end=Date.now()+60000;
  for(;;) {
    try {
      const res=await fetch(base+path,{signal:AbortSignal.timeout(6000)}),html=await res.text();
      if(!res.ok||!html.includes('id="root"'))throw Error(`Missing route ${path}`);
      const asset=html.match(/<script[^>]+src="([^"]+)"/)?.[1];
      if(!asset?.startsWith(`/${prefix}-assets/`))throw Error(`Wrong app for ${path}`);
      const bundle=await fetch(new URL(asset,base),{signal:AbortSignal.timeout(6000)});
      if(!bundle.ok||!bundle.headers.get('content-type')?.includes('javascript'))throw Error(`Missing app bundle: ${path}`);
      await bundle.arrayBuffer();
      break;
    } catch(e) { if(Date.now()>end)throw e;await delay(1000); }
  }
}
await quality();
const seconds=Math.round((performance.now()-start)/1000);
console.log(`Compose start to both route bundles and passing real-model evaluation: ${seconds}s (target <300s: ${seconds<300?'MET':'MISSED'}).`);
