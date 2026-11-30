from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from html import escape
import math

OUT = Path(__file__).resolve().parent
S = 2
BG, WHITE, LINE = '#f5f6f8', '#ffffff', '#e7e9ed'
TEXT, MUTED, BLUE = '#252b35', '#87909e', '#3977e8'
FONT = 'C:/Windows/Fonts/msyh.ttc'
BOLD = 'C:/Windows/Fonts/msyhbd.ttc'
MONO = 'C:/Windows/Fonts/consola.ttf'

class Canvas:
    def __init__(self):
        self.im = Image.new('RGB', (1920*S,1080*S), BG)
        self.d = ImageDraw.Draw(self.im)
        self.svg = ['<svg xmlns="http://www.w3.org/2000/svg" width="1920" height="1080" viewBox="0 0 1920 1080">', '<title>LogLens 浅色版概念设计 · 合成数据</title>', '<rect width="1920" height="1080" fill="'+BG+'"/>']
    def rect(self,x,y,w,h,fill=WHITE,r=0,stroke=None):
        box=tuple(int(v*S) for v in (x,y,x+w,y+h))
        self.d.rounded_rectangle(box,radius=int(r*S),fill=fill,outline=stroke,width=S)
        self.svg.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{fill}"'+(f' stroke="{stroke}"' if stroke else '')+'/>')
    def line(self,x1,y1,x2,y2,color=LINE,width=1):
        self.d.line([(x1*S,y1*S),(x2*S,y2*S)],fill=color,width=max(1,int(width*S)))
        self.svg.append(f'<path d="M{x1} {y1}L{x2} {y2}" stroke="{color}" stroke-width="{width}" fill="none" stroke-linecap="round"/>')
    def circle(self,x,y,r,fill,stroke=None):
        self.d.ellipse(((x-r)*S,(y-r)*S,(x+r)*S,(y+r)*S),fill=fill,outline=stroke,width=S)
        self.svg.append(f'<circle cx="{x}" cy="{y}" r="{r}" fill="{fill}"'+(f' stroke="{stroke}"' if stroke else '')+'/>')
    def measure(self,value,size=14,bold=False,mono=False):
        f=ImageFont.truetype(MONO if mono else BOLD if bold else FONT,int(size*S))
        return self.d.textlength(value,font=f)/S
    def text(self,x,y,value,size=14,color=TEXT,bold=False,mono=False,maxw=None):
        f=ImageFont.truetype(MONO if mono else BOLD if bold else FONT,int(size*S))
        if maxw is not None and self.measure(value,size,bold,mono)>maxw:
            while value and self.measure(value+'…',size,bold,mono)>maxw:value=value[:-1]
            value+='…'
        self.d.text((x*S,y*S),value,font=f,fill=color,anchor='lt')
        family='Consolas, monospace' if mono else 'Microsoft YaHei, sans-serif'
        self.svg.append(f'<text x="{x}" y="{y}" font-family="{family}" font-size="{size}" dominant-baseline="text-before-edge" fill="{color}" font-weight="{600 if bold else 400}">{escape(value)}</text>')
    def icon(self,name,x,y,color=MUTED,size=18):
        k=size/20
        def l(a,b,c,d):self.line(x+a*k,y+b*k,x+c*k,y+d*k,color,1.35)
        def box(a,b,w,h,r=1):self.rect(x+a*k,y+b*k,w*k,h*k,WHITE,r, color)
        if name=='plus':l(10,4,10,16);l(4,10,16,10)
        elif name=='close':l(6,6,14,14);l(14,6,6,14)
        elif name=='down':l(6,8,10,12);l(10,12,14,8)
        elif name=='right':l(7,5,12,10);l(12,10,7,15)
        elif name=='search':self.circle(x+8*k,y+8*k,5*k,WHITE,color);l(12,12,17,17)
        elif name=='filter':l(3,4,17,4);l(17,4,11,11);l(11,11,11,16);l(11,16,8,18);l(8,18,8,11);l(8,11,3,4)
        elif name=='pause':l(7,4,7,16);l(13,4,13,16)
        elif name=='trash':l(5,6,15,6);l(7,3,13,3);l(6,7,7,17);l(7,17,13,17);l(13,17,14,7);l(9,9,9,14);l(11,9,11,14)
        elif name=='wrap':l(3,5,17,5);l(3,9,14,9);l(14,9,16,11);l(16,11,16,13);l(16,13,13,15);l(13,15,6,15);l(6,15,9,12);l(6,15,9,18)
        elif name=='split':box(3,3,14,14);l(10,3,10,17)
        elif name=='export':l(4,9,4,17);l(4,17,16,17);l(16,17,16,9);l(10,13,10,3);l(10,3,6,7);l(10,3,14,7)
        elif name=='import':l(4,9,4,17);l(4,17,16,17);l(16,17,16,9);l(10,3,10,13);l(10,13,6,9);l(10,13,14,9)
        elif name=='phone':box(5,2,10,16,2);l(8,15,12,15)
        elif name=='logs':box(3,3,14,14,2);l(6,7,14,7);l(6,10,14,10);l(6,13,11,13)
        elif name=='star':
            points=[]
            for i in range(10):
                a=-math.pi/2+i*math.pi/5;r=8 if i%2==0 else 3.6
                points.append((10+r*math.cos(a),10+r*math.sin(a)))
            for a,b in zip(points,points[1:]+points[:1]):l(*a,*b)
        elif name=='clock':self.circle(x+10*k,y+10*k,7*k,WHITE,color);l(10,5,10,10);l(10,10,14,12)
        elif name=='copy':box(7,6,10,11);l(4,13,3,13);l(3,13,3,3);l(3,3,12,3)
        elif name=='more':
            for xx in [4,10,16]:self.circle(x+xx*k,y+10*k,1.1*k,color)
        elif name=='settings':
            self.circle(x+10*k,y+10*k,5*k,WHITE,color);self.circle(x+10*k,y+10*k,2*k,WHITE,color)
            for i in range(8):
                a=i*math.pi/4;l(10+5*math.cos(a),10+5*math.sin(a),10+8*math.cos(a),10+8*math.sin(a))
        elif name=='back':l(13,4,7,10);l(7,10,13,16)
        elif name=='check':l(4,10,8,14);l(8,14,16,5)
    def button(self,x,y,w,label,icon=None,primary=False):
        self.rect(x,y,w,32,'#edf3ff' if primary else WHITE,6,'#dbe7ff' if primary else LINE)
        if icon:self.icon(icon,x+10,y+7,BLUE if primary else '#626d7c',17)
        self.text(x+(34 if icon else 12),y+7,label,13,BLUE if primary else '#566171')
    def save(self,name):
        self.im.resize((1920,1080),Image.Resampling.LANCZOS).save(OUT/(name+'.png'))
        (OUT/(name+'.svg')).write_text('\n'.join(self.svg+['</svg>']),encoding='utf-8')

