"""Static design proposal only. It never discovers devices or executes application actions."""
from drawing import *

RED='#ce4d5a'
GREEN='#2f9776'
APP='弧光台球 · 测试版'
PACKAGE='com.example.arc.billiards'
QUERY='AS.GameCdnPreload | AS.GamePlayStatsStore | AS.GameFeedLoadManager'

def glyph(c,name,x,y,color=MUTED,s=18):
    if name not in ['restart','play','stop','package','link','warning','folder']:
        return c.icon(name,x,y,color,s)
    k=s/20
    def line(a,b,d,e):c.line(x+a*k,y+b*k,x+d*k,y+e*k,color,1.3)
    if name=='restart':
        c.svg.append(f'<path d="M{x+15*k} {y+5*k}a7 7 0 1 0 1 9" fill="none" stroke="{color}" stroke-width="1.3"/>')
        c.d.arc(((x+3*k)*S,(y+3*k)*S,(x+17*k)*S,(y+17*k)*S),45,320,fill=color,width=3)
        line(15,2,15,7);line(10,7,15,7)
    elif name=='play':line(6,3,16,10);line(16,10,6,17);line(6,17,6,3)
    elif name=='stop':c.rect(x+5*k,y+5*k,10*k,10*k,WHITE,1,color)
    elif name=='package':
        for a,b,d,e in [(3,6,10,2),(10,2,17,6),(3,6,10,10),(10,10,17,6),(3,6,3,15),(3,15,10,19),(10,19,17,15),(17,15,17,6),(10,10,10,19),(6,4,14,8)]:line(a,b,d,e)
    elif name=='link':
        for a,b,d,e in [(8,6,12,2),(12,2,17,2),(17,2,18,7),(18,7,13,12),(12,14,8,18),(8,18,3,18),(3,18,2,13),(2,13,7,8),(6,14,14,6)]:line(a,b,d,e)
    elif name=='warning':line(10,2,19,17);line(19,17,1,17);line(1,17,10,2);line(10,7,10,11);c.circle(x+10*k,y+14*k,.8*k,color)
    elif name=='folder':
        for a,b,d,e in [(2,5,8,5),(8,5,10,7),(10,7,18,7),(18,7,18,16),(18,16,2,16),(2,16,2,5)]:line(a,b,d,e)

def button(c,x,y,w,label,icon=None,kind='normal',h=34):
    fill,stroke,color=(BLUE,BLUE,WHITE) if kind=='primary' else ('#fff7f8','#f0d6db',RED) if kind=='danger' else (WHITE,'#dde3eb','#526177')
    c.rect(x,y,w,h,fill,6,stroke)
    if icon:glyph(c,icon,x+12,y+(h-18)/2,color,18)
    c.text(x+(38 if icon else 14),y+(h-14)/2,label,14,color)

def app_icon(c,x,y,size=32):
    c.rect(x,y,size,size,'#eaf1ff',8);c.circle(x+size/2,y+size/2,size*.27,BLUE)
    c.text(x+size*.36,y+size*.23,'A',int(size*.48),WHITE,True)

