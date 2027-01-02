exec(open('sim2.py').read().split("for variant in (0,1,2):")[0])
def cd(a,b): return float(np.abs(a-b).max())
for kind in ['dark','wood','white']:
    base,_=scene(page(1),kind,noise=3); q0=find_quad2(base,2)
    ns=[];sh=[];mv=[]
    for i in range(10):
        j,_=scene(page(1),kind,noise=3); q=find_quad2(j,2); ns.append(None if q is None or q0 is None else round(cd(q0,q),1))
        j,_=scene(page(1),kind,noise=3,shift=(1,1)); q=find_quad2(j,2); sh.append(None if q is None or q0 is None else round(cd(q0,q),1))
        j,_=scene(page(1),kind,noise=3,shift=(12,9),rot=4); q=find_quad2(j,2); mv.append(None if q is None or q0 is None else round(cd(q0,q),1))
    print(kind,'noise',ns[:6],'shift1',sh[:6],'moving',mv[:4])