FILTER='AS.GameCdnPreload | AS.GamePlayStatsStore | AS.GameFeedLoadManager'
def shell(c):
    c.rect(15,12,17,17,BLUE,5);c.icon('logs',17,14,WHITE,13)
    c.text(42,12,'日志镜 · LogLens',13,'#535d6b')
    for x,t in [(218,'文件'),(270,'编辑'),(322,'视图'),(374,'帮助')]:c.text(x,12,t,13,'#737b86')
    c.line(1784,20,1795,20,'#67707b');c.rect(1832,14,10,10,BG,0,'#67707b');c.icon('close',1878,11,'#67707b',18)
    c.rect(52,40,1858,1028,WHITE,14,LINE)
    c.rect(53,54,246,998,'#fafbfc');c.line(300,40,300,1068)
    for yy,ic,selected in [(63,'logs',True),(111,'import',False),(159,'star',False)]:
        if selected:c.rect(8,yy-3,36,36,'#e8effc',9)
        c.icon(ic,17,yy+6,BLUE if selected else '#939ba7',19)
    c.line(14,214,38,214)
    c.icon('settings',17,1008,'#87909e',19)
    c.circle(26,1050,12,'#e9edf5');c.text(18,1043,'LL',11,'#697992',True)
    c.text(72,65,'日志镜',18,TEXT,True);c.text(137,70,'LogLens',12,'#9098a5')
    c.icon('down',260,67,'#8a939e',16)
    c.button(70,110,210,'新建会话','plus');c.text(229,120,'Ctrl T',10,'#a2a9b3',mono=True)
    c.text(72,176,'设备',12,MUTED)
    c.icon('phone',76,205,'#68758a',18);c.text(101,205,'Pixel 8 · USB',14)
    c.circle(267,214,3,'#42a37d');c.text(101,232,'Android 15 · API 35',11,'#929aa6')
    c.text(72,281,'当前会话',12,MUTED);c.icon('plus',260,278,MUTED,16)
    c.rect(62,307,228,36,'#eceff3',7);c.icon('logs',75,316,BLUE,16);c.text(100,316,'游戏资源加载',14,TEXT,True);c.circle(271,325,3,'#42a37d')
    c.icon('logs',75,357,'#949ca8',16);c.text(100,357,'应用启动',14,'#626b79')
    c.icon('logs',75,398,'#949ca8',16);c.text(100,398,'崩溃与异常',14,'#626b79')
    c.text(72,459,'收藏筛选',12,MUTED)
    for yy,label in [(491,'游戏加载链路'),(531,'仅错误与崩溃'),(571,'网络请求')]:c.icon('star',75,yy,'#8e98a8',16);c.text(100,yy,label,14,'#606b7b')
    c.text(72,638,'最近会话',12,MUTED)
    for yy,label in [(671,'启动性能.json'),(711,'Pixel 8 · 帧率分析'),(751,'OPPO · 支付回调')]:c.icon('clock',75,yy,'#a0a7b2',16);c.text(100,yy,label,13,'#737e8d',maxw=174)
    c.line(72,972,280,972);c.circle(78,997,3,'#42a37d');c.text(90,989,'已连接 1 台设备',12,'#74808f')
    c.text(72,1020,'会话配置保存在本机',11,'#a0a7b2')

