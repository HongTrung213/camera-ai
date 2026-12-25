"""Draws the people of app/src/main/assets/poses.txt from the joints in poses_def.py. Needs numpy and OpenCV."""
import math,os,sys,numpy as np,cv2
HERE=os.path.dirname(os.path.abspath(__file__))
UA,FA,TH,SH=.17,.165,.245,.24
R=900 # pixels per body height
def P(p,a,l): r=math.radians(a);return (p[0]+math.sin(r)*l,p[1]-math.cos(r)*l)
def fig(hip=(0,.52),lean=0,turn=1.,head=(0,0),la=(-10,1,-5,1),ra=(10,1,5,1),ll=(-3,1,-1,1),rl=(3,1,1,1),toes=(-40,40),front='',hipt=0,back=False,hair=0,skirt=0,chin=0):
    s=P(hip,180-lean,.295);sw=.092*turn;hw=.05*max(turn,.6);st=math.radians(hipt)
    j=dict(ls=(s[0]-sw,s[1]-math.sin(st)*sw),rs=(s[0]+sw,s[1]+math.sin(st)*sw),lh=(hip[0]-hw,hip[1]),rh=(hip[0]+hw,hip[1]),neck=(s[0],s[1]))
    j['head']=(s[0]+head[0],s[1]+.118+head[1])
    for k,v in(('l',la),('r',ra)):
        if len(v)==2: j[k+'e'],j[k+'w']=v
        else: j[k+'e']=P(j[k+'s'],v[0],UA*v[1]);j[k+'w']=P(j[k+'e'],v[2],FA*v[3])
    for k,(a,b,c,d),t in(('l',ll,toes[0]),('r',rl,toes[1])):
        j[k+'k']=P(j[k+'h'],a,TH*b);j[k+'a']=P(j[k+'k'],c,SH*d);j[k+'t']=P(j[k+'a'],t,.05)
    return dict(j=j,front=front.split(),back=back,hair=hair,turn=turn,skirt=skirt,tilt=lean*.6+head[0]*300)
exec(open(os.path.join(HERE,'poses_def.py')).read())
OX,OY,W,H=1100,1250,2200,1600
T=lambda p:np.array([OX+p[0]*R,OY-p[1]*R])
def limb(ps,ws):
    m=np.zeros((H,W),np.uint8);ps=[T(p) for p in ps]
    for i in range(len(ps)-1):
        a,b=ps[i],ps[i+1];d=b-a;n=np.array([-d[1],d[0]])/(np.linalg.norm(d)+1e-6)
        q=np.array([a+n*ws[i]*R,b+n*ws[i+1]*R,b-n*ws[i+1]*R,a-n*ws[i]*R]);cv2.fillConvexPoly(m,q.round().astype(int),255)
    for p,w in zip(ps,ws): cv2.circle(m,tuple(int(v) for v in p),int(w*R),255,-1)
    return m
def poly(ps): m=np.zeros((H,W),np.uint8);cv2.fillPoly(m,[np.array([T(p) for p in ps]).round().astype(int)],255);return m
def soft(m,s): return ((cv2.GaussianBlur(m,(0,0),s*R)>127)*255).astype(np.uint8)
def mid(a,b,t): return (a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t)
def parts(f):
    j=f['j'];o={}
    for k in 'lr':
        e,w=np.array(j[k+'e']),np.array(j[k+'w']);d=(w-e)/(np.linalg.norm(w-e)+1e-6);h=w+d*.035
        o[k+'a']=soft(cv2.max(limb([mid(j[k+'s'],j['neck'],.12),j[k+'e'],j[k+'w']],[.031,.0235,.0155]),limb([w,h],[.0165,.0145])),.006)
        o[k+'f']=soft(cv2.max(limb([j[k+'e'],j[k+'w']],[.0235,.0155]),limb([w,h],[.0165,.0145])),.006)
        o[k+'l']=soft(cv2.max(limb([j[k+'h'],mid(j[k+'h'],j[k+'k'],.45),j[k+'k'],mid(j[k+'k'],j[k+'a'],.35),j[k+'a']],[.054,.046,.031,.031,.019]),limb([j[k+'a'],j[k+'t']],[.021,.016])),.006)
    ls,rs,lh,rh,n=j['ls'],j['rs'],j['lh'],j['rh'],j['neck']
    ax=np.array(mid(lh,rh,.5));up=np.array(n)-ax
    side=np.array([up[1],-up[0]])/np.linalg.norm(up)
    tu=max(f['turn'],.62)
    def at(t,w): c=ax+up*t;return [tuple(c-side*w*tu),tuple(c+side*w*tu)]
    rows=[at(-.02,.098),at(.12,.095),at(.42,.07),at(.75,.09)]
    t=poly([r[0] for r in rows]+[ls,(n[0]-.03,n[1]+.032),(n[0]+.03,n[1]+.032),rs]+[r[1] for r in rows[::-1]])
    t=cv2.max(t,limb([ls,n,rs],[.024,.03,.024]));t=cv2.max(t,limb([n,j['head']],[.026,.023]))
    if f['skirt']:
        k1,k2=j['lk'],j['rk'];q=f['skirt']
        a,b=mid(lh,k1,q),mid(rh,k2,q);t=cv2.max(t,poly([at(.36,.072)[0],at(0,.1)[0],(a[0]-.075,a[1]),(b[0]+.075,b[1]),at(0,.1)[1],at(.36,.072)[1]]))
    o['t']=soft(t,.008)
    h=j['head'];m=np.zeros((H,W),np.uint8);c=T(h)
    cv2.ellipse(m,(int(c[0]),int(c[1])),(int(.044*R),int(.06*R)),f['tilt'],0,360,255,-1);o['h']=m
    if f['hair']==1: 
        a=1 if h[0]<=n[0] else -1
        o['hair']=soft(cv2.max(cv2.max(limb([(h[0],h[1]+.015),(h[0],h[1]-.01)],[.055,.052]),limb([(h[0]+a*.03,h[1]),(h[0]+a*.043,h[1]-.07),(h[0]+a*.05,h[1]-.15)],[.026,.024,.013])),limb([(h[0]-a*.032,h[1]),(h[0]-a*.04,h[1]-.07)],[.022,.014])),.006)
    elif f['hair']==2: o['hair']=soft(cv2.max(limb([(h[0],h[1]+.012),(h[0],h[1]+.0)],[.054,.05]),limb([(h[0]+.004,h[1]+.082),(h[0]+.004,h[1]+.082)],[.026,.026])),.005)
    else: o['hair']=soft(limb([(h[0],h[1]+.017),(h[0],h[1]+.01)],[.051,.049]),.005)
    return o