def shell(c):
    c.rect(15,12,17,17,BLUE,5);c.icon('logs',17,14,WHITE,13);c.text(42,12,'日志镜 · LogLens',13,'#535d6b')
    for x,t in [(218,'文件'),(270,'编辑'),(322,'视图'),(374,'帮助')]:c.text(x,12,t,13,'#737b86')
    c.text(1375,13,'快捷工具方案 · 静态设计 · 示例设备与日志',11,'#939ca9')
    c.line(1784,20,1795,20,'#67707b');c.rect(1832,14,10,10,BG,0,'#67707b');c.icon('close',1878,11,'#67707b',18)
    c.rect(52,40,1858,1028,WHITE,14,LINE);c.rect(53,54,246,998,'#fafbfc');c.line(300,40,300,1068)
    for yy,ic,selected in [(63,'logs',True),(111,'import',False),(159,'star',False)]:
        if selected:c.rect(8,yy-3,36,36,'#e8effc',9)
        c.icon(ic,17,yy+6,BLUE if selected else '#939ba7',19)
    c.line(14,214,38,214);c.icon('settings',17,1008,'#87909e',19)
    c.text(72,65,'日志镜',18,TEXT,True);c.text(137,70,'LogLens',12,'#9098a5');c.icon('down',260,67,'#8a939e',16)
    button(c,70,110,210,'新建会话','plus',h=34)
    c.text(72,174,'设备',12,MUTED);c.text(74,204,'Android',11,'#9aa3af')
    c.rect(62,226,228,47,'#f0f4fb',6);c.icon('phone',76,238,BLUE,18);c.text(102,234,'Pixel 8 · 示例设备',13);c.text(102,254,'Android 15 · USB',11,MUTED);c.circle(269,246,3,GREEN)
    c.text(74,293,'iPhone / iPad',11,'#9aa3af');c.icon('phone',76,326,'#9ba6b6',18);c.text(102,326,'连接 iPhone / iPad',13,'#8996a8')
    c.text(72,388,'当前会话',12,MUTED);c.rect(62,416,228,38,'#e9edf4',6);c.icon('logs',76,428,BLUE,16);c.text(101,427,'游戏资源加载',14,TEXT,True)
    for yy,label in [(469,'应用启动'),(509,'崩溃与异常')]:c.icon('logs',76,yy,'#9ba6b6',16);c.text(101,yy,label,14,'#6a7688')
    c.text(72,574,'收藏筛选',12,MUTED)
    for yy,label in [(609,'游戏加载链路'),(649,'仅错误与崩溃'),(689,'网络请求')]:c.icon('star',76,yy,'#97a4b7',16);c.text(101,yy,label,13,'#65758d')
    c.text(72,758,'最近会话',12,MUTED);c.icon('clock',76,793,'#9ba6b6',16);c.text(101,793,'启动日志.json',13,'#738197')
    c.line(72,974,280,974);c.circle(78,998,3,GREEN);c.text(90,990,'示例：1 台设备已连接',12,'#7a889c');c.text(72,1020,'会话配置保存在本机',11,'#9ba6b6')

def header(c):
    c.text(324,60,'工作区  /  Android 调试',12,MUTED);c.text(324,84,'游戏资源加载',20,TEXT,True)
    c.rect(492,86,55,22,'#edf7f2',5);c.circle(502,97,2.5,GREEN);c.text(511,90,'采集中',10,GREEN)
    button(c,1558,78,294,'Pixel 8 · Android 15 · USB','phone',h=34);c.icon('down',1828,85,MUTED,17);c.icon('more',1872,85,'#8290a3',18)
    c.line(300,128,1909,128)
    # Application actions occupy one compact band above the log query.
    c.rect(324,144,1562,64,'#f6f8fb',8,'#e8edf4');c.text(341,170,'当前应用',12,'#77869b')
    c.rect(412,152,370,48,WHITE,6,'#dce3ed');app_icon(c,424,160,32)
    c.text(468,158,APP,14,TEXT,True);c.text(468,179,PACKAGE,11,'#7e8ba0',mono=True);c.icon('down',754,168,'#8e9aad',17)
    button(c,806,159,116,'重启应用','restart');button(c,934,159,144,'安装测试包','package','primary');button(c,1090,159,116,'卸载应用','trash','danger');button(c,1218,159,158,'更多应用工具',None);c.icon('down',1352,168,'#8090a4',15)
    c.circle(1636,174,3,GREEN);c.text(1647,165,'已安装 · v1.2.3 (10203)',12,'#7b899d')
    c.rect(324,226,1228,42,WHITE,7,'#dce3ed');c.icon('filter',337,238,'#78899f',18);c.line(369,236,369,258)
    c.text(382,239,QUERY,14,'#435775',mono=True,maxw=1050);c.icon('close',1457,238,'#9aa6b5',17);c.text(1482,241,'Aa',11,'#8d9aac',mono=True);c.icon('star',1520,238,'#8d9db3',18)
    x=324
    for label,ic,w in [('暂停','pause',72),('清空','trash',72),('查找','search',72),('换行','wrap',72)]:c.icon(ic,x+5,286,'#8290a3',17);c.text(x+29,287,label,13,'#66788f');x+=w
    c.line(x+1,284,x+1,308);c.text(633,287,'显示：最近 200 行',13,'#66788f');c.icon('down',766,289,'#8b99ac',14);c.text(805,287,'速度：即时',13,'#66788f');c.icon('down',892,289,'#8b99ac',14)
    for xx,label,ic in [(1260,'分屏','split'),(1340,'导出','export'),(1420,'日志工具','more')]:c.icon(ic,xx,286,'#8290a3',17);c.text(xx+25,287,label,13,'#66788f')

