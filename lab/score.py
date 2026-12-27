# score.py RESULT... : counts the right values against the answers, every letter; usage: score.py <file> [<file>...]  (one version may be split over files)
import json,re,sys,unicodedata
from collections import Counter,defaultdict
import os; D=os.environ.get('RECEIPT_PHOTOS','/home/user/receipt-photos')+'/'  # the checkout with the answers
T=json.load(open(D+'truth.json'))
def load(fs):
    R={}
    for f in fs:
        for l in open(f,encoding='utf8').read().split('\n'):
            p=l.split('\x01')
            if len(p)>5: R[p[0]]=p
    return R
zz=lambda s:re.sub(r'[\W_]','',s.casefold())
na=lambda s:zz(''.join(c for c in unicodedata.normalize('NFD',s) if not unicodedata.combining(c)))
def lev(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(p[j]+1,q[-1]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
def name(v,t):
    if 'name' in t['unsure']: return 'not scored'
    F=[x for x in [t['name'],*t['name_ok']] if zz(x)]
    if not F: return 'right: none printed, none shown' if not v else 'wrong: shown, none printed'
    if not v: return 'missing'
    z=zz(v)
    if z==zz(t['name']): return 'right'
    if any(z==zz(x) for x in F): return 'right: other printed form'
    if any(na(v)==na(x) for x in F): return 'right but for an accent'
    d=min(lev(z,zz(x)) for x in F)
    if d<=2 and d*3<=len(z): return 'wrong: 1-2 letters off'
    if any(z in zz(x) for x in F) and len(z)>2: return 'part of the name'
    if any(zz(x) in z for x in F if len(zz(x))>2): return 'name with more around it'
    return 'wrong: other text' if d*3>len(z) else 'wrong: several letters off'
def total(v,t):
    if 'total' in t['unsure']: return 'not scored'
    F=[float(x.replace(',','')) for x in [t['total'],*t['total_ok']] if re.fullmatch(r'-?[\d,]*\.?\d+',x)]
    if not t['total']:
        if not v: return 'right: none printed, none shown'
        return 'right: other valid reading' if any(abs(float(v)-x)<.005 for x in F) else 'wrong: shown, none printed'
    if not v: return 'missing'
    if abs(float(v)-float(t['total'].replace(',','')))<.005: return 'right'
    if any(abs(float(v)-x)<.005 for x in F): return 'right: other valid reading'
    if any(abs(abs(float(v))-abs(x))<.005 for x in F): return 'wrong: sign'
    return 'wrong'
def date(v,t):
    if 'date' in t['unsure']: return 'not scored'
    if not t['date']:
        if not v: return 'right: none printed, none shown'
        return 'right: other valid reading' if v in t['date_ok'] else 'wrong: shown, none printed'
    if not v: return 'missing'
    if v==t['date']: return 'right'
    if v in t['date_ok']: return 'right: other valid reading'
    d=t['date']; return 'wrong: day and month swapped' if v[:4]==d[:4] and v[5:7]==d[8:] and v[8:]==d[5:7] else 'wrong'
def score(R): return {k:{'name':name(R[k][1],T[k]),'total':total(R[k][4],T[k]),'date':date(R[k][2],T[k]),'marked':(None,R[k][5]=='true',R[k][3]=='true')} for k in R if k in T}
if __name__=='__main__':
    R=load(sys.argv[1:]); S=score(R); print(len(R),'results,',len(S),'scored; no answer for',[k for k in R if k not in T],'; no result for',len([k for k in T if k not in R]))
    for f,m in(('name',0),('total',1),('date',2)):
        c=Counter(s[f] for s in S.values()); n=len(S)-c['not scored']; good=sum(v for k,v in c.items() if k.startswith('right'))
        print(f'{f}: right {good} of {n} = {100*good/n:.1f} %')
        for k,v in c.most_common(): print('   ',v,k, *( ['| marked ? :',sum(s['marked'][m] for s in S.values() if s[f]==k)] if m and not k.startswith('not') else []))
