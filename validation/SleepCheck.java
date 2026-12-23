package com.byron.stemlab.six;
public class SleepCheck {
 public static void main(String[] args){
  SampleGap g=new SampleGap();
  assert g.sample(498966641,358079259).contains("sleep_ms=-1");
  assert g.sample(499177813,358154100).equals("gap_ms=211172 awake_ms=74841 sleep_ms=136331");
  assert g.sample(499182813,358159100).endsWith("sleep_ms=0");
  g.reset(); assert g.sample(100,50).contains("sleep_ms=-1");
  System.out.println("sleep gap replay and reset OK");
 }
}
