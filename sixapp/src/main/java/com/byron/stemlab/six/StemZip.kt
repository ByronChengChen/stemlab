package com.byron.stemlab.six

import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

object StemZip {
 val names=listOf("drums","bass","other","vocals","guitar","piano")
 private val aliases=listOf("鼓","贝斯","其他","人声","吉他","钢琴","原曲")
 private val formats=setOf("wav","flac","mp3","m4a","aac","ogg","opus")
 private fun index(path:String):Int {
  val leaf=path.substringAfterLast('/').lowercase()
  if(leaf.startsWith('.') || leaf.substringAfterLast('.') !in formats)return -1
  val base=leaf.substringBeforeLast('.')
  return (names+"original").indices.firstOrNull { i ->
   val name=names.getOrNull(i)?:"original"
   listOf(name,aliases[i]).any { base==it || base.endsWith("_$it") || base.endsWith("-$it") || base.endsWith(" ($it)") }
  } ?: -1
 }
 private fun canonical(file:File):Boolean {
  val size=file.length()-44
  if(size<=0 || size%8!=0L)return false
  val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
   put("RIFF".toByteArray());putInt(size.toInt()+36);put("WAVEfmt ".toByteArray());putInt(16)
   putShort(3);putShort(2);putInt(44100);putInt(352800);putShort(8);putShort(32)
   put("data".toByteArray());putInt(size.toInt())
  }
  val actual=ByteArray(44)
  DataInputStream(file.inputStream()).use{it.readFully(actual)}
  return actual.contentEquals(header.array())
 }

 // Use only a fresh, private staging directory. Never use archive paths as output paths.
 fun extract(input:InputStream,dir:File,stop:()->Boolean,show:(String)->Unit,decode:(File,File)->Unit):Boolean {
  check(dir.list()?.isEmpty()==true)
  val seen=mutableSetOf<Int>()
  val buffer=ByteArray(65536)
  var count=0;var total=0L;var length=0L
  var complete=false
  try {
   ZipInputStream(input.buffered()).use { zip ->
    while(true){
     check(!stop()){"已取消"}
     val entry=zip.nextEntry?:break
     val path=entry.name.replace('\\','/')
     check(++count<=128 && !path.startsWith('/') && ".." !in path.split('/')){"ZIP 路径异常或条目太多"}
     val i=index(path)
     val name=names.getOrNull(i)?:"original"
     if(i>=0){check(seen.add(i)){"重复音轨：$name"};show(name)}
     val raw=File(dir,"input.part")
     var size=0L
     (if(i>=0)raw.outputStream() else null).use { dst ->
      while(true){
       check(!stop()){"已取消"}
       val n=zip.read(buffer);if(n<0)break
       size+=n;total+=n
       check(size<=256L*1024*1024 && total<=1536L*1024*1024){"ZIP 解压内容过大"}
       if(i<0)check(size<=16L*1024*1024){"未识别的大文件，请检查分轨文件名"}
       dst?.write(buffer,0,n)
      }
     }
     if(i<0)continue
     val target=File(dir,if(i==6)"original.wav" else "target_${i}_$name.wav")
     if(canonical(raw))check(raw.renameTo(target)){"保存音轨失败"}
     else {decode(raw,target);raw.delete();check(canonical(target)){"无效音轨：$name"}}
     if(length==0L)length=target.length()
     check(target.length()==length){"音轨长度不一致：$name"}
    }
   }
   val missing=names.filterIndexed{i,_->i !in seen}
   check(missing.isEmpty()){"请检查六轨 ZIP，缺少：${missing.joinToString()}"}
   check(!stop()){"已取消"}
   complete=true
   return 6 in seen
  } finally {if(!complete)dir.listFiles()?.forEach{it.delete()}}
 }
}
