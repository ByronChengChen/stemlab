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
  val names=StemZip.names
 }
 var status by mutableStateOf("请选择六轨 ZIP，或进行本地 / 云端分轨。")
 var hasOriginal by mutableStateOf(true)
 var busy by mutableStateOf(false)
 var ready by mutableStateOf(false)
 var modelReady by mutableStateOf(false)
 var total by mutableStateOf(0L)
 @Volatile var cancelled=false
 private val executor=Executors.newSingleThreadExecutor()
 private val handler=Handler(Looper.getMainLooper())
 private val root=File(app.filesDir,"six").apply{mkdirs()}
 private val model=File(root,"htdemucs-6s.bin")
 @Volatile var wakeLock:android.os.PowerManager.WakeLock?=null
 private val gap=SampleGap()
 @Volatile private var workerTid=0
 private fun scheduleMetrics():String {
  val tid=workerTid
  if(tid<=0)return "sched=inactive"
  return runCatching {
   val fields=File("/proc/self/task/$tid/schedstat").readText().trim().split(Regex("\\s+"))
   "sched_run_ns=${fields[0].toLong()} sched_wait_ns=${fields[1].toLong()} slices=${fields[2].toLong()} nice=${android.os.Process.getThreadPriority(tid)}"
  }.getOrDefault("sched=unavailable")
 }
 private val trace=SplitTrace(File(app.filesDir,"bench-v7"), {
  val mem=runCatching { File("/proc/self/status").useLines { seq ->
   seq.filter{it.startsWith("VmRSS:") || it.startsWith("VmHWM:")}.map{
    it.substringBefore(":")+"_kb="+it.substringAfter(":").trim().substringBefore(' ')
   }.joinToString(" ")
  } }.getOrDefault("rss=unavailable")
  val thermal=if(android.os.Build.VERSION.SDK_INT>=29) app.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus else null
  val pm=app.getSystemService(android.os.PowerManager::class.java)
  val locked=app.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked
  val proc=android.app.ActivityManager.RunningAppProcessInfo()
  android.app.ActivityManager.getMyMemoryState(proc)
  val boot=android.os.SystemClock.elapsedRealtime()
  val up=android.os.SystemClock.uptimeMillis()
  val am=app.getSystemService(android.app.ActivityManager::class.java)
  val restricted=if(android.os.Build.VERSION.SDK_INT>=28) am?.isBackgroundRestricted else null
  val free=runCatching { android.app.ActivityManager.MemoryInfo().also{am?.getMemoryInfo(it)}.availMem }.getOrDefault(-1L)
  val power="${gap.sample(boot,up)} ${scheduleMetrics()} bg_restricted=$restricted exempt=${pm?.isIgnoringBatteryOptimizations(app.packageName)} avail_bytes=$free screen=${pm?.isInteractive} locked=$locked idle=${pm?.isDeviceIdleMode} saver=${pm?.isPowerSaveMode} wake=${wakeLock?.isHeld} importance=${proc.importance} boot_ms=$boot uptime_ms=$up"
  "$power ${Native.metrics()} cpu_ms=${android.os.Process.getElapsedCpuTime()} progress_permille=${(Native.progress()*1000).toInt()} thermal=${thermal?:-1} $mem"
 },if(BuildConfig.TRACE_KEY.isBlank()) null else TracePut(BuildConfig.TRACE_KEY))
 var jobId by mutableStateOf("")
 fun exportTrace(uri:Uri){executor.execute { runCatching {
  val data=trace.latest();check(data.isNotEmpty());checkNotNull(app.contentResolver.openOutputStream(uri)).use{it.write(data)}
 }.onFailure{ui{status="暂无日志或导出失败"}} }}
 init { trace.schedule(); modelReady=model.exists() }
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
   catch(t:Exception){ui{status=if(cancelled && cloudRunning && resumable) "已暂停同步，服务器继续处理" else if(cancelled) "已取消" else "失败：${t.message}"}}
   finally {ui{done();busy=false}}
  }
 }
 fun importZip(uri:Uri)=task {
  ui{status="正在读取六轨 ZIP…";ready=false}
  Native.close()
  val dir=File(root,"zip")
  dir.deleteRecursively();check(dir.mkdir()){"无法创建音轨缓存"}
  try {
   val original=checkNotNull(app.contentResolver.openInputStream(uri)){"无法打开 ZIP"}.use { input ->
    StemZip.extract(input,dir,{cancelled},{name->ui{status="正在导入：$name"}}){raw,target->
     Decoder.decode(app,Uri.fromFile(raw),target,720){cancelled}
    }
   }
   check(!cancelled)
   val n=Native.open(dir.absolutePath,original)
   ui{hasOriginal=original;total=n;ready=true;status="ZIP 六轨已就绪，点击播放即可混音。"}
  } catch(e:Exception){dir.deleteRecursively();throw e}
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
 private val prefs=app.getSharedPreferences("cloud",0)
 var endpoint by mutableStateOf(prefs.getString("host","").orEmpty())
 var resumable by mutableStateOf(prefs.contains("job"))
 var cloud by mutableStateOf(resumable)
 var cloudRunning by mutableStateOf(false)
 private var restoring=false
 private val remoteDir=File(root,"cloud")
 private val resumeUri=Uri.parse("stemlab://resume")
 fun resumeCloud(){if(resumable&&!busy){cloud=true;separate(resumeUri)}}
 fun forget()=task {
  check(prefs.edit().remove("job").commit())
  remoteDir.deleteRecursively();ui{resumable=false;status="已移除本机记录，不会取消服务器任务"}
 }
 fun separate(uri:Uri) {
  if(busy)return
  restoring=uri==resumeUri
  if(cloud){
   if(resumable&&!restoring){status="请先继续或移除上次任务";return}
   endpoint=try {Cloud.base(endpoint)} catch(e:Exception){status="请输入完整的 https://…ts.net:端口 地址";return}
   prefs.edit().putString("host",endpoint).apply()
  }
  cloudRunning=cloud
  if(!cloudRunning){ gap.reset();Native.resetSplit();jobId=trace.begin("v9-${BuildConfig.GIT_COMMIT}").take(8) }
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
  if(!cloudRunning)trace.finish(false,cancelled)
  pending=false;busy=false;cloudRunning=false;status="无法启动后台分轨：${e.message}"
 }
 fun begin(uri:Uri,done:()->Unit) {
  check(pending)
  pending=false
  execute({cloudRunning=false;done()}){
   if(cloudRunning){check(!cancelled);syncCloud(uri)} else {
    var ok=false
    try {check(!cancelled);split(uri);ok=true} finally {trace.finish(ok,cancelled)}
   }
  }
 }
 private fun syncCloud(uri:Uri){
  Native.close();ui{ready=false;status="正在准备云端任务…"}
  val client=Cloud(endpoint,{cancelled}){text->ui{status=text}}
  try {
   val path=if(restoring)requireNotNull(prefs.getString("job",null)) else {
    remoteDir.deleteRecursively();check(remoteDir.mkdirs())
    val original=File(remoteDir,"original.wav")
    ui{status="正在解码原曲，准备上传…"}
    Decoder.decode(app,uri,original,300){cancelled}
    check(remoteDir.usableSpace>original.length()*6){"空间不足，请为六轨下载预留空间"}
    val id=client.submit(original)
    check(prefs.edit().putString("job",id).commit()){"无法保存云端任务"}
    ui{resumable=true};id
   }
   client.fetch(path,remoteDir);check(!cancelled)
   val n=Native.open(remoteDir.absolutePath,true)
   prefs.edit().remove("job").commit()
   ui{resumable=false;hasOriginal=true;total=n;ready=true;status="六轨已下载，可离线混音"}
  }catch(e:java.io.IOException){
   error(if(prefs.contains("job"))"同步中断，请检查 Tailscale 和存储空间后继续" else "连接或上传中断，请检查 Tailscale 和文件；未收到任务编号")
  }finally{
   if(!prefs.contains("job") && !File(remoteDir,"target_5_piano.wav").exists())remoteDir.deleteRecursively()
  }
 }
 private fun split(uri:Uri) {
  trace.mark("model_check")
  Native.close();ui{ready=false;status="校验模型…"}
  check(model.exists()&&digest(model)==MODEL_SHA){"请先导入校验通过的六轨模型"}
  val input=File(root,"decode.part.wav")
  var partial:File?=null
  try {
   ui{status="解码并转换为44.1kHz双声道…"}
   trace.mark("decode")
   Decoder.decode(app,uri,input){cancelled}
   trace.mark("digest audio_ms=${(input.length()-44)*1000/352800}")
   val source=digest(input)
   val key="${source.take(32)}-six-stream-v1"
   val destination=File(root,key)
   if(File(destination,"manifest.json").exists()) {
    trace.mark("cache_hit")
    val manifest=JSONObject(File(destination,"manifest.json").readText())
    val files=manifest.getJSONArray("files")
    for(i in 0 until files.length()){val f=files.getJSONObject(i);check(digest(File(destination,f.getString("name")))==f.getString("sha256")){"缓存损坏，请清除缓存"}}
   } else {
    val dir=File(root,"$key.part");partial=dir;dir.deleteRecursively();dir.mkdirs()
    ui{inferring=true;status="CPU本地六轨推理中，可能耗时数分钟。取消在模型层间生效。"}
    check(!cancelled)
    workerTid=android.os.Process.myTid()
    trace.mark("inference")
    try { Native.separate(model.absolutePath,input.absolutePath,dir.absolutePath) }
    finally { trace.mark("native_exit");workerTid=0;ui{inferring=false} }
    check(!cancelled){"已取消"}
    trace.mark("verify_outputs")
    val files=JSONArray()
    (names.mapIndexed{i,n->"target_${i}_$n.wav"}+"original.wav").forEach { name -> files.put(JSONObject().put("name",name).put("sha256",digest(File(dir,name)))) }
    val m=JSONObject().put("model","htdemucs_6s").put("modelSha256",MODEL_SHA).put("sourceSha256",source)
     .put("engineRevision","4edae497a114de1ccb17ac9b4a2b8fc0144714d7").put("pipeline","stream-v1-shifts0")
     .put("sampleRate",44100).put("channels",2).put("frames",(input.length()-44)/8).put("stems",JSONArray(names)).put("files",files)
    File(dir,"manifest.json").writeText(m.toString(2))
    check(dir.renameTo(destination)){"缓存提交失败"};partial=null
   }
   trace.mark("open")
   val n=Native.open(destination.absolutePath,true)
   ui{hasOriginal=true;total=n;ready=true;status="六轨已就绪（缓存于应用私有目录）。音质与真机性能仍需试听验收。"}
  }finally{ui{inferring=false};input.delete();partial?.deleteRecursively()}
 }
 fun cancel(){if(cloudRunning){cancelled=true;status="正在停止同步…";return};trace.cancel{cancelled=true;Native.cancel()};status="正在取消，等待当前模型运算返回…"}
 fun clearCache()=task {check(!resumable);Native.close();root.listFiles()?.filter{it.isDirectory}?.forEach{it.deleteRecursively()};ui{ready=false;status="已清除音频缓存；保留模型"}}

}