ROWS=[
('14:23:45.692','AS.GameCdnPreload','I','stage=preload status=start scene=lobby assets=18'),
('14:23:45.716','AS.GameCdnPreload','D','cache_hit key=table_classic_v3 size=1.24MB'),
('14:23:45.747','AS.GameCdnPreload','I','GET https://cdn.example.com/cues/atlas.png status=200'),
('14:23:45.801','AS.GameCdnPreload','I','stage=download status=completed duration_ms=109'),
('14:23:45.912','AS.GamePlayStatsStore','D','session_id=demo_1024 event=scene_enter scene=lobby'),
('14:23:46.008','AS.GamePlayStatsStore','I','stage=stats status=flush batch_size=12 result=ok'),
('14:23:46.143','AS.GameCdnPreload','I','asset=ball_texture progress=12/18 source=disk_cache'),
('14:23:46.219','AS.GameCdnPreload','W','cache_miss key=cue_preview fallback=remote'),
('14:23:46.367','AS.GameCdnPreload','I','GET https://cdn.example.com/cues/preview.webp status=200'),
('14:23:46.480','AS.GameCdnPreload','D','stage=decode width=1024 height=1024 duration_ms=23'),
('14:23:46.622','AS.GameFeedLoadManager','I','stage=feed_load status=request placement=home_feed'),
('14:23:46.804','AS.GameFeedLoadManager','D','request_id=demo_8f21 retry=0 timeout_ms=3000'),
('14:23:47.011','AS.GamePlayStatsStore','I','event=resource_ready ready_count=18 total_count=18'),
('14:23:47.063','AS.GameCdnPreload','I','stage=preload status=completed duration_ms=1371'),
('14:23:48.142','AS.GameFeedLoadManager','W','stage=feed_load status=slow elapsed_ms=1338'),
('14:23:49.810','AS.GameFeedLoadManager','E','stage=feed_load status=failed reason=timeout'),
('','','','java.net.SocketTimeoutException: Read timed out'),
('','','','    at com.example.arc.feed.Client.fetch(Client.java:128)'),
('14:23:49.835','AS.GameFeedLoadManager','I','stage=retry attempt=1 delay_ms=1000'),
('14:23:50.838','AS.GameFeedLoadManager','I','stage=feed_load status=request retry=1'),
('14:23:51.103','AS.GameFeedLoadManager','I','stage=feed_load status=success items=6 duration_ms=265'),
('14:23:51.184','AS.GamePlayStatsStore','D','event=feed_visible placement=home_feed count=6'),
('14:23:51.308','AS.GamePlayStatsStore','I','stage=stats status=flush batch_size=4 result=ok'),
]

