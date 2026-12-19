import array, hashlib, http.client, json, math, os, shutil, struct, subprocess as sp, sys, tempfile, time
from pathlib import Path as P

os.environ.update(XDG_RUNTIME_DIR=f'/run/user/{os.getuid()}', OMP_NUM_THREADS='2', OMP_THREAD_LIMIT='2', MALLOC_ARENA_MAX='2', MALLOC_MMAP_THRESHOLD_='131072')
cg = P('/sys/fs/cgroup') / P('/proc/self/cgroup').read_text().split('0::')[-1].strip().lstrip('/')
def value(name):
    return (cg/name).read_text().strip()
def require(ok, why):
    if not ok:
        raise RuntimeError(why)
def cpu():
    return int(value('cpu.stat').splitlines()[0].split()[1])/1e6

def health(start=False):
    available = int(P('/proc/meminfo').read_text().split('MemAvailable:')[1].split()[0])//1024
    pressure = [float(P('/proc/pressure', k).read_text().split('avg10=')[1].split()[0]) for k in ('cpu','memory','io')]
    require(available >= (2568 if start else 768), f'low available memory: {available} MiB')
    require(all(v < limit for v, limit in zip(pressure, (35,1,5))), f'pressure: {pressure}')
    require(shutil.disk_usage('.').free > 5*2**30, 'low disk')
    events = dict(line.split() for line in value('memory.events').splitlines())
    require(events['oom']=='0' and events['oom_kill']=='0', 'OOM')
    for opts in (['--user','hermes-gateway'],['caddy','openlist']):
        status = sp.check_output(['systemctl',*opts[:1],'is-active',*opts[1:]] if opts[0]=='--user' else ['systemctl','is-active',*opts],timeout=3)
        require(all(x==b'active' for x in status.split()), 'service unavailable')
    conn = http.client.HTTPConnection('127.0.0.1',5244,timeout=2)
    conn.request('GET','/')
    require(conn.getresponse().status==200,'OpenList failed')
    conn.close()
    return available

def job(src):
    require(len(os.sched_getaffinity(0))==4 and value('cpu.max')=='31000 20000' and value('memory.max')=='1887436800' and value('memory.swap.max')=='0','unexpected budget')
    print('limits',value('cpu.max'),value('memory.max'),value('memory.swap.max'),'available',health(True))
    print('initial peak',value('memory.peak'))
    with open('model.bin','rb') as f:
        require(hashlib.file_digest(f,'sha256').hexdigest()=='09704f4ceae204e56e77d5eefd6ac71d7275be81fd507e6913371d59abcee856','model mismatch')
    bench = src=='--benchmark'
    opts = ['-stream_loop','-1'] if bench else []
    path = 'fixture.wav' if bench else src
    require(P(path).is_file() and P(path).stat().st_size<=128*2**20,'input too large')
    with tempfile.TemporaryDirectory(dir='.') as td:
        out = P(td)/'results'
        wav = P(td)/'input.wav'
        with wav.open('wb') as f:
            f.write(bytes(44))
            sp.run(['ffmpeg','-nostdin','-v','error','-threads','1','-protocol_whitelist','file,pipe',*opts,'-i',path,'-t','23.4' if bench else '301','-map','0:a:0','-ar','44100','-ac','2','-f','f32le','pipe:1'],stdout=f,check=True,timeout=45)
            size = f.tell()-44
            require(0<size<=300*352800 and size%8==0,'accepts up to 300 seconds')
            f.seek(0)
            f.write(struct.pack('<4sI4s4sIHHIIHH4sI',b'RIFF',36+size,b'WAVE',b'fmt ',16,3,2,44100,352800,8,32,b'data',size))
        start=time.monotonic(); before=cpu(); low=health()
        with (P(td)/'progress').open('w') as log:
            p=sp.Popen(['./stream','model.bin',wav,out],stdout=log,stderr=log)
            try:
                while p.poll() is None:
                    try: p.wait(timeout=3)
                    except sp.TimeoutExpired: low=min(low,health())
                require(p.returncode==0, f'engine exited {p.returncode}')
            finally:
                if p.poll() is None:
                    p.kill();p.wait()
        elapsed=time.monotonic()-start
        report: dict = dict(seconds=size/352800,elapsed=elapsed,cpu_seconds=cpu()-before,min_available=low,tracks=[])
        for i,name in enumerate('drums bass other vocals guitar piano'.split()):
            file=out/f'target_{i}_{name}.wav'
            require(file.stat().st_size==size+44,'frame alignment')
            peak=0
            with file.open('rb') as f:
                h=f.read(44)
                require(h[:4]==b'RIFF' and struct.unpack_from('<HHI',h,20)==(3,2,44100) and h[36:40]==b'data','format')
                while chunk:=f.read(131072):
                    samples=array.array('f',chunk)
                    require(all(map(math.isfinite,samples)),'invalid output')
                    peak=max(peak,max(map(abs,samples)))
            require(not bench or peak>0,'empty track')
            report['tracks'].append([name,size//8,peak])
            health()
        report.update(peak_bytes=int(value('memory.peak')),events=value('memory.events'),after=health())
        print(json.dumps(report))
        if not bench:
            (out/'report.json').write_text(json.dumps(report))
            dest=P('result-'+os.urandom(8).hex());out.rename(dest);print(dest.resolve())

if __name__=='__main__': job(sys.argv[1])