def toolbar(c,wide):
    right=1886 if wide else 1552
    c.text(324,59,'工作区  /  Android 调试',12,MUTED)
    c.text(324,83,'游戏资源加载',20,TEXT,True)
    c.rect(492,85,55,22,'#edf7f2',5);c.circle(502,96,2.5,'#31946d');c.text(511,89,'采集中',10,'#398869')
    c.button(right-260,78,224,'Pixel 8 · USB 连接','phone');c.icon('down',right-58,85,MUTED,17)
    c.icon('more',right-21,85,'#808a98',20)
    c.line(300,132,1909,132)
    c.rect(324,150,right-324,42,WHITE,8,'#91b5f4' if wide else '#d9dfe7')
    c.icon('filter',337,162,BLUE if wide else '#788696',18);c.line(369,160,369,182,'#e9ecf0')
    c.text(382,163,FILTER,14,'#41536d',mono=True,maxw=right-382-119)
    c.icon('close',right-96,162,'#9ba3af',17);c.text(right-69,164,'Aa',12,'#8b95a3',mono=True);c.icon('star',right-31,162,'#8897ad',18)
    x=324
    for label,ic,w in [('暂停','pause',72),('清空','trash',72),('查找','search',72),('换行','wrap',72)]:
        c.icon(ic,x+5,211,'#788391',17);c.text(x+29,212,label,13,'#657182');x+=w
    c.line(x+1,209,x+1,233);x+=19
    c.text(x,212,'显示：最近 200 行',13,'#657182');c.icon('down',x+129,213,'#8994a1',14);x+=163
    c.text(x,212,'速度：即时',13,'#657182');c.icon('down',x+81,213,'#8994a1',14)
    for xx,label,ic in [(right-229,'分屏','split'),(right-149,'导出','export'),(right-69,'工具','more')]:c.icon(ic,xx,211,'#7c8797',17);c.text(xx+25,212,label,13,'#657182')
    return right

