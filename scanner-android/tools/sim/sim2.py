exec(open('sim.py').read().split("res={}")[0])
def find_quad2(gray, variant):
    total=gray.shape[0]*gray.shape[1]
    blur=cv2.GaussianBlur(gray,(5,5),0)
    masks=[]
    lo,hi=(40,120) if variant<1 else (15,45)
    e=cv2.Canny(blur,lo,hi); e=cv2.dilate(e,cv2.getStructuringElement(cv2.MORPH_RECT,(5,5))); masks.append(e)
    _,o=cv2.threshold(blur,0,255,cv2.THRESH_BINARY+cv2.THRESH_OTSU)
    o=cv2.morphologyEx(o,cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_RECT,(9,9))); masks.append(o)
    if variant>=2:
        # 밝은 영역(종이)만: 큰 블러 대비 더 밝은 곳
        bgm=cv2.GaussianBlur(gray,(0,0),40)
        d=cv2.subtract(blur,bgm); _,t=cv2.threshold(d,8,255,cv2.THRESH_BINARY)
        t=cv2.morphologyEx(t,cv2.MORPH_CLOSE,cv2.getStructuringElement(cv2.MORPH_RECT,(15,15))); masks.append(t)
    best=None;ba=total*0.2
    for m in masks:
        cs,_=cv2.findContours(m.copy(),cv2.RETR_LIST,cv2.CHAIN_APPROX_SIMPLE)
        for c in cs:
            a=cv2.contourArea(c)
            if a<ba or a>total*0.97: continue
            ap=cv2.approxPolyDP(c,0.02*cv2.arcLength(c,True),True)
            if len(ap)==4 and cv2.isContourConvex(ap): best=order(ap);ba=a
    return best
for variant in (0,1,2):
  for kind in ['dark','wood','white','mid']:
    hit=n=0; miss=[]
    for tilt in (-1,0,1):
      for rot in (-8,0,6):
        for scale in (0.6,0.8,0.95):
          img,true=scene(page(1),kind,tilt,rot,scale); n+=1
          q=find_quad2(img,variant)
          if q is not None and np.abs(order(true)-q).max()<12: hit+=1
          else: miss.append((tilt,rot,scale, None if q is None else round(float(np.abs(order(true)-q).max()))))
    print(variant,kind,hit,'/',n, miss[:6])