def log_area(c):
    c.rect(324,330,1228,34,'#f6f8fb',5)
    pos=[336,456,672,890,933]
    for x,label in zip(pos,['时间','Tag','应用包名','级别','日志内容']):c.text(x,341,label,12,'#8c99ac')
    for i,(time,tag,lev,msg) in enumerate(ROWS):
        y=376+i*26
        if i==15:c.rect(324,y-5,1228,26,'#eaf1ff');c.rect(324,y-5,3,26,'#6090ed')
        col={'I':'#466a82','D':'#899ab1','W':'#ab7624','E':'#ce5567','':'#be6576'}[lev]
        if time:
            c.text(pos[0],y,time,14,'#8a99af',mono=True);c.text(pos[1],y,tag,14,'#6b86a8',mono=True,maxw=199);c.text(pos[2],y,PACKAGE,14,'#8794a7',mono=True,maxw=200)
            c.rect(891,y-2,22,21,{'I':'#edf5f8','D':'#f0f3f8','W':'#fff4de','E':'#ffecef'}[lev],3);c.text(898,y+1,lev,12,col,mono=True)
        c.text(pos[4],y,msg,14,col,mono=True,maxw=604)
    c.rect(324,1000,1228,6,'#f1f4f7',3);c.rect(324,1000,421,6,'#cbd4e0',3)
    x=1576;c.rect(x,226,320,780,WHITE,10,LINE);c.text(x+20,247,'日志详情',15,TEXT,True);c.icon('split',x+280,245,'#9da8b8',18);c.line(x+20,281,x+300,281)
    c.rect(x+20,302,64,25,'#fff0f3',5);c.circle(x+30,315,3,RED);c.text(x+41,308,'错误',12,RED)
    for yy,label,value,mono in [(348,'时间','2026-10-15 14:23:49.810',True),(412,'应用包名',PACKAGE,True),(476,'Tag','AS.GameFeedLoadManager',True),(540,'进程 / 线程','12847 / 29105',True)]:c.text(x+20,yy,label,12,MUTED);c.text(x+20,yy+24,value,13,'#5c6e85',mono=mono)
    c.line(x+20,606,x+300,606);c.text(x+20,628,'完整正文',13,TEXT,True)
    for i,line in enumerate(['stage=feed_load','status=failed','reason=timeout','','java.net.SocketTimeoutException:','Read timed out','','at com.example.arc.feed.','  Client.fetch(Client.java:128)']):c.text(x+20,663+i*20,line,12,'#7b8aa1',mono=True)
    button(c,x+20,949,120,'复制正文','copy',h=32);button(c,x+150,949,148,'复制完整日志',h=32)
    c.line(300,1030,1909,1030);c.circle(330,1050,3,GREEN);c.text(341,1042,'采集中 · 跟随最新日志',12,'#7b8ba2');c.text(1536,1042,'已显示 200 / 14,213 条 · 缓存 14,213 条',12,'#94a0b1')

def workbench():
    c=Canvas();shell(c);header(c);log_area(c);return c

def shadow(c,x,y,w,h):
    for off,col in [(8,'#e4e8ee'),(4,'#eff2f7')]:c.rect(x+off,y+off,w,h,col,10)
    c.rect(x,y,w,h,WHITE,10,'#dce3ec')

def more_menu(c):
    x,y,w=1218,201,414;shadow(c,x,y,w,568)
    c.text(x+18,y+17,'更多应用工具',14,TEXT,True);c.text(x+w-113,y+20,'作用于当前应用',11,'#9aa6b6');c.line(x+16,y+49,x+w-16,y+49)
    items=[('play','启动当前应用','打开应用首页'),('stop','停止当前应用','结束进程，保留应用数据'),('filter','仅看此应用日志','在现有条件上追加应用范围'),('link','打开应用链接','输入 Deep Link，快速复现页面'),('copy','复制应用信息','应用名、包名、版本与设备'),('export','导出诊断包','当前会话日志 + 应用与设备信息')]
    for i,(icon,title,desc) in enumerate(items):
        yy=y+63+i*53;glyph(c,icon,x+18,yy+10,'#8799b2',18);c.text(x+48,yy+3,title,14,'#4c607d');c.text(x+48,yy+25,desc,11,'#96a3b6')
    c.line(x+16,y+391,x+w-16,y+391);c.text(x+18,y+407,'Android 专用',11,'#a0abba')
    glyph(c,'settings',x+18,y+438,'#8799b2',18);c.text(x+48,y+434,'打开系统应用设置',14,'#4c607d');c.text(x+48,y+457,'查看权限、通知和存储',11,'#96a3b6')
    glyph(c,'trash',x+18,y+494,RED,18);c.text(x+48,y+490,'清空应用数据…',14,RED);c.text(x+48,y+513,'重置登录和本地数据，执行前确认',11,'#a18b95')
    c.line(x+16,y+544,x+w-16,y+544);c.text(x+18,y+550,'不支持的操作显示原因；不更改设备设置',10,'#a1acbb')

