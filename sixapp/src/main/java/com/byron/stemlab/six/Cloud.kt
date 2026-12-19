package com.byron.stemlab.six

import org.json.JSONObject
import java.io.*
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class Cloud(private val host:String, private val stop:()->Boolean, private val show:(String)->Unit) {
 companion object {
  val job=Regex("/jobs/[0-9a-f]{32}")
  fun base(text:String):String {
   val u=URI(text.trim())
   require(u.scheme=="https" && u.host?.endsWith(".ts.net")==true && u.rawUserInfo==null &&
    u.rawQuery==null && u.rawFragment==null && u.path in listOf("","/","/healthz") && u.port in -1..65535)
   return "https://${u.rawAuthority}"
  }
  fun header(f:File)=ByteArray(44).also { bytes -> DataInputStream(f.inputStream()).use{it.readFully(bytes)} }
  fun matches(f:File,h:ByteArray,size:Long)=f.isFile && f.length()==size && header(f).contentEquals(h)
 }
 private fun active(){check(!stop()){"已暂停"}}
 private fun copy(src:InputStream,dst:OutputStream,size:Long,label:String){
  val buf=ByteArray(65536);var written=0L;var last=-1
  while(true){
   active();val n=src.read(buf);if(n<0)break
   written+=n;check(written<=size){"文件超长"};dst.write(buf,0,n)
   val pct=(written*100/size).toInt();if(pct!=last){show("$label $pct%");last=pct}
  }
  if(written!=size)throw EOFException()
 }
 private fun request(path:String,upload:File?=null,dest:File?=null,size:Long=0,label:String=""):JSONObject {
  active()
  val c=URL(host+path).openConnection() as HttpsURLConnection
  try {
   c.instanceFollowRedirects=false;c.useCaches=false;c.connectTimeout=12000;c.readTimeout=45000
   c.setRequestProperty("Accept-Encoding","identity")
   if(upload!=null){
    c.requestMethod="POST";c.doOutput=true;c.setFixedLengthStreamingMode(upload.length())
    c.setRequestProperty("Content-Type","audio/wav")
    c.outputStream.buffered().use { out -> upload.inputStream().use { copy(it,out,upload.length(),"上传原曲") } }
   }
   val code=c.responseCode
   check(code==(if(upload==null)200 else 202)){when(code){
    404->"任务不存在或已过期，请放弃记录后重新选择";429->"队列已满，请稍后再试";403->"此设备未获授权";else->"服务器返回 HTTP $code"
   }}
   return c.inputStream.use { input ->
    if(dest!=null){dest.outputStream().buffered().use{copy(input,it,size,label)};JSONObject()}
    else {
     val data=ByteArrayOutputStream();val buf=ByteArray(4096)
     while(true){val n=input.read(buf);if(n<0)break;check(data.size()+n<=65536);data.write(buf,0,n)}
     JSONObject(data.toString("UTF-8"))
    }
   }
  } finally {c.disconnect()}
 }
 private fun retry(call:()->JSONObject):JSONObject {
  for(n in 1..4){
   try{return call()}catch(e:IOException){
    if(n==4)throw e
    show("连接中断，检查 Tailscale · 正在重试 $n/3");waitShort()
   }
  };error("无法连接")
 }
 private fun waitShort(){repeat(15){active();Thread.sleep(200)}}
 fun submit(input:File):String {
  show("检查私网连接…")
  val info=request("/healthz");check(info.getString("service")=="stemlab" && info.getInt("tracks")==6){"不是六轨服务"}
  return request("/jobs",upload=input).getString("url").also{check(job.matches(it))}
 }
 fun fetch(path:String,dir:File){
  check(job.matches(path));val original=File(dir,"original.wav");val h=header(original);val size=original.length()
  while(true){
   val msg=retry{request(path)}
   when(msg.getString("state")){
    "queued"->show("已上传 · 服务器排队中")
    "running"->show("云端六轨推理 ${msg.optInt("progress").coerceIn(0,100)}%")
    "done"->break
    "failed"->error("云端分轨失败，请检查时长或服务器资源，放弃记录后再试")
    else->error("任务状态异常")
   };waitShort()
  }
  Session.names.forEachIndexed { i,name ->
   active();val target=File(dir,"target_${i}_$name.wav")
   if(!matches(target,h,size)){
    val tmp=File(dir,"track.part");tmp.delete();check(dir.usableSpace>size){"空间不足，请释放空间后继续"}
    retry{request("$path/$name.wav",dest=tmp,size=size,label="下载 ${i+1}/6 · $name")}
    check(matches(tmp,h,size) && tmp.renameTo(target)){"轨道格式或长度不匹配"}
   }
  }
 }
}
