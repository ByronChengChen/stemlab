package com.byron.stemlab.six;

/** Android elapsedRealtime includes suspend, uptimeMillis excludes it. */
public final class SampleGap {
    private long lastBoot=-1,lastUp=-1;
    public synchronized void reset(){lastBoot=lastUp=-1;}
    public synchronized String sample(long boot,long up){
        boolean valid=lastBoot>=0 && boot>=lastBoot && up>=lastUp;
        long span=valid?boot-lastBoot:-1, awake=valid?up-lastUp:-1;
        lastBoot=boot; lastUp=up;
        return "gap_ms="+span+" awake_ms="+awake+" sleep_ms="+(valid?Math.max(0,span-awake):-1);
    }
}