DATA=[
('14:23:45.692','AS.GameCdnPreload','I','stage=preload status=start scene=lobby assets=18'),
('14:23:45.716','AS.GameCdnPreload','D','cache_hit key=table_classic_v3 size=1.24MB'),
('14:23:45.747','AS.GameCdnPreload','I','GET https://cdn.example.com/billiards/cues/atlas.png 200'),
('14:23:45.801','AS.GameCdnPreload','I','stage=download status=completed duration_ms=109'),
('14:23:45.912','AS.GamePlayStatsStore','D','session_id=demo_1024 event=scene_enter scene=lobby'),
('14:23:46.008','AS.GamePlayStatsStore','I','stage=stats status=flush batch_size=12 result=ok'),
('14:23:46.143','AS.GameCdnPreload','I','asset=ball_texture progress=12/18 source=disk_cache'),
('14:23:46.219','AS.GameCdnPreload','W','cache_miss key=cue_preview fallback=remote'),
('14:23:46.367','AS.GameCdnPreload','I','GET https://cdn.example.com/billiards/cues/preview.webp 200'),
('14:23:46.480','AS.GameCdnPreload','D','stage=decode width=1024 height=1024 duration_ms=23'),
('14:23:46.622','AS.GameFeedLoadManager','I','stage=feed_load status=request placement=home_feed'),
('14:23:46.804','AS.GameFeedLoadManager','D','request_id=demo_8f21 retry=0 timeout_ms=3000'),
('14:23:47.011','AS.GamePlayStatsStore','I','event=resource_ready ready_count=18 total_count=18'),
('14:23:47.063','AS.GameCdnPreload','I','stage=preload status=completed duration_ms=1371'),
('14:23:48.142','AS.GameFeedLoadManager','W','stage=feed_load status=slow elapsed_ms=1338'),
('14:23:49.810','AS.GameFeedLoadManager','E','stage=feed_load status=failed reason=timeout'),
('','','','java.net.SocketTimeoutException: Read timed out'),
('','','','    at com.example.arc.feed.FeedClient.fetch(FeedClient.java:128)'),
('','','','    at com.example.arc.feed.FeedLoader.run(FeedLoader.java:64)'),
('14:23:49.835','AS.GameFeedLoadManager','I','stage=retry attempt=1 delay_ms=1000'),
('14:23:49.912','AS.GamePlayStatsStore','D','event=feed_load_error code=TIMEOUT retry_scheduled=true'),
('14:23:50.838','AS.GameFeedLoadManager','I','stage=feed_load status=request retry=1'),
('14:23:51.103','AS.GameFeedLoadManager','I','stage=feed_load status=success items=6 duration_ms=265'),
('14:23:51.184','AS.GamePlayStatsStore','D','event=feed_visible placement=home_feed count=6'),
('14:23:51.308','AS.GamePlayStatsStore','I','stage=stats status=flush batch_size=4 result=ok'),
]

def logs(c,right,wide):
    x=324;y=258;w=right-x
    c.rect(x,y,w,35,'#f7f8fa',6)
    positions=[x+12,x+132,x+348,x+566,x+609]
    for pos,label in zip(positions,['时间','Tag','应用包名','级别','日志内容']):c.text(pos,y+10,label,12,'#8b95a3')
    for i,(time,tag,lev,msg) in enumerate(DATA):
        yy=303+i*27
        if i==15:c.rect(x,yy-5,w,28,'#eaf1ff');c.rect(x,yy-5,3,28,'#5b8fee')
        color={'I':'#46697d','D':'#8a94a3','W':'#a77522','E':'#ce5563','':'#bb6671'}[lev]
        if time:
            c.text(positions[0],yy,time,14,'#8491a1',mono=True)
            c.text(positions[1],yy,tag,14,'#617d9c',mono=True,maxw=198)
            c.text(positions[2],yy,'com.example.arc.billiards',14,'#7d8795',mono=True,maxw=198)
            fills={'I':('#edf4f7','#65859a'),'D':('#f0f2f5','#929eae'),'W':('#fff3da','#b58a3a'),'E':('#ffe8eb','#d36470')}
            fill,ink=fills[lev];c.rect(positions[3]+1,yy-2,22,21,fill,4);c.text(positions[3]+8,yy+1,lev,12,ink,mono=True)
        c.text(positions[4],yy,msg,14,color,mono=True,maxw=right-positions[4]-15)
    c.rect(x,1001,w,6,'#f3f5f7',3);c.rect(x,1001,595 if wide else 407,6,'#cbd2dc',3)