def dim(c):
    shade=Image.new('RGBA',c.im.size,(29,43,64,64));c.im=Image.alpha_composite(c.im.convert('RGBA'),shade).convert('RGB');c.d=ImageDraw.Draw(c.im);c.svg.append('<rect width="1920" height="1080" fill="#1d2b40" opacity="0.25"/>')

def checkbox(c,x,y,label,checked=False):
    c.rect(x,y,15,15,BLUE if checked else WHITE,3,BLUE if checked else '#cfd7e3')
    if checked:c.icon('check',x+1,y+1,WHITE,13)
    c.text(x+25,y-1,label,13,'#65748b')

def install_dialog(c):
    dim(c);x,y,w,h=548,232,824,626;shadow(c,x,y,w,h)
    glyph(c,'package',x+26,y+27,BLUE,23);c.text(x+62,y+28,'安装测试包',20,TEXT,True);c.icon('close',x+w-42,y+27,'#929fb0',20)
    c.icon('check',x+28,y+72,GREEN,15);c.text(x+51,y+72,'已选择测试包',13,GREEN);c.line(x+156,y+80,x+188,y+80,'#c7d8f7');c.text(x+204,y+72,'2 确认并安装',13,BLUE,True);c.text(x+596,y+74,'Android · APK',12,'#94a1b5')
    c.line(x+28,y+105,x+w-28,y+105)
    c.text(x+28,y+129,'目标设备',12,MUTED);c.text(x+126,y+129,'Pixel 8 · Android 15 · USB',14,'#4f617b')
    c.rect(x+28,y+169,w-56,82,'#f7f9fc',6,'#e5eaf2');glyph(c,'package',x+46,y+194,BLUE,25)
    c.text(x+88,y+186,'arc-billiards-1.2.4-debug.apk',15,TEXT,True);c.text(x+88,y+213,'D:\\TestBuilds\\arc-billiards-1.2.4-debug.apk',12,'#8392a8',mono=True,maxw=525);button(c,x+w-141,y+193,106,'重新选择','folder',h=32)
    c.text(x+28,y+274,'已识别应用',12,MUTED);app_icon(c,x+126,y+267,32);c.text(x+172,y+271,APP,14,TEXT,True);c.text(x+172,y+294,PACKAGE,12,'#8190a7',mono=True)
    c.rect(x+28,y+330,w-56,70,WHITE,6,'#e6ebf2');c.text(x+46,y+344,'设备已安装',11,MUTED);c.text(x+46,y+366,'1.2.3 (10203)',14,'#5c6d85',mono=True);c.icon('right',x+350,y+356,'#9aa7b9',18);c.text(x+405,y+344,'本次安装',11,MUTED);c.text(x+405,y+366,'1.2.4 (10204)',14,BLUE,mono=True)
    c.circle(x+40,y+428,3,GREEN);c.text(x+52,y+419,'包名与当前应用一致',12,GREEN);c.text(x+282,y+419,'签名与设备限制将在安装时校验',12,'#929fb2')
    checkbox(c,x+28,y+463,'安装成功后启动应用',True);checkbox(c,x+303,y+463,'安装成功后仅看此应用日志',False)
    c.text(x+28,y+500,'默认覆盖安装，保留应用数据；不会自动卸载旧应用。',12,'#8f9eb3')
    c.line(x+28,y+541,x+w-28,y+541);c.text(x+28,y+565,'示例包 · 点击安装前再次核对目标设备与应用',11,'#a1acbb')
    button(c,x+w-254,y+562,94,'取消',h=36);button(c,x+w-148,y+562,120,'开始安装','import','primary',h=36)

