/* Visual layout revision over the editable v2 components. No real operations. */
(() => {
const $ = (s,p=document)=>p.querySelector(s), $$ = (s,p=document)=>[...p.querySelectorAll(s)];
const baseShow=window.loglensDesign.show;
const pages=['capture','local','remote','throttle','api','connect','exceptions','scenarios','breakpoints','compare','batch','websocket'];
const descriptions={
 capture:['网络会话','筛选请求，查看请求与响应，再复用到接口或规则。','筛选请求 / 阅读交互 / 联动调试'],
 local:['本地映射','按规则选择、匹配配置和替换预览分区，应用前先核对范围。','选择规则 / 配置替换 / 核对后应用'],
 remote:['远程映射','突出转发目标、查询参数和跨域凭据策略。','选择规则 / 配置转发 / 核对后应用'],
 throttle:['弱网模拟','左侧配置网络条件，右侧确认带宽和生效范围。','选择条件 / 限定范围 / 确认后应用'],
 api:['接口请求','顶部发送，左侧配置，右侧阅读响应。','配置请求 / 发送接口 / 阅读响应'],
 connect:['代理连接与证书','电脑监听、手机操作和接入检查分别展示。','配置监听 / 连接与证书 / 检查请求'],
 exceptions:['异常中心','先看异常分类，再阅读样本与来源。','观察概况 / 选择异常 / 阅读样本'],
 scenarios:['故障场景','选择故障方式，限定范围后查看触发示意。','选择场景 / 限定范围 / 确认后应用'],
 breakpoints:['请求与响应断点','规则、等待队列和编辑器分开，放行动作固定到底部。','启用规则 / 选择等待项 / 编辑并放行'],
 compare:['接口结果对比','左侧选择两份结果，右侧阅读字段和正文差异。','选择结果 / 设定忽略项 / 阅读差异'],
 batch:['批量接口回归','左侧配置执行顺序与断言，右侧定位失败项。','选择顺序 / 配置断言 / 检查结果'],
 websocket:['WebSocket 调试','连接配置收进侧栏，帧记录与消息编辑同时可见。','建立连接 / 查看消息帧 / 编辑与发送']
};
const help={
 capture:['上方筛选与代理入口，左侧请求列表，右侧交互详情。','先让流量经过 LogLens 代理，再筛选并选择记录。可把请求发送到接口页或用它建立规则。','HTTP/HTTPS 的可见范围取决于实际连接与证书信任；图中均为虚构记录。'],
 local:['左侧规则列表，中间配置，右侧匹配及替换预览。','选规则 → 填完整 URL、方法、客户端与本地文件 → 测试 URL 匹配 → 保存并应用。','同类型规则首个命中。匹配预览不发送请求；导出规则不包含本地响应文件。'],
 remote:['沿用本地映射布局，突出目标 URL 和凭据策略。','选规则 → 填匹配地址及目标 → 核对查询参数、客户端范围 → 保存并应用。','跨域默认移除 Authorization / Cookie；尾部 * 可保留匹配后缀。'],
 throttle:['参数与范围在左，条件说明和示意在右。','选预设 → 配置上下行带宽、延迟与抖动 → 限定客户端和地址 → 应用；结束后恢复正常。','0 kbps 为不限速；不是系统级 TCP 丢包或 MTU 模拟。中断与超时使用故障场景。'],
 api:['方法、地址与发送在顶部；请求与响应左右排列。','填 URL、方法、参数、头与正文 → 按需填写鉴权和变量 → 发送并查看响应。','请求从本机 Windows 发出；mTLS 使用直连。演示按钮不会发送真实请求。'],
 connect:['电脑配置在左；右侧是分平台步骤和接入检查。','配监听端口与允许客户端 → 手机设置 Wi-Fi 代理 → 安装并信任公开 CA → 验证 HTTP 和 HTTPS。','网络与系统日志是独立连接；证书固定的 App 需单独验证。'],
 exceptions:['顶部概况，左侧异常列表，右侧样本详情。','设慢请求阈值 → 分析或自动刷新 → 选择异常 → 看样本、定位来源并导出。','聚合不等于自动根因诊断；保留故障模拟的来源标记。'],
 scenarios:['故障预设和参数在左，影响范围与触发示意在右。','选场景 → 填 URL、客户端和频率 → 核对正文及参数 → 启用并应用。','会主动影响命中请求；重启后默认关闭，恢复不会撤回已发出的响应。'],
 breakpoints:['上方规则，左侧等待队列，右侧编辑和底部放行按钮。','启用限定范围的断点 → 选等待项 → 修改该阶段允许的字段 → 修改或原样放行，也可拒绝。','超时原样放行；请求方法保持原样，正文大于 1MiB 跳过编辑。'],
 compare:['对比配置固定在左，字段差异与两份正文预览在右。','选择基准和对比结果 → 填忽略 JSON 路径 → 开始对比 → 阅读并导出差异。','不重新发请求；较大正文按最多 64KiB 预览比较，数组按索引比较。'],
 batch:['顺序、变量和断言在左；运行结果和断言详情在右。','从集合勾选请求 → 配置顺序、轮数和断言 → 运行 → 点击失败行定位原因。','按列表顺序执行，支持失败即停止；变量用于本次运行，不自动保存凭据。'],
 websocket:['连接配置在左，右侧并列帧记录、帧详情，下方发送消息。','填 ws/wss 地址、连接头与子协议 → 连接 → 发送文本或 Base64 二进制 → 查看帧及来源。','区分本机客户端和代理观察。帧缓存最多 512 条；演示不会建立真实连接。']
};
const create=(cls,html='')=>{const e=document.createElement('div');e.className=cls;e.innerHTML=html;return e;};
const demoButton=(name,primary=false)=>`<button class="${primary?'primary':''}" data-demo="${name}">${name}</button>`;
const field=(label,value='')=>`<div class="field"><label>${label}</label><input value="${value}"></div>`;
function fold(title,content){return `<details><summary>${title}</summary><div class="stack gap12">${content}</div></details>`;}
function addScopePanel(remote){const p=document.createElement('section');p.className='panel column scope-preview';p.innerHTML=`<div class="panel-title">${remote?'转发目标与策略':'替换内容预览'}</div><div class="panel-body grow scroll stack"><span class="tag ok">URL 示例命中</span><div class="route-block"><small>原始请求</small><code>https://api.example.test/v1/config?lang=zh</code><b>↓</b><small>${remote?'转发目标':'本地响应'}</small><code>${remote?'https://qa.example.test/v1/config?lang=zh':'D:\\test-data\\config-demo.json'}</code></div><dl class="detail-kv"><dt>客户端</dt><dd>192.0.2.42</dd><dt>${remote?'查询参数':'返回状态'}</dt><dd>${remote?'保留 lang=zh':'200 · application/json'}</dd><dt>${remote?'跨域凭据':'文件缺失'}</dt><dd>${remote?'默认移除':'回源并标记'}</dd></dl><div class="notice">预览只检查 URL 模式。方法、客户端及实际执行结果仍需核对真实请求。</div>${demoButton('测试 URL 匹配')}</div>`;return p;}
function redesign(view){
 $('#toast').style.display='none';if(document.activeElement instanceof HTMLElement)document.activeElement.blur();
 const page=$('#page'),root=page.firstElementChild;root.classList.add('v3-stage');
 const steps=create('v3-ribbon',descriptions[view][2].split(' / ').map((s,i)=>`<span><em>${i+1}</em>${s}</span>`).join('')+'<small>布局设计 · 不执行真实操作</small>');
 page.prepend(steps);page.classList.add('v3-page');
 $('#page-title').textContent=descriptions[view][0];$('#page-caption').textContent=descriptions[view][1];
 $('#status-left').textContent='设计预览 · 全部为虚构数据';$('#status-right').textContent='不连接设备 · 不发送请求 · 不改变客户端';
 $$('[data-view="logs"]').forEach(e=>{delete e.dataset.view;e.dataset.demo='实时日志与会话本轮保持现有布局';e.hidden=false;});
 $$('[data-view="analytics"]').forEach(e=>{e.hidden=true;});
 if(view==='local'||view==='remote'){
  root.classList.add('v3-map');const editor=root.children[1];editor.classList.add('map-editor');
  root.append(addScopePanel(view==='remote'));
  const body=$('.panel-body',editor);if(body)body.classList.add('stack');
  const buttons=$('.action-foot',editor);if(buttons)buttons.classList.add('pinned');
  const heading=$('.panel-title',editor);if(heading)heading.insertAdjacentHTML('beforeend','<button class="narrow-detail" data-supplement="mapping">目标预览</button>');
 }
 if(view==='throttle'||view==='scenarios'){
  const pair=$('.two-pane',root);if(pair){pair.classList.add('v3-config');
   const presets=$('.presets',root),config=$('.panel-body',pair.children[0]);
   if(presets&&config){config.prepend(presets);presets.classList.add('compact-presets');}
   pair.children[0].classList.add('v3-config-card');
  }
  if(view==='throttle'){
   $$('label',root).forEach(l=>{if(l.textContent.includes('下载')||l.textContent.includes('上传'))l.title='单位 kbps，0 表示不限速';});
   const last=$('.two-pane>section:last-child .panel-body',root);if(last)last.insertAdjacentHTML('beforeend','<div class="notice">仅影响经过代理且命中范围的 HTTP / HTTPS 流量。不模拟系统级 TCP 丢包或 MTU。</div>');
  }
 }
 if(view==='compare'){
  const config=root.firstElementChild;root.classList.add('v3-compare');const rest=create('column grow gap16');
  [...root.children].filter(e=>e!==config).forEach(e=>rest.append(e));root.append(rest);config.classList.add('compare-settings','column');
  const grid=$('.grid2',config);if(grid)grid.classList.add('one-column');const controls=$('.row',config);
  if(controls){controls.style.flexWrap='wrap';controls.classList.add('compare-controls');}
  config.insertAdjacentHTML('beforeend','<div class="panel-body help-line">选择两份已有响应进行对比，不重新发请求。正文按最多 64KiB 预览比较。</div>');
  $('.grid2',rest)?.classList.add('diff-body');
 }
 if(view==='websocket'){
  const config=document.createElement('section');config.className='panel column ws-config';config.innerHTML='<div class="panel-title">连接配置</div><div class="panel-body grow scroll stack"></div>';
  const configBody=$('.panel-body',config),connection=root.children[0],status=root.children[1],frames=root.children[2],composer=root.children[3];
  configBody.append(connection);const proxy=$('label.check',status);if(proxy)configBody.append(proxy);
  configBody.insertAdjacentHTML('beforeend',`<div class="field"><label>连接头 · 每行 名称: 值</label><textarea rows="3">X-Debug-Client: LogLens</textarea></div>${field('子协议 · 逗号分隔','demo.v1')}${fold('自定义 CA',field('CA 文件（可选）'))}<div class="notice">控制帧和文本 / 二进制消息统一记录。本机客户端与代理观察来源分开标识。</div>`);
  const right=create('column grow gap16');right.append(status,frames,composer);root.replaceChildren(config,right);root.classList.add('v3-ws');
  connection.classList.add('ws-connection');connection.style.flexWrap='wrap';frames.classList.add('ws-frame-grid');composer.classList.add('ws-composer');
  $('.panel-title',frames.children[0]).insertAdjacentHTML('beforeend','<button class="narrow-detail" data-supplement="frame">查看帧详情</button>');
 }
 if(view==='api'){
  root.classList.add('v3-api');const request=$('[data-tabpane="request"][data-index="5"]',root);
  if(request)request.insertAdjacentHTML('beforeend',fold('自定义 CA / mTLS',field('自定义 CA 文件')+field('客户端证书')+field('客户端私钥')+field('私钥密码')+'<div class="help-line">mTLS 使用直连；不将客户端私钥交给 HTTPS 解密代理。</div>'));
  const bodyTab=$('[data-tab="request"][data-index="0"]',root);if(bodyTab)bodyTab.click();
 }
 if(view==='connect'){
  root.classList.add('v3-connect');const left=root.children[0],right=root.children[1],leftBody=$('.panel-body',left),table=$('table',left);
  const rightColumn=create('column grow gap16');right.replaceWith(rightColumn);rightColumn.append(right);
  if(table){const review=document.createElement('section');review.className='panel column connection-checks';review.innerHTML='<div class="panel-title">接入检查</div>';review.append(table.closest('.table-wrap'));const row=create('panel-body row',demoButton('检查手机接入')+demoButton('查看网络会话'));review.append(row);rightColumn.append(review);}
  if(leftBody){const sub=$('.subheading',leftBody);if(sub)sub.remove();$$('.row',leftBody).filter(e=>e.textContent.includes('检查手机接入')).forEach(e=>e.remove());
   leftBody.insertAdjacentHTML('beforeend',`<div class="address-grid"><div><small>电脑地址 · 示例</small><code>192.0.2.10</code></div><div><small>端口</small><code>8899</code></div></div>${fold('上游 CA 配置',field('上游自定义 CA 文件（可选）'))}`);
   $$('input',leftBody).forEach(e=>{if(e.value==='8888')e.value='8899';});
   const actions=$$('.row',leftBody).find(e=>e.textContent.includes('停止代理'));
   if(actions){const foot=create('action-foot');$$('button',actions).forEach(b=>foot.append(b));left.append(foot);}
  }
  $$('p',right).forEach(e=>e.innerHTML=e.innerHTML.replaceAll('8888','8899'));
 }
 if(view==='breakpoints'){
  root.classList.add('v3-breakpoints');const config=$('.panel-body',root.firstElementChild);
  if(config)config.insertAdjacentHTML('beforeend',fold('限定客户端',field('客户端 IP · * 为全部','192.0.2.42')));
 }
 if(view==='batch'){
  root.classList.add('v3-batch');const config=$('.action-foot',root.firstElementChild);if(config)config.insertAdjacentHTML('afterbegin',demoButton('取消运行'));
  const metric=$('.metric-line',root);if(metric)metric.insertAdjacentHTML('beforeend','<span class="tag neutral">点击结果可定位断言</span>');
 }
 if(view==='capture'){
  root.classList.add('v3-capture');const pair=$('.two-pane',root);if(pair)pair.classList.add('v3-reading');
  const pause=$$('[data-demo]',root).find(b=>b.dataset.demo.includes('暂停抓取'));if(pause){pause.textContent='停止代理';pause.dataset.demo='停止代理';pause.insertAdjacentHTML('afterend',demoButton('清空记录'));}
 }
 if(view==='exceptions'){root.classList.add('v3-exceptions');$('.two-pane',root)?.classList.add('v3-reading');}
 $$('[data-select-row]',root).forEach(r=>{r.title='设计预览：选中此示例记录；详情内容为演示样本';});
}
function show(view){if(!pages.includes(view))view='capture';baseShow(view);redesign(view);}
function showHelp(){const v=window.loglensDesign.current(),[where,how,boundary]=help[v];$('#help-title').textContent=descriptions[v][0]+' · 布局与使用';$('#help-content').innerHTML=`<div class="notice">设计稿演示；客户端尚未应用本次布局。</div><h3>功能放在哪里</h3><p>${where}</p><h3>怎么使用</h3><p>${how}</p><h3>功能边界</h3><p>${boundary}</p>`;$('#help-dialog').showModal();}
document.addEventListener('click',e=>{const nav=e.target.closest('[data-view]');if(nav){e.preventDefault();e.stopImmediatePropagation();show(nav.dataset.view);}else if(e.target.closest('#help-open')){showHelp();}else if(e.target.closest('[data-close-help]')){$('#help-dialog').close();}else if(e.target.closest('[data-supplement]')){const kind=e.target.closest('[data-supplement]').dataset.supplement;$('#help-title').textContent=kind==='frame'?'选中帧详情 · 窄屏展开':'映射目标与匹配预览';$('#help-content').innerHTML=kind==='frame'?$('.ws-frame-grid>section:last-child .panel-body').outerHTML:$('.scope-preview .panel-body').outerHTML;$('#help-dialog').showModal();}},true);
window.loglensDesign.show=show;window.loglensDesign.pages=pages;
const done=document.createElement('button');done.className='side-item done';done.innerHTML='<span>⌕</span><span>埋点校验</span><small>已完成</small>';done.dataset.demo='埋点校验已完成，本轮不重复设计';$('#tool-nav').append(done);
show(location.hash.slice(1));
})();