def details(c):
    x=1576;y=150;w=320
    c.rect(x+1,y+3,w,856,'#f2f3f6',12);c.rect(x,y,w,856,WHITE,12,LINE)
    c.text(x+20,y+19,'日志详情',15,TEXT,True);c.icon('split',x+w-40,y+18,'#969fac',18)
    c.line(x+20,y+56,x+w-20,y+56)
    c.rect(x+20,y+77,64,26,'#fff0f2',6);c.circle(x+31,y+90,3,'#d3606c');c.text(x+41,y+83,'错误',12,'#c15b68')
    c.text(x+20,y+126,'时间',12,MUTED);c.text(x+20,y+150,'2026-10-15 14:23:49.810',13,'#48596c',mono=True)
    c.text(x+20,y+191,'应用包名',12,MUTED);c.text(x+20,y+216,'com.example.arc.billiards',13,'#48596c',mono=True)
    c.text(x+20,y+257,'Tag',12,MUTED);c.text(x+20,y+282,'AS.GameFeedLoadManager',13,'#48596c',mono=True)
    c.text(x+20,y+323,'进程 / 线程',12,MUTED);c.text(x+20,y+349,'12847 / 29105',13,'#48596c',mono=True)
    c.line(x+20,y+389,x+w-20,y+389)
    c.text(x+20,y+411,'完整正文',13,TEXT,True);c.icon('copy',x+w-39,y+409,'#8c99aa',16)
    body=['stage=feed_load','status=failed','reason=timeout','','java.net.SocketTimeoutException:','Read timed out','','at com.example.arc.feed.','  FeedClient.fetch(','  FeedClient.java:128)','','at com.example.arc.feed.','  FeedLoader.run(','  FeedLoader.java:64)']
    for i,line in enumerate(body):c.text(x+20,y+447+i*20,line,12,'#657184',mono=True)
    c.text(x+20,y+750,'正文自动换行',11,'#a2aab6')
    c.button(x+20,y+786,120,'复制正文','copy');c.button(x+150,y+786,148,'复制完整日志')

def footer(c,wide):
    c.line(300,1030,1909,1030)
    c.circle(330,1050,3,'#43a381');c.text(341,1042,'采集中',12,'#7e8998')
    c.line(394,1040,394,1060)
    c.text(410,1042,'阅读历史 · 位置已固定' if wide else '跟随最新日志',12,'#6e7e93' if wide else '#8793a2')
    if wide:c.button(561,1036,104,'返回最新',primary=True)
    c.text(1536,1042,'已显示 200 / 14,213 条 · 缓存 14,213 条',12,'#8d97a5')

def history(c):
    x=324;y=198;w=660;h=434
    for offset,color in [(7,'#eff0f3'),(4,'#e9edf3')]:c.rect(x+offset,y+offset,w,h,color,10)
    c.rect(x,y,w,h,WHITE,10,'#dde3ec')
    c.text(x+18,y+17,'历史筛选与收藏',14,TEXT,True);c.text(x+w-86,y+19,'Alt + ↓',11,'#9ca6b3',mono=True)
    c.line(x+16,y+49,x+w-16,y+49);c.text(x+18,y+64,'收藏筛选',11,'#9aa3b0');c.text(x+w-64,y+64,'命中数',11,'#9aa3b0')
    entries=[('游戏加载链路',FILTER,'8,421',True),('仅错误与崩溃','level:ERROR | is:crash','126',False),('网络请求','tag:Network | message~:https?://','2,083',False)]
    for i,(title,query,count,selected) in enumerate(entries):
        yy=y+86+i*65
        if selected:c.rect(x+8,yy-4,w-16,60,'#eff4ff',6)
        c.icon('star',x+19,yy+4,BLUE if selected else '#a0aabc',16)
        c.text(x+45,yy+2,title,13,'#456aab' if selected else '#546274',selected)
        c.text(x+45,yy+25,query,12,'#7e91af' if selected else '#929dab',mono=True,maxw=w-112)
        c.text(x+w-64,yy+10,count,11,'#94a1b5',mono=True)
    c.line(x+18,y+286,x+w-18,y+286);c.text(x+18,y+301,'最近使用',11,'#9aa3b0')
    c.icon('clock',x+20,y+330,'#a2acb9',15);c.text(x+45,y+330,'package:com.example.arc.billiards level:WARN',12,'#67778d',mono=True);c.text(x+w-63,y+330,'384',11,'#a3adba',mono=True)
    c.icon('clock',x+20,y+363,'#a2acb9',15);c.text(x+45,y+363,'tag:AS.GameCdnPreload',12,'#67778d',mono=True);c.text(x+w-63,y+363,'2,946',11,'#a3adba',mono=True)
    c.line(x+18,y+393,x+w-18,y+393);c.text(x+18,y+408,'选择后立即应用',11,'#a0a9b5');c.text(x+w-145,y+408,'Ctrl + Z 撤销编辑',11,'#a0a9b5')

for wide,name in [(False,'01-full-workspace'),(True,'02-wide-reading')]:
    c=Canvas();shell(c);right=toolbar(c,wide);logs(c,right,wide)
    if not wide:details(c)
    footer(c,wide)
    if wide:history(c)
    c.save(name)
print('Rendered two 1920x1080 PNGs and editable SVGs.')
