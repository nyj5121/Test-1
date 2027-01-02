import cv2, numpy as np, random
rng=np.random.default_rng(1); random.seed(1)
W,H=320,240*1  # analysis frame is 320 wide; phone portrait => 320x~427
H=427
def order(p):
    p=np.array(p,float).reshape(-1,2)
    s=p.sum(1); d=p[:,0]-p[:,1]
    return np.array([p[s.argmin()],p[d.argmax()],p[s.argmax()],p[d.argmin()]])
def find_quad(gray):
    total=gray.shape[0]*gray.shape[1]
    blur=cv2.GaussianBlur(gray,(5,5),0)
    e=cv2.Canny(blur,40,120); e=cv2.dilate(e,cv2.getStructuringElement(cv2.MORPH_RECT,(5,5)))
    _,o=cv2.threshold(blur,0,255,cv2.THRESH_BINARY+cv2.THRESH_OTSU)
    o=cv2.morphologyEx(o,cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_RECT,(9,9)))
    best=None;ba=total*0.2
    for m in (e,o):
        cs,_=cv2.findContours(m.copy(),cv2.RETR_LIST,cv2.CHAIN_APPROX_SIMPLE)
        for c in cs:
            a=cv2.contourArea(c)
            if a<ba: continue
            ap=cv2.approxPolyDP(c,0.02*cv2.arcLength(c,True),True)
            if len(ap)==4 and cv2.isContourConvex(ap):
                if a>total*0.97: continue
                best=order(ap);ba=a
    return best
def sig(gray,q):
    if q is not None:
        M=cv2.getPerspectiveTransform(q.astype(np.float32),np.float32([[0,0],[47,0],[47,63],[0,63]]))
        return cv2.warpPerspective(gray,M,(48,64),flags=cv2.INTER_CUBIC)
    return cv2.resize(gray,(48,64),interpolation=cv2.INTER_AREA)
def diff(a,b): return float(np.abs(a.astype(int)-b.astype(int)).mean())
def page(seed,lined=True):
    r=np.random.default_rng(seed); img=np.full((560,400),245,np.uint8)
    y=40
    while y<520:
        x=30
        while x<360:
            w=int(r.integers(15,70)); 
            if x+w<370: cv2.rectangle(img,(x,y),(x+w,y+8),int(r.integers(20,90)),-1)
            x+=w+int(r.integers(8,18))
        y+=22
    return img
def bg(kind):
    if kind=='dark': b=np.full((H,W),60,np.uint8)
    elif kind=='wood': b=np.full((H,W),150,np.uint8)
    elif kind=='white': b=np.full((H,W),225,np.uint8)   # white desk, low contrast
    else: b=np.full((H,W),110,np.uint8)
    n=rng.normal(0,6,(H,W)); b=np.clip(b+n,0,255).astype(np.uint8)
    return cv2.GaussianBlur(b,(3,3),0)
def scene(pg,kind,tilt=0.0,rot=0,scale=0.8,shift=(0,0),light=1.0,noise=2):
    b=bg(kind)
    w=W*scale; h=w*1.41
    if h>H*0.95: h=H*0.95; w=h/1.41
    cx,cy=W/2+shift[0],H/2+shift[1]
    src=np.float32([[0,0],[399,0],[399,559],[0,559]])
    t=tilt
    dst=np.float32([[cx-w/2+t*w*.1,cy-h/2],[cx+w/2-t*w*.1,cy-h/2],[cx+w/2+t*w*.05,cy+h/2],[cx-w/2-t*w*.05,cy+h/2]])
    R=cv2.getRotationMatrix2D((cx,cy),rot,1.0)
    dst=cv2.transform(dst.reshape(-1,1,2),R).reshape(-1,2).astype(np.float32)
    M=cv2.getPerspectiveTransform(src,dst)
    warped=cv2.warpPerspective(pg,M,(W,H),flags=cv2.INTER_LINEAR,borderValue=0)
    mask=cv2.warpPerspective(np.full_like(pg,255),M,(W,H))
    out=np.where(mask>127,warped,b).astype(np.float32)*light
    out+=rng.normal(0,noise,out.shape)
    return np.clip(out,0,255).astype(np.uint8),dst
res={}
for kind in ['dark','wood','white','mid']:
  hit=0;err=[];n=0
  for tilt in (-1,0,1):
    for rot in (-8,0,6):
      for scale in (0.6,0.8,0.95):
        img,true=scene(page(1),kind,tilt,rot,scale)
        q=find_quad(img);n+=1
        if q is not None:
            e=np.abs(order(true)-q).max(); 
            if e<12: hit+=1
            err.append(e)
  print(kind,'quad ok %d/%d'%(hit,n),'found',len(err))
# page change detection
print('--- signature diffs (threshold 14)')
for kind in ['dark','wood','white','mid']:
    base,_=scene(page(1),kind)
    q0=find_quad(base); s0=sig(base,q0)
    same=[];diffp=[]
    for i in range(8):
        j,_=scene(page(1),kind,0,rng.integers(-3,4),0.8,(rng.integers(-5,6),rng.integers(-5,6)),light=rng.uniform(0.9,1.05))
        q=find_quad(j); 
        if q is None: same.append(None); continue
        same.append(diff(s0,sig(j,q)))
    for sd in (2,3,4,5,6,7):
        j,_=scene(page(sd),kind)
        q=find_quad(j)
        diffp.append(None if q is None else diff(s0,sig(j,q)))
    f=lambda L:[('NA' if x is None else round(x,1)) for x in L]
    print(kind,'same-page jitter',f(same),'| new page',f(diffp))
