package com.byron.stemlab.six

import android.app.Application
import android.net.Uri
import android.content.Intent
import androidx.compose.runtime.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.json.JSONArray

class SixApp : Application() {
 val session by lazy { Session(this) }
}

class Session(private val app: Application) {
 companion object {
  const val MODEL_SHA="09704f4ceae204e56e77d5eefd6ac71d7275be81fd507e6913371d59abcee856"
  val names=listOf("drums","bass","other","vocals","guitar","piano")
 }
 var status by mutableStateOf("导入六轨模型，然后选择本地音乐。音乐不会上传。")
 var busy by mutableStateOf(false)
 var ready by mutableStateOf(false)
 var modelReady by mutableStateOf(false)
 var total by mutableStateOf(0L)
 @Volatile var cancelled=false
 private val executor=Executors.newSingleThreadExecutor()
 private val handler=Handler(Looper.getMainLooper())
 private val root=File(app.filesDir,"six").apply{mkdirs()}
 private val model=File(root,"htdemucs-6s.bin")
 init { modelReady=model.exists() }
 private fun ui(block:()->Unit){handler.post(block)}
 private fun digest(file:File):String {
  val md=MessageDigest.getInstance("SHA-256")
  file.inputStream().use { stream -> val b=ByteArray(65536);while(true){check(!cancelled){"已取消"};val n=stream.read(b);if(n<0)break;md.update(b,0,n)} }
  return md.digest().joinToString(""){"%02x".format(it)}
 }
 private fun task(block:()->Unit) {
  if(busy)return
  busy=true;cancelled=false
  execute({},block)
 }
 private fun execute(done:()->Unit,block:()->Unit) {
  executor.execute {
   try { block() }
   catch(t:Exception){ui{status=if(cancelled) "已取消" else "失败：${t.message}"}}
   finally {ui{done();busy=false}}
  }
 }
 fun importModel(uri:Uri)=task {
  ui{status="正在导入并校验六轨模型…";modelReady=false}
  val temp=File(root,"model.part")
  try {
   app.contentResolver.openInputStream(uri)!!.use { src -> temp.outputStream().use{dst ->
    val b=ByteArray(65536);var size=0L
    while(true){check(!cancelled){"已取消"};val n=src.read(b);if(n<0)break;size+=n;check(size<=100_000_000){"模型文件过大"};dst.write(b,0,n)}
   }}
   check(digest(temp)==MODEL_SHA){"模型SHA-256不匹配，请使用指定htdemucs_6s模型"}
   check(temp.renameTo(model)){"无法保存模型"}
   ui{modelReady=true;status="模型校验通过，已安装；可完全离线分轨。"}
  }finally{temp.delete()}
 }
 private var pending=false
 var inferring by mutableStateOf(false)
  private set
 fun separate(uri:Uri) {
  if(busy)return
  busy=true;pending=true;cancelled=false
  status="正在启动后台分轨…"
  try {
   val intent=Intent(app,SplitService::class.java).setData(uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
   check(app.startForegroundService(intent)!=null)
  } catch(e:Exception){startFailed(e)}
 }
 fun startFailed(e:Exception){
  if(!pending)return
  pending=false;busy=false;status="无法启动后台分轨：${e.message}"
 }
 fun begin(uri:Uri,done:()->Unit) {
  check(pending)
  pending=false
  execute(done){check(!cancelled);split(uri)}
 }
 private fun split(uri:Uri) {
  Native.close();ui{ready=false;status="校验模型…"}
  check(model.exists()&&digest(model)==MODEL_SHA){"请先导入校验通过的六轨模型"}
  val input=File(root,"decode.part.wav")
  var partial:File?=null
  try {
   ui{status="解码并转换为44.1kHz双声道…"}
   Decoder.decode(app,uri,input){cancelled}
   val source=digest(input)
   val key="${source.take(32)}-six-stream-v1"
   val destination=File(root,key)
   if(File(destination,"manifest.json").exists()) {
    val manifest=JSONObject(File(destination,"manifest.json").readText())
    val files=manifest.getJSONArray("files")
    for(i in 0 until files.length()){val f=files.getJSONObject(i);check(digest(File(destination,f.getString("name")))==f.getString("sha256")){"缓存损坏，请清除缓存"}}
   } else {
    val dir=File(root,"$key.part");partial=dir;dir.deleteRecursively();dir.mkdirs()
    ui{inferring=true;status="CPU本地六轨推理中，可能耗时数分钟。取消在模型层间生效。"}
    check(!cancelled)
    try { Native.separate(model.absolutePath,input.absolutePath,dir.absolutePath) }
    finally { ui{inferring=false} }
    check(!cancelled){"已取消"}
    val files=JSONArray()
    (names.mapIndexed{i,n->"target_${i}_$n.wav"}+"original.wav").forEach { name -> files.put(JSONObject().put("name",name).put("sha256",digest(File(dir,name)))) }
    val m=JSONObject().put("model","htdemucs_6s").put("modelSha256",MODEL_SHA).put("sourceSha256",source)
     .put("engineRevision","4edae497a114de1ccb17ac9b4a2b8fc0144714d7").put("pipeline","stream-v1-shifts0")
     .put("sampleRate",44100).put("channels",2).put("frames",(input.length()-44)/8).put("stems",JSONArray(names)).put("files",files)
    File(dir,"manifest.json").writeText(m.toString(2))
    check(dir.renameTo(destination)){"缓存提交失败"};partial=null
   }
   val n=Native.open(destination.absolutePath)
   ui{total=n;ready=true;status="六轨已就绪（缓存于应用私有目录）。音质与真机性能仍需试听验收。"}
  }finally{ui{inferring=false};input.delete();partial?.deleteRecursively()}
 }
 fun cancel(){cancelled=true;Native.cancel();status="正在取消，等待当前模型运算返回…"}
 fun clearCache()=task {Native.close();root.listFiles()?.filter{it.isDirectory}?.forEach{it.deleteRecursively()};ui{ready=false;status="已清除音频缓存；保留模型"}}

}
