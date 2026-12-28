"""Draws the mascot (mascot.svg) and the browser tab icon (favicon.svg). See README.md."""
import re
from math import *
LILAC,AUB,YEL,RED,WHITE='#CBB9F0','#2A1240','#FFC933','#FF5A36','#FFFFFF'
S=1/8  # drawn on 512, written on 64
n=lambda v:f'{v:.2f}'.rstrip('0').rstrip('.')
class D:
    """scale k about the centre of the square, then dy"""
    def __init__(s,k=1,dy=0): s.k,s.dy=k,dy
    def p(s,x,y): return f'{n(((x-256)*s.k+256)*S)} {n(((y-256)*s.k+256+s.dy)*S)}'
    def l(s,v): return n(v*s.k*S)
def curve(d,f,a,b,steps):
    """the curve f from a to b as cubics that have exactly its direction at every joint"""
    h=(b-a)/steps;e=1e-5;o=''
    df=lambda t:[(v-w)/(2*e) for v,w in zip(f(t+e),f(t-e))]
    for i in range(steps):
        s,t=a+i*h,a+(i+1)*h;p,q,u,v=f(s),f(t),df(s),df(t)
        o+='C'+' '.join([d.p(p[0]+u[0]*h/3,p[1]+u[1]*h/3),d.p(q[0]-v[0]*h/3,q[1]-v[1]*h/3),d.p(*q)])
    return o
def seg(d,t,a,b):
    """the piece of the ring from a to b degrees: along its two edges, and around the tube at both ends"""
    cx,cy,R,r,k=t;c=sqrt(1-k*k)
    P=lambda t,p:(cx+(R+r*cos(p))*cos(t),cy+(R+r*cos(p))*sin(t)*k-r*sin(p)*c)
    pc=lambda t:atan2(k,sin(t)*c)
    a,b=radians(a),radians(b);N=max(1,ceil((b-a)/radians(8)))
    return ('M'+d.p(*P(a,pc(a)-pi/2))+curve(d,lambda p:P(a,p),pc(a)-pi/2,pc(a)+pi/2,4)+curve(d,lambda t:P(t,pc(t)+pi/2),a,b,N)
        +curve(d,lambda p:P(b,p),pc(b)+pi/2,pc(b)-pi/2,4)+curve(d,lambda t:P(t,pc(t)-pi/2),b,a,N)+'z')
LEAF=[('#17603B',"M27 45C17 38 11 29 9 19C20 24 28 33 31 45zM37 45C47 38 53 29 55 19C44 24 36 33 33 45z"),('#2FA866',"M28 45C21 34 18 23 20 11C29 20 33 32 33 45zM36 45C43 34 46 23 44 11C35 20 31 32 31 45z"),(YEL,"M28 45C25 30 26 16 32 4C38 16 39 30 36 45z"),('#1F8451',"M29.8 45C28 31 28.5 19.5 32 9.5C35.5 19.5 36 31 34.2 45z")]
def leaf(d,path,x,y,s):
    out=re.sub(r'([MCL])([^MCLz]*)',lambda m:m[1]+' '.join(d.p(x+(float(u)-32)*s,y+(float(v)-45)*s) for u,v in zip(*[iter(re.split('[ ,]+',m[2].strip()))]*2)),path)
    return out
def circ(d,x,y,r): q=d.l(r); return f'M{d.p(x-r,y)}a{q} {q} 0 1 0 {n(2*r*d.k*S)} 0a{q} {q} 0 1 0 -{n(2*r*d.k*S)} 0z'
def swimmer(d,small=False):
    """list of (kind,colour,path[,stroke])"""
    o=[]
    t=(256,366,146,42,.32) if not small else (256,352,152,54,.3)
    b=[40,90,140] if not small else [58,122]
    w=13 if not small else 17
    back=[222,318]
    ex=1.5
    o.append(('f',RED,seg(d,t,back[0]+w-ex,back[1]-w+ex)))
    for c in back:o.append(('f',WHITE,seg(d,t,c-w,c+w)))
    x,y,s=(256,246,5.1) if not small else (256,210,4.6)
    for i,(c,p) in enumerate(LEAF):
        o.append(('f',c,leaf(d,p,x,y,s)))
    top,h=(226,372) if not small else (188,350); pw=98 if not small else 108
    o.append(('f',YEL,f'M{d.p(256-pw,top)}L{d.p(256+pw,top)}L{d.p(256+pw,h)}L{d.p(256-pw,h)}z'))
    if not small:
        o+= [('f',AUB,circ(d,210,276,14)+circ(d,302,276,14)),('s',AUB,f'M{d.p(241,285)}Q{d.p(256,302)} {d.p(271,285)}',d.l(8))]
    else: o.append(('f',AUB,circ(d,206,250,23)+circ(d,306,250,23)))
    edges=[c+s_ for c in b for s_ in(-w,w)]
    lo,hi=back[1]+w-360,back[0]-w
    e=[lo]+edges+[hi]
    for i in range(0,len(e),2): o.append(('f',RED,seg(d,t,e[i]-(0 if i==0 else ex) - (ex if i==0 else 0),e[i+1]+ex)))
    for c in b:o.append(('f',WHITE,seg(d,t,c-w,c+w)))
    return o
def svg(parts,rx):
    o=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">\n  <rect width="64" height="64"{f" rx=\"{rx}\"" if rx else ""} fill="{LILAC}"/>\n'
    for p in parts:
        o+= f'  <path fill="{p[1]}" d="{p[2]}"/>\n' if p[0]=='f' else f'  <path fill="none" stroke="{p[1]}" stroke-width="{p[3]}" stroke-linecap="round" d="{p[2]}"/>\n'
    return o+'</svg>\n'
def bare(parts,box):
    """only the drawing, cut to `box`"""
    s=svg(parts,0).replace('0 0 64 64',box)
    return re.sub(r'  <rect.*\n','',s)
W=lambda f,s:open(f,'w').write(s)
W('mascot.svg',bare(swimmer(D(1.04,3)),'7 3 50 56'))
W('favicon.svg',svg(swimmer(D(1.12,14),True),14))
