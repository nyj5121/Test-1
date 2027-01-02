exec(open('sim2.py').read().split("for variant in (0,1,2):")[0])
def sig2(gray,q):
    if q is None: g=cv2.resize(gray,(48,64),interpolation=cv2.INTER_AREA)
    else:
        # 안쪽 8% 여백만 본다(모서리 오차 무시)
        M=cv2.getPerspectiveTransform(q.astype(np.float32),np.float32([[0,0],[99,0],[99,127],[0,127]]))
        g=cv2.warpPerspective(gray,M,(100,128),flags=cv2.INTER_CUBIC)[10:118,8:92]
        g=cv2.resize(g,(42,54),interpolation=cv2.INTER_AREA)
    g=cv2.GaussianBlur(g,(0,0),1.5).astype(np.float32)
    g=(g-g.mean())/(g.std()+1e-3)
    return g
def d2(a,b): return float(np.abs(a-b).mean())
for kind in ['dark','wood','mid','white']:
    base,_=scene(page(1),kind); q0=find_quad2(base,2); s0=sig2(base,q0)
    same=[];new=[]
    for i in range(12):
        j,_=scene(page(1),kind,rng.uniform(-1,1),rng.integers(-5,6),rng.uniform(.7,.85),(rng.integers(-8,9),rng.integers(-8,9)),light=rng.uniform(0.85,1.05))
        same.append(d2(s0,sig2(j,find_quad2(j,2))))
    for sd in range(2,14):
        j,_=scene(page(sd),kind,rng.uniform(-1,1),rng.integers(-5,6),rng.uniform(.7,.85),(rng.integers(-8,9),rng.integers(-8,9)))
        new.append(d2(s0,sig2(j,find_quad2(j,2))))
    print(kind,'same max %.2f'%max(same),'new min %.2f'%min(new),'| same',np.round(sorted(same)[-3:],2),'new',np.round(sorted(new)[:3],2))