def line(c): # pixel contour to body units, simplified
    c=cv2.approxPolyDP(c,.0013*R,True)[:,0]
    return [(round((x-OX)/R,3),round((OY-y)/R,3)) for x,y in c]
def shape(f):
    o=parts(f);whole=np.zeros((H,W),np.uint8)
    for m in o.values(): whole=cv2.max(whole,m)
    whole=soft(whole,.0045)
    out=[line(c) for c in cv2.findContours(whole,cv2.RETR_CCOMP,cv2.CHAIN_APPROX_NONE)[0] if cv2.contourArea(c)>.0009*R*R]
    inside=cv2.erode(whole,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(17,17)))
    lines=[]
    def inner(m,mask):
        for c in cv2.findContours(m,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE)[0]:
            c=c[:,0];ok=mask[c[:,1],c[:,0]]>0
            if ok.all(): lines.append(line(c[:,None])+[line(c[:,None])[0]]);continue
            if not ok.any(): continue
            s=int(np.argmin(ok));c=np.roll(c,-s,0);ok=np.roll(ok,-s)
            i=0
            while i<len(c):
                if ok[i]:
                    k=i
                    while k<len(c) and ok[k]: k+=1
                    if k-i>.03*R:
                        seg=cv2.approxPolyDP(c[i:k,None],.0013*R,False)[:,0];lines.append([(round((x-OX)/R,3),round((OY-y)/R,3)) for x,y in seg])
                    i=k
                else: i+=1
    j=f['j']
    cover=np.zeros((H,W),np.uint8)
    def near(p,r):
        m=np.full((H,W),255,np.uint8);c=T(p);cv2.circle(m,(int(c[0]),int(c[1])),int(r*R),0,-1);return m
    if f['back']: pass
    else: inner(o['h'],cv2.min(inside,255-cv2.dilate(np.maximum.reduce([o[k] for k in f['front'] if k[1]=='a']+[cover]),np.ones((3,3)))))
    for k in ('la','ra','ll','rl'):
        if k in f['front']:
            hide=[o[x] for x in f['front'][f['front'].index(k)+1:]]
            m=cv2.min(inside,near(j[k[0]+('s' if k[1]=='a' else 'h')],.05 if k[1]=='a' else .062))
            for x in hide: m=cv2.min(m,255-x)
            if k[1]=='l': inner(o[k],m)
            else:
                inner(o[k[0]+'f'],cv2.min(m,near(j[k[0]+'e'],.03)))
                inner(o[k],cv2.min(m,255-cv2.dilate(o[k[0]+'f'],np.ones((9,9)))))
    return out,lines
if __name__=='__main__':
    tiles=[];data=[]
    for name,figs,props,(s,foot) in POSES:
        img=np.full((400,300,3),70,np.uint8);sc=s*400
        for pr in props: cv2.polylines(img,[np.array([(150+x*sc,foot*400-y*sc) for x,y in pr],int)],False,(120,170,255),1,16)
        d=[]
        for dx,f in figs:
            out,lines=shape(f);d.append(dict(dx=dx,out=out,lines=lines,j=f['j']))
            q=lambda ps:(np.array([(150+(x+dx)*sc,foot*400-y*sc) for x,y in ps])*16).round().astype(int)
            lay=img.copy();cv2.fillPoly(lay,[q(o) for o in out],(190,190,190),16,4);img=cv2.addWeighted(lay,.45,img,.55,0)
            for o in out: cv2.polylines(img,[q(o)],True,(255,255,255),2,16,4)
            for l in lines: cv2.polylines(img,[q(l)],False,(255,255,255),1,16,4)
        data.append((name,d,props,s,foot))
        cv2.putText(img,name,(6,392),0,.5,(0,220,255),1,16);tiles.append(img)
    f=lambda ps:' '.join('%g,%g'%tuple(q) for q in ps)
    o=[]
    for name,d,props,s,foot in data:
        o.append(f'pose {name} {s} {foot}')
        for g in d:
            o+=[f"figure {g['dx']}",'joints '+' '.join('%.3f,%.3f'%tuple(g['j'][k]) for k in ('ls','rs','le','re','lw','rw','lh','rh','lk','rk','la','ra','head'))]
            o+=['edge '+f(q) for q in g['out']]+['line '+f(q) for q in g['lines']]
        o+=['prop '+f(q) for q in props]
    open(os.path.join(HERE,'../app/src/main/assets/poses.txt'),'w').write('\n'.join(o)+'\n')
    # With a file name, also a sheet to look at.
    if len(sys.argv)<2: sys.exit()
    while len(tiles)%8: tiles.append(tiles[0]*0)
    cv2.imwrite(sys.argv[1],np.vstack([np.hstack([cv2.copyMakeBorder(t,1,1,1,1,0) for t in tiles[i:i+8]]) for i in range(0,len(tiles),8)]))
