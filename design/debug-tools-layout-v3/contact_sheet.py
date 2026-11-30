"""Create a contact sheet and browser review gallery from the synthetic design pages."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import html

folder=Path(__file__).resolve().parent
pages=[('capture','01-network','网络会话','请求列表 + 交互详情'),('local','02-map-local','本地映射','规则 + 编辑 + 替换预览'),('remote','03-map-remote','远程映射','匹配范围 + 目标与凭据策略'),('throttle','04-throttling','弱网模拟','条件与范围 + 参数示意'),('api','05-api','接口请求','顶部发送 + 请求与响应'),('connect','06-connection','代理连接与证书','电脑监听 + 手机指引 + 接入检查'),('exceptions','07-exceptions','异常中心','分类聚合 + 样本与来源'),('scenarios','08-scenarios','故障场景','场景与参数 + 影响预览'),('breakpoints','09-breakpoints','请求与响应断点','规则 + 等待队列 + 编辑放行'),('compare','10-comparison','接口结果对比','选择结果 + 字段与正文差异'),('batch','11-batch','批量接口回归','顺序与断言 + 运行结果'),('websocket','12-websocket','WebSocket 调试','连接侧栏 + 帧详情 + 消息编辑')]
canvas=Image.new('RGB',(2520,2240),'#f1f5fb');draw=ImageDraw.Draw(canvas)
font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',23);small=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',17);title=ImageFont.truetype('C:/Windows/Fonts/msyhbd.ttc',36)
draw.text((34,24),'日志镜 · LogLens   调试工具布局设计 v3',font=title,fill='#172b49')
draw.text((36,78),'12 个页面 · 延续埋点校验页浅色风格 · 仅设计，尚未应用到客户端',font=font,fill='#6d7e98')
cards=[]
for i,(key,file,name,summary) in enumerate(pages):
    x=30+(i%3)*830;y=130+(i//3)*520
    with Image.open(folder/(file+'.png')) as im:
        canvas.paste(im.resize((800,450),Image.Resampling.LANCZOS),(x,y))
    draw.rounded_rectangle((x,y,x+800,y+450),radius=4,outline='#dce4f1',width=2)
    draw.text((x+2,y+460),f'{i+1:02d}  {name}',font=font,fill='#203b63')
    draw.text((x+2,y+495),summary,font=small,fill='#7788a0')
    cards.append(f'<article><a href="index.html#{key}"><img src="{file}.png" alt="{html.escape(name)}"></a><h2>{i+1:02d} {name}</h2><p>{summary}</p><a href="index.html#{key}">打开可点击预览</a><a href="{file}.png">查看高清图</a></article>')
canvas.save(folder/'00-overview.png')
gallery='''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><title>LogLens 调试工具设计 v3</title><style>
*{box-sizing:border-box}body{font:14px "Microsoft YaHei UI",sans-serif;color:#20314b;background:#f5f8fc;margin:0;padding:36px}header{max-width:1500px;margin:0 auto 30px}h1{font-size:28px;margin:0 0 12px}header p{color:#73849b;line-height:1.8}.grid{max-width:1500px;margin:auto;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:24px}article{background:white;border:1px solid #e0e7f1;border-radius:10px;padding:14px;overflow:hidden}img{width:100%;border:1px solid #e7ecf4}h2{font-size:17px;margin:14px 0 6px}p{color:#73849b}a{color:#2463eb;text-decoration:none;margin-right:18px}@media(max-width:1100px){.grid{grid-template-columns:repeat(2,minmax(0,1fr))}}</style><header><h1>LogLens · 调试工具布局设计 v3</h1><p>共 12 个页面。点击缩略图进入可点击预览，也可逐页查看 1920×1080 高清图。<br>全部设备、域名、请求和日志均为虚构；本设计不连接设备、不发送请求、不改动客户端。<br>各页面右上角“使用说明”介绍位置、操作顺序和功能边界。</p><a href="00-overview.png">查看总览大图</a><a href="README.md">设计说明</a></header><section class="grid">'''+''.join(cards)+'</section></html>'
(folder/'review.html').write_text(gallery,'utf8')
print('Created 12-page contact sheet and review gallery.')
