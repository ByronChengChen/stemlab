package com.byron.stemlab.six
import org.junit.Assert.*
import org.junit.Test
class ResamplerTest {
 @Test fun identity(){val out=mutableListOf<Float>();val r=Resampler(44100){l,rr->out.add(l);out.add(rr)};r.add(.2f,-.2f);r.add(.7f,-.7f);r.finish();assertEquals(listOf(.2f,-.2f,.7f,-.7f),out)}
 @Test fun continuityAcrossInputCalls(){val out=mutableListOf<Float>();val r=Resampler(22050){l,_->out.add(l)};r.add(0f,0f);r.add(1f,1f);r.finish();assertEquals(listOf(0f,.5f,1f,1f),out)}
 @Test fun downsampleFrameCount(){var frames=0;val r=Resampler(48000){_,_->frames++};repeat(480){r.add(.1f,.1f)};r.finish();assertEquals(441,frames)}
 @Test(expected=IllegalArgumentException::class) fun rejectInvalidRate(){Resampler(0){_,_->}}
}
