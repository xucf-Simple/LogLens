"""Contact sheet from local rendered design pages; no user screenshots or logs."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

folder=Path(__file__).resolve().parent
names=['日志配色','网络会话','本地映射','远程映射','弱网模拟','接口请求','代理连接与证书','异常中心','埋点查看与校验','故障场景','请求与响应断点','接口结果对比','批量接口回归','WebSocket 调试']
canvas=Image.new('RGB',(2000,1370),'#eff3f8')
draw=ImageDraw.Draw(canvas)
font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',19)
title=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',28)
draw.text((26,15),'LogLens · 全部页面设计总览',font=title,fill='#243b5a')
draw.text((1420,26),'14 个页面 · 仅设计预览',font=font,fill='#73839a')
for i,(file,name) in enumerate(zip(sorted(folder.glob('[0-1][0-9]-*.png'))[:14],names)):
    x=20+i%4*495;y=72+i//4*320
    with Image.open(file) as im:canvas.paste(im.resize((475,267),Image.Resampling.LANCZOS),(x,y))
    draw.text((x+3,y+275),f'{i+1:02d}　{name}',font=font,fill='#3b5272')
canvas.save(folder/'00-overview.png')
