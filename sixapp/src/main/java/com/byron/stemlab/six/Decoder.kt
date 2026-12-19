package com.byron.stemlab.six

import android.content.Context
import android.media.*
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoder is streaming; unsupported surround/PCM formats fail explicitly. */
object Decoder {
 fun decode(context: Context, uri: Uri, output: File, cancelled: () -> Boolean) {
  val extractor=MediaExtractor()
  var codec: MediaCodec?=null
  try {
   extractor.setDataSource(context,uri,null)
   val track=(0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true } ?: error("没有可解码音轨")
   extractor.selectTrack(track)
   val format=extractor.getTrackFormat(track)
   codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
   codec.configure(format,null,null,0);codec.start()
   RandomAccessFile(output,"rw").use { dst ->
    dst.setLength(0);dst.write(ByteArray(44))
    var rate=0;var channels=0;var encoding=AudioFormat.ENCODING_PCM_16BIT
    var inputEnd=false;var outputEnd=false
    var inputFrame=0L;var next=0.0;var lastL=0f;var lastR=0f;var frames=0L
    val info=MediaCodec.BufferInfo()
    while(!outputEnd) {
     check(!cancelled()) { "已取消" }
     if(!inputEnd) {
      val i=codec.dequeueInputBuffer(10000)
      if(i>=0){val b=codec.getInputBuffer(i)!!;val n=extractor.readSampleData(b,0)
       if(n<0){codec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true}
       else{codec.queueInputBuffer(i,0,n,extractor.sampleTime,0);extractor.advance()}
      }
     }
     val i=codec.dequeueOutputBuffer(info,10000)
     if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
      val f=codec.outputFormat
      val newRate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      val newChannels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      check(rate==0||rate==newRate) { "不支持中途变更采样率" }
      check(channels==0||channels==newChannels) { "不支持中途变更声道" }
      rate=newRate;channels=newChannels
      encoding=if(f.containsKey(MediaFormat.KEY_PCM_ENCODING))f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
      check(channels in 1..2 && rate>0) { "只支持单/双声道" }
      check(encoding==AudioFormat.ENCODING_PCM_FLOAT||encoding==AudioFormat.ENCODING_PCM_16BIT) { "不支持PCM编码 $encoding" }
     } else if(i>=0) {
      try {
       if(info.size>0) {
        check(rate>0)
        val b=codec.getOutputBuffer(i)!!.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        b.position(info.offset);b.limit(info.offset+info.size)
        val bytes=if(encoding==AudioFormat.ENCODING_PCM_FLOAT)4 else 2
        check(info.size%(bytes*channels)==0)
        val result=ByteBuffer.allocate((info.size/bytes/channels*44100L/rate+4).toInt()*8).order(ByteOrder.LITTLE_ENDIAN)
        fun sample():Float = if(bytes==4)b.float else b.short/32768f
        while(b.remaining()>=bytes*channels) {
         val l=sample();val r=if(channels==2)sample() else l
         check(l.isFinite()&&r.isFinite())
         if(inputFrame==0L){lastL=l;lastR=r}
         while(next<=inputFrame) {
          val t=(next-(inputFrame-1)).coerceIn(0.0,1.0).toFloat()
          result.putFloat(lastL+(l-lastL)*t);result.putFloat(lastR+(r-lastR)*t)
          frames++;next+=rate/44100.0
         }
         lastL=l;lastR=r;inputFrame++
        }
        dst.write(result.array(),0,result.position())
        check(frames*8<0xfffffff0L) { "音频过长" }
       }
       outputEnd=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM !=0
      } finally {codec.releaseOutputBuffer(i,false)}
     }
    }
    check(frames>1){"音频为空"}
    val h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    h.put("RIFF".toByteArray()).putInt((36+frames*8).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(3).putShort(2).putInt(44100).putInt(352800).putShort(8).putShort(32).put("data".toByteArray()).putInt((frames*8).toInt())
    dst.seek(0);dst.write(h.array())
   }
  } finally {runCatching { codec?.stop() };codec?.release();extractor.release()}
 }
}
