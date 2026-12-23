package com.byron.stemlab.six;
import java.nio.file.*;
public class TracePutCheck {
 public static void main(String[] a)throws Exception{
  String key=new String(Files.readAllBytes(Paths.get(a[0])),"UTF-8").trim();
  byte[] b="probe=stemlab-v7-transport-check\n".getBytes("UTF-8");
  boolean ok=new TracePut(key,a[1]).put("probe-v7.log",b);
  if(!ok) System.exit(2);System.out.println("public PUT accepted; verify stored bytes before deleting probe");
 }
}