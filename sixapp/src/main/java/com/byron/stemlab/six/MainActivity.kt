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
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{MaterialTheme{Screen()}}}
 override fun onStop(){super.onStop();Native.play(false)}
}
@Composable fun Screen(s:Session=viewModel()) {
 val modelPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(s::importModel)}
 val audioPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(s::separate)}
 var pos by remember{mutableStateOf(0L)}
 var progress by remember{mutableStateOf(0f)}
 var ab by remember{mutableStateOf(false)}
 LaunchedEffect(Unit){while(true){pos=Native.position();progress=Native.progress();delay(200)}}
 Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
  Text("StemLab Six",style=MaterialTheme.typography.headlineLarge)
  Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_COMMIT}")
  Text("独立六轨实验版 · CPU推理 · 无上传/联网权限")
  Text("模型：htdemucs_6s，FP16存储 / FP32运算。请先从电脑下载指定模型，再通过文件选择器导入。")
  Text("模型文件：ggml-model-htdemucs-6s-f16.bin")
  Button(onClick={modelPicker.launch(arrayOf("*/*"))},enabled=!s.busy){Text(if(s.modelReady)"重新导入模型" else "导入六轨模型")}
  Button(onClick={audioPicker.launch(arrayOf("audio/*"))},enabled=!s.busy&&s.modelReady){Text("选择本地音频并分轨")}
  Text(s.status)
  if(s.busy){LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth());Button(onClick=s::cancel){Text("取消任务")}}
  if(s.ready&&!s.busy){
   Row{Button(onClick={Native.play(true)}){Text("播放")};Spacer(Modifier.width(8.dp));Button(onClick={Native.play(false)}){Text("暂停")}}
   Text("${pos/44100} / ${s.total/44100} 秒")
   Slider(value=pos.toFloat().coerceIn(0f,s.total.toFloat()),onValueChange={pos=it.toLong();Native.seek(pos)},valueRange=0f..s.total.toFloat().coerceAtLeast(1f))
   Row{Switch(checked=ab,onCheckedChange={ab=it;Native.original(it)});Text("原曲 A / 六轨混音 B")}
   Session.names.forEachIndexed { i,name ->
    var gain by remember(s.total){mutableStateOf(1f)}
    var mute by remember(s.total){mutableStateOf(false)}
    var solo by remember(s.total){mutableStateOf(false)}
    Text(name,style=MaterialTheme.typography.titleMedium)
    Row{Checkbox(mute,{mute=it;Native.control(i,gain,mute,solo)});Text("静音");Checkbox(solo,{solo=it;Native.control(i,gain,mute,solo)});Text("Solo")}
    Slider(gain,{gain=it;Native.control(i,gain,mute,solo)},valueRange=0f..2f)
   }
  }
  OutlinedButton(onClick=s::clearCache,enabled=!s.busy){Text("清除音频缓存")}
  Text("保持页面前台完成分轨；离开页面会暂停播放。暂不提供后台任务保证。重采样为流式线性插值，非母带级转换。")
 }
}
