package com.byron.stemlab.six

import java.io.*
import java.nio.*
import java.util.zip.*
import org.junit.*
import org.junit.rules.TemporaryFolder

class StemZipTest {
 @get:Rule val temp=TemporaryFolder()
 private val names=listOf("drums","bass","other","vocals","guitar","piano")
 private fun wav(n:Int)=ByteBuffer.allocate(44+n*8).order(ByteOrder.LITTLE_ENDIAN).apply {
  put("RIFF".toByteArray());putInt(capacity()-8);put("WAVEfmt ".toByteArray());putInt(16)
  putShort(3);putShort(2);putInt(44100);putInt(352800);putShort(8);putShort(32)
  put("data".toByteArray());putInt(n*8);putFloat(n/10f)
 }.array()
 private fun pack(files:List<String>, uneven:Boolean=false)=ByteArrayOutputStream().also { out ->
  ZipOutputStream(out).use { zip -> files.forEachIndexed { i,name ->
   zip.putNextEntry(ZipEntry(name));zip.write(wav(if(uneven)i+1 else 1));zip.closeEntry()
  }}
 }.toByteArray().inputStream()
 private val files=names.mapIndexed { i,n -> "歌曲/target_${i}_$n.wav" }
 private fun load(input:InputStream,stop:Boolean=false)=StemZip.extract(input,temp.root,{stop},{},{_,_->error("unexpected decode")})
 @Test fun sixOnly(){
  Assert.assertFalse(load(pack(files.reversed()+"manifest.json")))
  files.forEach { Assert.assertArrayEquals(wav(1),File(temp.root,it.substringAfter('/')).readBytes()) }
 }
 @Test fun plainWithOriginal(){Assert.assertTrue(load(pack((names+"original").map{"$it.WAV"})))}
 @Test fun invalid(){
  for(input in listOf(pack(files.drop(1)),pack(files+"bass.wav"),pack(files+"../bad"),pack(files,true))) {
   Assert.assertThrows(IllegalStateException::class.java){load(input)}
   Assert.assertEquals(0,temp.root.list()!!.size)
  }
 }
 @Test fun cancelled(){Assert.assertThrows(IllegalStateException::class.java){load(pack(files),true)}}
}
