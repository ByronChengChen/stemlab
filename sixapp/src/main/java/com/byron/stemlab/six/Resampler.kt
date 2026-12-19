package com.byron.stemlab.six

/** Continuous phase across codec buffers; endpoint hold supplies exact rounded duration. */
class Resampler(private val rate:Int,private val emit:(Float,Float)->Unit) {
 init { require(rate>0) }
 private var input=0L
 private var output=0L
 private var left=0f
 private var right=0f
 fun add(l:Float,r:Float){
  require(l.isFinite()&&r.isFinite())
  if(input==0L){left=l;right=r}
  while(output*rate<=input*44100L){
   val t=(output*rate/44100.0-(input-1)).coerceIn(0.0,1.0).toFloat()
   emit(left+(l-left)*t,right+(r-right)*t);output++
  }
  left=l;right=r;input++
 }
 fun finish(){val target=(input*44100L+rate/2)/rate;while(output<target){emit(left,right);output++}}
}
