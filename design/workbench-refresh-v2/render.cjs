// Local design only. No device, API or network requests are allowed.
const fs=require('fs'),path=require('path'),{pathToFileURL}=require('url');
const {chromium}=require('C:/Users/Administrator/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const views=[['logs','01-logs'],['capture','02-network'],['local','03-map-local'],['remote','04-map-remote'],['throttle','05-throttling'],['api','06-api'],['connect','07-connection'],['exceptions','08-exceptions'],['analytics','09-analytics'],['scenarios','10-scenarios'],['breakpoints','11-breakpoints'],['compare','12-comparison'],['batch','13-batch'],['websocket','14-websocket']];
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe'});
 const page=await browser.newPage({viewport:{width:1920,height:1080},deviceScaleFactor:1});let network=0;const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route(/^https?:/,r=>{network++;r.abort();});await page.goto(pathToFileURL(path.join(__dirname,'index.html')).href);await page.waitForFunction(()=>window.loglensDesign);
 const checks=[];
 for(const [view,name]of views){
  await page.evaluate(v=>window.loglensDesign.show(v),view);await page.screenshot({path:path.join(__dirname,name+'.png')});
  const dimensions=await page.evaluate(()=>({width:document.documentElement.scrollWidth,height:document.documentElement.scrollHeight,title:document.getElementById('page-title').textContent,pageBottom:document.getElementById('page').getBoundingClientRect().bottom,statusTop:document.querySelector('.statusbar').getBoundingClientRect().top}));
  if(dimensions.width>1920||dimensions.height>1080||dimensions.pageBottom>dimensions.statusTop+1)throw Error(view+' overflows desktop '+JSON.stringify(dimensions));
  checks.push({view,...dimensions});
 }
 await page.evaluate(()=>window.loglensDesign.show('logs'));await page.locator('#log-filter').fill('AD_M_CLICK');if(await page.locator('#log-table tbody tr:visible').count()!==1)throw Error('log filter preview does not work');await page.locator('#log-filter').fill('');await page.locator('[data-log="16"]').click();if(!(await page.locator('#log-detail').textContent()).includes('AD_M_CLICK'))throw Error('selected full log detail missing');
 await page.locator('[data-view="api"]').last().click();await page.locator('[data-tab="request"][data-index="3"]').click();if(!await page.locator('[data-tabpane="request"][data-index="3"]').isVisible())throw Error('auth tab missing');await page.locator('[data-demo="发送请求"]').click();if(!(await page.locator('#toast').textContent()).includes('未执行真实操作'))throw Error('mock execution disclosure missing');
 await page.locator('[data-view="analytics"]').last().click();await page.locator('summary').nth(1).click();if(!await page.locator('input[value="event_id"]').isVisible())throw Error('advanced JSON fields inaccessible');
 await page.setViewportSize({width:1366,height:900});for(const [view]of views){await page.evaluate(v=>window.loglensDesign.show(v),view);let w=await page.evaluate(()=>document.documentElement.scrollWidth);if(w>1366)throw Error(view+' overflows narrow desktop '+w);}
 await page.screenshot({path:path.join(__dirname,'15-compact-websocket.png')});
 if(errors.length||network)throw Error(JSON.stringify({errors,network}));fs.writeFileSync(path.join(__dirname,'VALIDATION.json'),JSON.stringify({scope:'Editable design prototype only. Not the installed client; no real logs or device/network operations.',screens:checks,viewports:[[1920,1080],[1366,900]],networkRequests:network,javaScriptErrors:errors,interactions:['14 page navigation','local log filtering','selected log details','request/auth tabs','mock-only action disclosure','advanced JSON field expansion']},null,2));await browser.close();console.log('PASS: 14 full-HD design pages, desktop bounds, navigation/filter/details/tabs; zero network requests.');
})().catch(e=>{console.error(e);process.exit(1);});
