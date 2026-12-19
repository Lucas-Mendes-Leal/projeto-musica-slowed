"""N4.9: quanto trabalho um app dá ao processador do celular, pelo cabo.

    python tools/native-bench/cpu_work.py <segundos> '<padrão dos processos, como no grep -E>' [--adb <adb>]

"tempo" é a conta de sempre (% de um núcleo). Ela engana: com menos trabalho, o Android baixa a velocidade do
núcleo e o tempo quase não muda. "trabalho" = tempo × velocidade × força do núcleo, onde 100 % é um núcleo
grande (A75) no máximo. Os números dos núcleos são do moto g05; para outro celular, ver
/sys/devices/system/cpu/cpu*/cpu_capacity e cpuinfo_max_freq.
"""
import re
import subprocess
import sys
from collections import defaultdict

SCRIPT = r"""PIDS=$(ps -A -o PID,NAME | grep -E "$2" | while read a b; do echo $a; done)
snap() { echo "U $(cut -d' ' -f1 /proc/uptime)"; for p in $PIDS; do echo "P $p $(tr '\0' ' ' < /proc/$p/cmdline | cut -c1-60)"; grep -H "" /proc/$p/task/*/comm /proc/$p/task/*/time_in_state 2>/dev/null; done; }
snap > /data/local/tmp/a.txt; sleep $1; snap > /data/local/tmp/b.txt; cat /data/local/tmp/a.txt; echo ====; cat /data/local/tmp/b.txt; rm /data/local/tmp/a.txt /data/local/tmp/b.txt
"""
args = sys.argv[1:]
adb = args.pop(args.index('--adb') + 1) if '--adb' in args else 'adb'
args = [a for a in args if a != '--adb']
run = subprocess.run([adb, 'shell', 'sh', '-s', args[0], f"'{args[1]}'"], input=SCRIPT.encode(), stdout=subprocess.PIPE, check=True)
out = run.stdout.decode('utf8', 'replace')
sys.stdout.reconfigure(encoding='utf8')
CAP = {'cpu0': (1700000, 495 / 1024), 'cpu6': (2000000, 1.0)}


def rd(s):
    up=0; names={}; comm={}; t=defaultdict(float); w=defaultdict(float); cl={}
    for l in s.split('\n'):
        l=l.strip('\r')
        if l.startswith('U '): up=float(l[2:])
        elif l.startswith('P '): _,p,n=l.split(' ',2); names[p]=n
        else:
            m=re.match(r'/proc/(\d+)/task/(\d+)/(comm|time_in_state):(.*)',l)
            if not m: continue
            p,th,k,v=m.groups()
            if k=='comm': comm[p,th]=v
            elif v.startswith('cpu'): cl[p,th]=v
            else:
                f,n=v.split(); mf,c=CAP[cl[p,th]]; t[p,th]+=int(n); w[p,th]+=int(n)*int(f)/mf*c
    return up,names,comm,t,w
a,b=[rd(x) for x in out.split('====')]
dt=b[0]-a[0]; T=defaultdict(float); W=defaultdict(float); th=defaultdict(lambda:[0,0])
for k in b[3]:
    d=b[3][k]-a[3].get(k,0); e=b[4][k]-a[4].get(k,0); T[k[0]]+=d/dt; W[k[0]]+=e/dt
    q=th[k[0],b[2].get(k,'?')]; q[0]+=d/dt; q[1]+=e/dt
print(f'{dt:.1f}s      tempo  trabalho')
for p,n in b[1].items(): print(f'          {T[p]:5.1f}%  {W[p]:5.1f}%  {n}')
for (p,n),q in sorted(th.items(),key=lambda x:-x[1][1])[:8]: print(f'            {q[0]:5.1f}%  {q[1]:5.1f}%  · {n}')
