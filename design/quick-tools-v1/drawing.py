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
        self.svg = ['<svg xmlns="http://www.w3.org/2000/svg" width="1920" height="1080" viewBox="0 0 1920 1080">', '<title>LogLens 应用快捷工具概念设计 · 合成数据</title>', '<rect width="1920" height="1080" fill="'+BG+'"/>']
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

