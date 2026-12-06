# StemLab

手机本地分轨播放器（Android，Java）。把一首歌拆成人声 / 鼓 / 贝斯 / 其他四条轨，然后自己决定哪几条同时播放、各自音量多大。

技术基础来自 `davmusic` 仓库的验证分支 `spike/stem-separation-mvp`：htdemucs 在 CPU 上约为实时的 2.4 倍耗时，服务端只能做离线任务，所以这个 app 走端上推理（ONNX Runtime），模型按需下载。

## 怎么用

1. 安装后首次打开，点「下载分轨模型」（166 MB，来自 Hugging Face，只需一次）。
2. 选一个本地音频文件（mp3 / m4a / flac / wav 都行，通过系统文件选择器）。
3. 点「开始分轨」。默认 7.8 秒一段，一首 4 分钟的歌在中端机上大约需要几分钟，界面会显示进度。
4. 完成后进入混音页：四条轨各有一个开关和一个音量滑杆；关掉哪条，哪条就不发声，其余继续同步播放。

## 实现要点

- 模型：`htdemucs_fp16weights.onnx`（StemSplit 导出的 HT-Demucs，MIT），输入 `[1,2,343980]`，输出 `[1,4,2,343980]`，行序为 鼓 / 贝斯 / 其他 / 人声。
- 推理：ONNX Runtime Android 1.20.0。**必须关闭图优化**（`NO_OPT` + 关 arena）：开着时这个图加载要 5 GB 内存，关掉后 293 MB，单段峰值约 1 GB。
- 分块：7.8 秒一段、25% 重叠、三角窗交叉淡化，逐段写盘（只保留重叠尾巴），整首歌不会一次性进内存。
- 播放：单个 `AudioTrack` 做实时混音，四条轨共用一个播放位置；用四个播放器会在几秒内跑偏。
- 采样率：手机音源常见 48 kHz，解码时按块重采样到 44.1 kHz，不做整首缓冲。

## 构建

CI 在 GitHub Actions 上出包（工作流 `.github/workflows/build.yml`），本机不跑 Gradle：

```bash
gh run list -R ByronChengChen/stemlab -L 3
```

## 已知限制

- 只支持 arm64 设备（ONNX Runtime 的这套 ABI 就够用了）。
- 首次分轨需要下载 166 MB 模型；分轨本身是纯 CPU 推理，会很烫且耗电。
- 人声轨比伴奏轨弱一些（htdemucs 的已知特性），做卡拉 OK 没问题，做「只听人声」会偏薄。
- 分轨结果保存在应用私有目录，换歌会覆盖上一次的结果。
