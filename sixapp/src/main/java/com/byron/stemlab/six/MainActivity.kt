package com.byron.stemlab.six

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import kotlinx.coroutines.delay

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{MaterialTheme{Screen((application as SixApp).session)}}}
 override fun onStop(){super.onStop();Native.play(false)}
}
@Composable fun Screen(s:Session) {
 val saveTrace=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){it?.let(s::exportTrace)}
 val zipPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(s::importZip)}
 val modelPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(s::importModel)}
 val audioPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(s::separate)}
 val context=androidx.compose.ui.platform.LocalContext.current
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
  audioPicker.launch(arrayOf("audio/*"))
 }
 var pos by remember{mutableStateOf(0L)}
 var progress by remember{mutableStateOf(0f)}
 var ab by remember{mutableStateOf(false)}
 LaunchedEffect(Unit){while(true){pos=Native.position();progress=Native.progress();delay(200)}}
 Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
  Text("StemLab Six",style=MaterialTheme.typography.headlineLarge)
  Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_COMMIT}")
  Button(onClick={zipPicker.launch(arrayOf("*/*"))},enabled=!s.busy){Text("打开六轨 ZIP")}
  Text("选择 QQ 下载的分轨包，无需手动解压、导入模型或上传。")
  LaunchedEffect(Unit){if(s.resumable&&!s.busy)s.resumeCloud()}
  Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
   FilterChip(selected=!s.cloud,onClick={s.cloud=false},enabled=!s.busy,label={Text("本地分轨")})
   FilterChip(selected=s.cloud,onClick={s.cloud=true},enabled=!s.busy,label={Text("云端分轨")})
  }
  if(s.cloud){
   Text("通过 Tailscale 上传解码后的原曲到你的服务器，无需本地模型。最长 5 分钟，结果保留 24 小时。建议使用 Wi-Fi。")
   OutlinedTextField(value=s.endpoint,onValueChange={s.endpoint=it},enabled=!s.busy&&!s.resumable,singleLine=true,label={Text("私网 HTTPS 地址（可粘贴健康检查链接）")},modifier=Modifier.fillMaxWidth())
   if(s.resumable&&!s.busy){
    Button(onClick=s::resumeCloud){Text("继续同步上次任务")}
    TextButton(onClick=s::forget){Text("移除本机任务记录（服务器仍会运行）")}
   }
  }else{
  Text("本地离线推理 · 不上传音频")
  Text("模型：htdemucs_6s，FP16存储 / FP32运算。请先从电脑下载指定模型，再通过文件选择器导入。")
  Text("模型文件：ggml-model-htdemucs-6s-f16.bin")
  Button(onClick={modelPicker.launch(arrayOf("*/*"))},enabled=!s.busy){Text(if(s.modelReady)"重新导入模型" else "导入六轨模型")}
  }
  Button(onClick={
   if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
   else audioPicker.launch(arrayOf("audio/*"))
  },enabled=!s.busy && (if(s.cloud)!s.resumable else s.modelReady)){Text(if(s.cloud)"选择音频并上传分轨" else "选择本地音频并分轨")}
  Text(s.status)
  Text("最近本地分轨 ${s.jobId} · "+if(BuildConfig.TRACE_KEY.isBlank()) "日志仅本机保存" else "自动上报性能日志，不含歌曲和路径")
  if(!s.busy) TextButton(onClick={saveTrace.launch("StemLab-performance.txt")}){Text("导出最近分轨日志")}
  if(s.busy){if(s.inferring) LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier=Modifier.fillMaxWidth());Button(onClick=s::cancel){Text(if(s.cloudRunning)"停止手机同步" else "取消任务")}}
  if(s.ready&&!s.busy){
   LaunchedEffect(Unit){ab=false}
   Row{Button(onClick={Native.play(true)}){Text("播放")};Spacer(Modifier.width(8.dp));Button(onClick={Native.play(false)}){Text("暂停")}}
   Text("${pos/44100} / ${s.total/44100} 秒")
   Slider(value=pos.toFloat().coerceIn(0f,s.total.toFloat()),onValueChange={pos=it.toLong();Native.seek(pos)},valueRange=0f..s.total.toFloat().coerceAtLeast(1f))
   if(s.hasOriginal)Row{Switch(checked=ab,onCheckedChange={ab=it;Native.original(it)});Text("原曲 A / 六轨混音 B")}
   Session.names.forEachIndexed { i,name ->
    var gain by remember(s.total){mutableStateOf(1f)}
    var mute by remember(s.total){mutableStateOf(false)}
    var solo by remember(s.total){mutableStateOf(false)}
    Text(name,style=MaterialTheme.typography.titleMedium)
    Row{Checkbox(mute,{mute=it;Native.control(i,gain,mute,solo)});Text("静音");Checkbox(solo,{solo=it;Native.control(i,gain,mute,solo)});Text("Solo")}
    Slider(gain,{gain=it;Native.control(i,gain,mute,solo)},valueRange=0f..2f)
   }
  }
  OutlinedButton(onClick=s::clearCache,enabled=!s.busy&&!s.resumable){Text("清除音频缓存")}
  Text("分轨时可切到后台或锁屏，允许通知可查看进度。本地任务强停后无法恢复；云端收到任务编号后，重开应用可继续同步。离开页面会暂停播放。重采样为流式线性插值，非母带级转换。")
 }
}