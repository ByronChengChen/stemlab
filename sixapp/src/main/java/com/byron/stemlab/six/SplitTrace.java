package com.byron.stemlab.six;

import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** One writer per process. Network operations never hold the journal lock. */
public final class SplitTrace {
    public interface Sink { boolean put(String name, byte[] data) throws Exception; }
    private final File dir;
    private final Supplier<String> sample;
    private final Sink sink;
    private final ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor(r->{Thread x=new Thread(r,"trace-put");x.setDaemon(true);return x;});
    private final AtomicBoolean queued = new AtomicBoolean();
    private File active;
    private long start;
    private String stage;
    private static final int LIMIT = 1024 * 1024;
    public SplitTrace(File dir, Supplier<String> sample, Sink sink) {
        this.dir=dir; this.sample=sample; this.sink=sink;
        dir.mkdirs();
        for(File f: files()) {
            try {
                String text=new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                if(!text.contains(" end=")) append(f,"\nwall_ms="+System.currentTimeMillis()+" end=interrupted\n");
            } catch(IOException ignored) {}
        }
    }
    private File[] files() {
        File[] all=dir.listFiles((d,n)->n.endsWith(".log"));
        if(all==null) return new File[0];
        Arrays.sort(all, Comparator.comparingLong(File::lastModified).reversed());
        return all;
    }
    private static void append(File f,String line) throws IOException {
        try(FileOutputStream out=new FileOutputStream(f,true)) {
            out.write(line.getBytes(StandardCharsets.UTF_8)); out.getFD().sync();
        }
    }
    public synchronized String begin(String revision) {
        File[] all=files();
        for(int i=11;i<all.length;i++) if(all[i].delete()) cursor(all[i]).delete();
        String id=UUID.randomUUID().toString();
        active=new File(dir,"six-"+id+".log"); start=System.nanoTime(); stage="startup";
        record("job="+id+" build="+revision+" engine=4edae497 tile=2048 threads_max=2");
        upload(); return id;
    }
    private void record(String event) {
        if(active==null || active.length()>LIMIT && !event.startsWith("end=") && !event.equals("cancel_requested")) return;
        String metrics="metrics=unavailable";
        try { metrics=sample.get(); } catch(RuntimeException ignored) {}
        try {
            append(active,"wall_ms="+System.currentTimeMillis()+" elapsed_ms="+(System.nanoTime()-start)/1000000+
                " stage="+stage+" "+event+" "+metrics+"\n");
        } catch(IOException ignored) { /* Storage failure must not prevent cancellation. */ }
    }
    public synchronized void mark(String next) { stage=next; record("transition"); }
    public synchronized void tick() { if(active!=null) record("heartbeat"); }
    public synchronized void cancel(Runnable stop) {
        if(active!=null && !"stopping".equals(stage)) { record("cancel_requested"); stage="stopping"; upload(); }
        stop.run();
    }
    public synchronized void finish(boolean ok,boolean cancelled) {
        if(active==null) return;
        record("end="+(ok?"completed":cancelled?"cancelled":"failed")); active=null; upload();
    }
    private File cursor(File f) { return new File(dir,f.getName()+".sent"); }
    public void schedule() {
        Executors.newSingleThreadScheduledExecutor(r->{Thread x=new Thread(r,"trace-tick");x.setDaemon(true);return x;}).scheduleWithFixedDelay(this::tick,5,5,TimeUnit.SECONDS);
        if(sink!=null) net.scheduleWithFixedDelay(this::upload,1,30,TimeUnit.SECONDS);
    }
    private void upload() {
        if(sink!=null && queued.compareAndSet(false,true)) net.execute(()->{queued.set(false); drain(sink);});
    }
    public void drain(Sink target) {
        for(File f:files()) try {
            byte[] chunk; long offset;
            synchronized(this) {
                File pos=cursor(f);
                offset=pos.length()==8?new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(pos.toPath()))).readLong():0;
                if(offset<0 || offset>f.length()) offset=0;
                if(offset==f.length()) continue;
                try(RandomAccessFile in=new RandomAccessFile(f,"r")) {
                    in.seek(offset); chunk=new byte[(int)(in.length()-offset)]; in.readFully(chunk);
                }
            }
            long end=offset+chunk.length;
            if(!target.put(f.getName().replace(".log","-"+offset+"-"+end+".log"),chunk)) return;
            synchronized(this) {
                if(f.exists()) try(DataOutputStream out=new DataOutputStream(new FileOutputStream(cursor(f)))) { out.writeLong(end); }
            }
        } catch(Exception unavailable) { return; }
    }
    public synchronized byte[] latest() throws IOException {
        File[] list=files(); return list.length==0?new byte[0]:Files.readAllBytes(list[0].toPath());
    }
}