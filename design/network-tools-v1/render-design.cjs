// Renders only the local design proposal. It blocks all browser network requests.
const fs=require('fs');
const path=require('path');
const modules=process.env.LOGLENS_NODE_MODULES||'C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules';
const {chromium}=require(path.join(modules,'playwright'));
const folder=__dirname;
const fragment=fs.readFileSync(path.join(folder,'loglens-network-lab.html'),'utf8');
const iconScript=fs.readFileSync(path.join(modules,'lucide/dist/umd/lucide.js'),'utf8');
const shots=[['capture','01-network-workspace'],['local','02-map-local'],['remote','03-map-remote'],['throttle','04-throttling'],['api','05-api-client'],['connect','06-connection-guide'],['logs','07-log-correlation']];
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.LOGLENS_CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe'});
 const page=await browser.newPage({viewport:{width:1920,height:1080},deviceScaleFactor:1});
 const errors=[];page.on('pageerror',e=>errors.push(e.message));let attemptedNetwork=0;
 await page.route('**/*',route=>{attemptedNetwork++;route.abort();});
 await page.setContent('<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>body{margin:0;background:#fff}button{cursor:pointer}</style></head><body>'+fragment+'</body></html>',{waitUntil:'domcontentloaded'});
 await page.addScriptTag({content:iconScript});await page.evaluate(()=>lucide.createIcons({attrs:{width:17,height:17}}));
 const checks=[];
 for(const [view,file] of shots){
  await page.evaluate(name=>document.getElementById('loglens-network-lab').dispatchEvent(new CustomEvent('loglens-design-page',{detail:name})),view);
  await page.screenshot({path:path.join(folder,file+'.png'),fullPage:true});
  const geometry=await page.evaluate(()=>({width:document.documentElement.scrollWidth,height:document.documentElement.scrollHeight}));
  if(geometry.width>1920)throw new Error(view+' overflows desktop width: '+geometry.width);
  checks.push({view,...geometry});
 }
 const show=async name=>page.evaluate(n=>document.getElementById('loglens-network-lab').dispatchEvent(new CustomEvent('loglens-design-page',{detail:n})),name);
 await show('local');await page.locator('#ll-local-test').click();if(!(await page.locator('#ll-local-test-result').textContent()).includes('命中此规则'))throw new Error('local rule demo failed');
 await page.locator('#ll-local-test-url').fill('https://different.example.com/other');await page.locator('#ll-local-test').click();if(!(await page.locator('#ll-local-test-result').textContent()).includes('未命中'))throw new Error('local rule mismatch failed');
 await show('remote');await page.locator('#ll-remote-to').fill('qa.example.com');await page.locator('#ll-remote-test').click();if(!(await page.locator('#ll-remote-result').textContent()).includes('qa.example.com'))throw new Error('remote preview failed');
 await show('throttle');await page.locator('[data-profile="latency"]').click();if(!(await page.locator('#ll-speed-result').textContent()).includes('3.2'))throw new Error('weak network estimate failed');
 await show('api');await page.locator('#ll-api-send').click();if(!(await page.locator('#ll-api-response-meta').textContent()).includes('未真实发送'))throw new Error('API demonstration failed');
 await page.locator('[data-api-tab="auth"]').click();if(!(await page.locator('#ll-api-kv-pane').textContent()).includes('Token'))throw new Error('auth tab failed');
 await show('connect');await page.locator('#ll-platform').selectOption('android');if(!(await page.locator('#ll-connect-steps').textContent()).includes('Android'))throw new Error('platform guide failed');
 await show('capture');await page.locator('#ll-flow-filter').fill('/v1/config');if(await page.locator('#ll-flows tr').count()!==1)throw new Error('flow filter failed');await page.locator('#ll-flow-clear').click();
 await page.locator('#ll-flows tr').nth(1).click();if(!(await page.locator('#ll-detail-meta').textContent()).includes('demo_profile_043'))throw new Error('flow detail selection failed');if(!(await page.locator('#ll-no-correlation').textContent()).includes('暂无'))throw new Error('missing correlation state failed');
 for(const width of [1024,736,390,320]){
  await page.setViewportSize({width,height:1080});
  for(const [view] of shots){
   await show(view);await page.evaluate(()=>scrollTo(0,0));
   const geometry=await page.evaluate(()=>({viewport:innerWidth,width:document.documentElement.scrollWidth}));
   if(geometry.width>width+1){
    const offending=await page.evaluate(()=>Array.from(document.querySelectorAll('#loglens-network-lab *')).filter(e=>e.scrollWidth>e.clientWidth+1&&e.getBoundingClientRect().width>0).map(e=>({tag:e.tagName,id:e.id,cls:typeof e.className==='string'?e.className:'svg',right:e.getBoundingClientRect().right,sw:e.scrollWidth,cw:e.clientWidth})).slice(-12));
    throw new Error(view+' overflows '+width+'px: '+geometry.width+' '+JSON.stringify(offending));
   }
  }
 }
 await page.setViewportSize({width:1024,height:1080});await show('capture');await page.screenshot({path:path.join(folder,'08-compact-preview.png'),fullPage:true});
 if(errors.length)throw new Error(errors.join('\n'));if(attemptedNetwork!==0)throw new Error('unexpected browser network request: '+attemptedNetwork);
 fs.writeFileSync(path.join(folder,'VALIDATION.json'),JSON.stringify({scope:'Design mockup only; no production implementation or device changes',screens:checks,browserJavaScriptErrors:errors,networkRequests:attemptedNetwork,checkedWidths:[1920,1024,736,390,320],interactions:['workspace navigation','request selection and domain/path filter','local-match hit/miss','remote destination preview','bandwidth/latency estimate','mock-only API send','authentication tab','iOS/Android connection instructions','missing request/log correlation']},null,2));
 await browser.close();console.log('PASS design rendering, navigation and mock interactions; zero network calls.');
})().catch(e=>{console.error(e);process.exit(1);});