def uninstall_dialog(c):
    dim(c);x,y,w,h=628,328,664,418;shadow(c,x,y,w,h)
    c.rect(x+28,y+27,42,42,'#fff0f3',10);glyph(c,'trash',x+39,y+38,RED,21);c.text(x+86,y+29,'卸载当前应用？',21,TEXT,True);c.text(x+86,y+60,'只操作下面列出的设备与应用',12,'#8c99ad')
    c.line(x+28,y+104,x+w-28,y+104)
    c.text(x+28,y+130,'设备',12,MUTED);c.text(x+126,y+128,'Pixel 8 · Android 15 · USB',14,'#586b85');c.text(x+28,y+173,'应用',12,MUTED);c.text(x+126,y+171,APP,15,TEXT,True);c.text(x+126,y+199,PACKAGE,13,'#7f8fa7',mono=True)
    c.rect(x+28,y+241,w-56,64,'#fff6f7',6,'#f4e0e4');glyph(c,'warning',x+43,y+261,RED,19);c.text(x+75,y+255,'此操作会移除应用及其本地数据。',14,'#ac5868');c.text(x+75,y+279,'需要保留登录状态或数据时，请取消并使用覆盖安装。',11,'#ab8792')
    button(c,x+w-260,y+343,104,'取消',h=38);button(c,x+w-144,y+343,116,'确认卸载','trash','danger',h=38)

def app_selector(c):
    x,y,w,h=412,208,528,372;shadow(c,x,y,w,h)
    c.rect(x+14,y+14,w-28,36,'#fafbfd',6,'#e3e8f0');c.icon('search',x+25,y+23,'#8b9ab0',18);c.text(x+54,y+24,'搜索应用名称或包名',13,'#a0aabd')
    c.text(x+18,y+68,'设备上的应用',11,'#96a2b5');c.text(x+w-151,y+68,'Pixel 8 · Android',11,'#96a2b5')
    entries=[(APP,PACKAGE,'v1.2.3',True),('测试工具箱','com.example.toolbox','v0.9.0',False),('弧光台球 · 正式版','com.example.arc.release','v1.2.0',False)]
    for i,(title,pkg,version,selected) in enumerate(entries):
        yy=y+94+i*62
        if selected:c.rect(x+8,yy-4,w-16,57,'#edf3ff',6)
        app_icon(c,x+20,yy+7,31);c.text(x+65,yy+4,title,14,'#466ea8' if selected else '#53677f',selected);c.text(x+65,yy+27,pkg,12,'#7f91ab',mono=True);c.text(x+w-97,yy+7,version,11,'#8d9db4')
        if selected:c.icon('check',x+w-30,yy+8,BLUE,16)
    c.line(x+18,y+285,x+w-18,y+285);c.icon('logs',x+20,y+301,'#8197b3',17);c.text(x+48,y+302,'从选中日志定位应用',13,'#617eaa');c.text(x+18,y+343,'选择只改变操作目标；现有日志筛选保持不变',11,'#97a5b8')

if __name__=='__main__':
    for name,overlay in [('01-workbench',None),('02-more-tools',more_menu),('03-install-package',install_dialog),('04-uninstall-confirmation',uninstall_dialog),('05-app-selector',app_selector)]:
        c=workbench()
        if overlay:overlay(c)
        c.save(name)
    print('Rendered five static 1920x1080 PNG designs and editable SVGs.')
