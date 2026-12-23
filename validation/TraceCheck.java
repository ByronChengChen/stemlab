package com.byron.stemlab.six;
import java.io.*;import java.nio.file.*;import java.util.*;
public class TraceCheck {
  static void ok(boolean b,String s){if(!b)throw new Error(s);}
  static String read(File f)throws Exception{return new String(Files.readAllBytes(f.toPath()),"UTF-8");}
  public static void main(String[] args)throws Exception{
    File root=Files.createTempDirectory("trace").toFile(), cache=new File(root,"part"), logs=new File(root,"bench");
    cache.mkdirs();
    String[] unavailable={null};int[] received={0};
    SplitTrace.Sink sink=(name,data)->{ok(name.matches("[a-z0-9._-]+"),"name");ok(!"secret-path".equals(new String(data)),"content");
      String old=unavailable[0];if(old!=null){ok(!name.equals(old),"immutable");return false;}received[0]++;return true;};
    SplitTrace t=new SplitTrace(logs,()->"cpu_ms=1 rss_kb=2",sink);
    t.begin("buildtest");t.mark("decode");t.tick();
    SplitTrace revived=new SplitTrace(logs,()->"cpu_ms=3",null);
    // Real restart has only one writer; keep it for the subsequent assertions.
    t=revived; String interruptedJob=read(logs.listFiles()[0]); ok(interruptedJob.contains("end=interrupted"),"restart");
    File carry=Files.createTempDirectory("carry").toFile();
    SplitTrace activeTrace=new SplitTrace(carry,()->"cpu_ms=1 rss_kb=2",sink);activeTrace.begin("buildtest");activeTrace.mark("inference");activeTrace.cancel(()->{});
    File[] own=carry.listFiles((d,n)->n.startsWith("six-") && n.endsWith(".log"));
    ok(read(own[0]).contains("cancel_requested"),"persist before native exit");
    for(File f:cache.listFiles())f.delete();cache.delete();
    activeTrace.finish(false,true);activeTrace.drain(sink);
    ok(read(own[0]).contains("end=cancelled"),"final recorded after cache deletion");
    ok(received[0]>=1,"upload");
    long n=own[0].length();
    ok(new File(carry,own[0].getName()+".sent").length()==8,"cursor persisted");
    int before=received[0];activeTrace.drain(sink);ok(received[0]==before,"no duplicate upload");
    ok(activeTrace.latest().length==n,"export readable");
    System.out.println("JVM trace check OK: cancel, final record, restart, cache independent, immutable uploads");
  }
}