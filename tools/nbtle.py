import struct
def parse(b):
    p=[0]
    def rd(fmt):
        s=struct.calcsize(fmt); v=struct.unpack_from('<'+fmt,b,p[0]); p[0]+=s; return v[0]
    def rstr():
        n=rd('H'); s=b[p[0]:p[0]+n].decode('utf-8','replace'); p[0]+=n; return s
    def payload(t):
        if t==1: return rd('b')
        if t==2: return rd('h')
        if t==3: return rd('i')
        if t==4: return rd('q')
        if t==5: return rd('f')
        if t==6: return rd('d')
        if t==7:
            n=rd('i'); v=b[p[0]:p[0]+n]; p[0]+=n; return list(v)
        if t==8: return rstr()
        if t==9:
            tt=rd('b'); n=rd('i'); return [payload(tt) for _ in range(n)]
        if t==10:
            d={}
            while True:
                tt=rd('b')
                if tt==0: break
                k=rstr(); d[k]=payload(tt)
            return d
        if t==11:
            n=rd('i'); return [rd('i') for _ in range(n)]
        if t==12:
            n=rd('i'); return [rd('q') for _ in range(n)]
    t=rd('b'); rstr(); return payload(t)
