// Render only local designs. HTTP(S) is blocked and unexpected requests fail validation.
const fs=require('fs'),path=require('path'),{pathToFileURL}=require('url');
const {chromium}=require('C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const views=[['capture','01-network'],['local','02-map-local'],['remote','03-map-remote'],['throttle','04-throttling'],['api','05-api'],['connect','06-connection'],['exceptions','07-exceptions'],['scenarios','08-scenarios'],['breakpoints','09-breakpoints'],['compare','10-comparison'],['batch','11-batch'],['websocket','12-websocket']];
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'});
 const page=await browser.newPage({viewport:{width:1920,height:1080},deviceScaleFactor:1});let network=0;const errors=[],checks=[];
 page.on('pageerror',e=>errors.push(e.message));await page.route(/^https?:/,r=>{network++;r.abort();});
 await page.goto(pathToFileURL(path.join(__dirname,'index.html')).href);await page.waitForFunction(()=>window.loglensDesign?.pages.length===12);
 for(const [view,name] of views){
  await page.evaluate(v=>window.loglensDesign.show(v),view);await page.screenshot({path:path.join(__dirname,name+'.png')});
  const bounds=await page.evaluate(()=>{let p=document.getElementById('page').getBoundingClientRect(),s=document.querySelector('.v3-stage').getBoundingClientRect(),footer=document.querySelector('.statusbar').getBoundingClientRect();return {width:document.documentElement.scrollWidth,height:document.documentElement.scrollHeight,title:document.getElementById('page-title').textContent,contentBottom:s.bottom,pageBottom:p.bottom,statusTop:footer.top};});
  if(bounds.width>1920||bounds.height>1080||bounds.contentBottom>bounds.statusTop+1)throw Error(view+' overflows '+JSON.stringify(bounds));
  checks.push({view,...bounds});
  await page.locator('#help-open').click();if(!(await page.locator('#help-content').textContent()).includes('怎么使用'))throw Error('help unavailable: '+view);await page.keyboard.press('Escape');
 }
 await page.evaluate(()=>window.loglensDesign.show('capture'));await page.locator('#flow-filter').fill('503');if(await page.locator('#flow-table tbody tr:visible').count()!==1)throw Error('filter preview');
 await page.locator('[data-view="api"]').last().click();await page.locator('[data-tab="request"][data-index="3"]').click();if(!await page.locator('[data-tabpane="request"][data-index="3"]').isVisible())throw Error('auth tab');
 await page.locator('[data-tab="request"][data-index="5"]').click();await page.locator('summary').click();if(!await page.locator('input').filter({hasNot:page.locator('[hidden]')}).count())throw Error('advanced settings');
 await page.locator('[data-demo="发送请求"]').click();if(!(await page.locator('#toast').textContent()).includes('未执行真实操作'))throw Error('mock disclosure');
 await page.setViewportSize({width:1366,height:900});
 for(const [view,name]of views){await page.evaluate(v=>window.loglensDesign.show(v),view);const width=await page.evaluate(()=>document.documentElement.scrollWidth);if(width>1366)throw Error(view+' narrow width '+width);await page.screenshot({path:path.join(__dirname,'compact-'+name+'.png')});}
 await page.evaluate(()=>window.loglensDesign.show('websocket'));await page.locator('[data-supplement="frame"]').click();if(!(await page.locator('#help-content').textContent()).includes('demo_ws_01'))throw Error('narrow frame detail missing');await page.keyboard.press('Escape');
 await page.evaluate(()=>window.loglensDesign.show('local'));await page.locator('[data-supplement="mapping"]').click();if(!(await page.locator('#help-content').textContent()).includes('config-demo.json'))throw Error('narrow mapping preview missing');await page.keyboard.press('Escape');
 await page.evaluate(()=>window.loglensDesign.show('local'));await page.locator('#help-open').click();await page.screenshot({path:path.join(__dirname,'13-help-popup.png')});
 if(errors.length||network)throw Error(JSON.stringify({errors,network}));
 fs.writeFileSync(path.join(__dirname,'VALIDATION.json'),JSON.stringify({scope:'Offline design only; not an installed client. Synthetic data only.',screens:checks,viewports:[[1920,1080],[1366,900]],networkRequests:network,javaScriptErrors:errors,interactions:['12 page navigation','12 tool help dialogs','filter request list','request/auth/advanced tabs','mock action disclosure','Escape close','narrow frame detail dialog','narrow mapping target preview']},null,2));
 await browser.close();console.log('PASS 12 design pages, 1920x1080 + 1366x900, help/navigation/tabs/filter; no network calls.');
})().catch(e=>{console.error(e);process.exit(1);});
