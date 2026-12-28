# diff.py OLD NEW : every photo whose class got worse between two result files, and every name that differs only in spaces or punctuation
import sys,json
from score import *
def rank(c): return 2 if c.startswith('right') else 1 if c=='missing' else 0
if __name__=='__main__':
    a,b=load([sys.argv[1]]),load([sys.argv[2]]); A,B=score(a),score(b)
    for f,i in(('name',1),('total',4),('date',2)):
        ch=[k for k in A if a[k][i]!=b[k][i]]; up=[k for k in ch if rank(B[k][f])>rank(A[k][f])]; dn=[k for k in ch if rank(B[k][f])<rank(A[k][f])]
        r2w=[k for k in dn if A[k][f].startswith('right')]
        print(f'{f}: changed {len(ch)}, better {len(up)}, worse {len(dn)}, of these right before {len(r2w)}, neither {len(ch)-len(up)-len(dn)}')
        for k in dn: print('  ',k[:40],'|',repr(a[k][i])[:50],'->',repr(b[k][i])[:50],'| answer',repr(T[k][f])[:45],T[k][f+'_ok'][:2],'|',A[k][f],'->',B[k][f])
    same=[k for k in A if a[k][1]!=b[k][1] and zz(a[k][1])==zz(b[k][1])]
    print(f'name: other spaces or punctuation only {len(same)}')
    for k in same: print('  ',k[:40],'|',repr(a[k][1])[:50],'->',repr(b[k][1])[:50],'| answer',repr(T[k]['name'])[:45])
