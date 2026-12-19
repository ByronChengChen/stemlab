# StemLab Six — 独立端侧六轨实验版

此 feature 分支从零新增 `sixapp/`（Kotlin Compose + C++ JNI + Oboe）；旧四轨模块已删除，仅保留 Git 历史。

## 模型与安装

- 唯一模型：htdemucs_6s。顺序 drums / bass / other / vocals / guitar / piano。
- MIT 引擎固定 sevagh/demucs.cpp `4edae497a114de1ccb17ac9b4a2b8fc0144714d7`。没有复制 GPL Android 应用代码。
- ONNX 六轨没有验证，已改用实跑成功的原生路径。权重是 **FP16序列化，FP32 Eigen 运算**，不是完整 FP32 权重一致性承诺。
- 电脑下载 https://huggingface.co/datasets/Retrobear/demucs.cpp/resolve/main/ggml-model-htdemucs-6s-f16.bin ，传到手机，经 SAF 导入。
- 必须匹配 SHA-256 `09704f4ceae204e56e77d5eefd6ac71d7275be81fd507e6913371d59abcee856`。不匹配拒绝安装；每次推理再次校验。
- 中国大陆手机不要依赖 Hugging Face；本版提供本地导入，不宣称尚未部署的镜像可用。APK 无 INTERNET 权限，音乐不会上传。
- 独立包名 `com.byron.stemlab.six`，不覆盖旧 StemLab/DavMusic。版本 0.4.0-six-preview / code 4。固定公开 demo 签名，仅用于实验安装，不能用作正式发布密钥。

## 实现与边界

SAF → MediaExtractor/MediaCodec → 44.1kHz 双声道 float WAV → 两遍全局均值/无偏标准差 → 343980帧窗口、257985帧步长、正三角窗归一化 overlap-add → 六份等长 IEEE float WAV + 原曲 + manifest。

逐块写入终结帧，音频缓冲与曲长无关。原生模型激活仍可能占用大量 RAM。首版 shifts=0，明确不同于上游默认随机 shift=1。末尾对称补零并中心裁剪。静音单独写零；退化 DC 输入拒绝，避免除零。

manifest 包含源PCM/模型指纹、引擎版本、管线、帧数和每文件 SHA-256。目录完成后原子改名；取消/失败清理半成品。相同解码内容命中缓存，读回校验文件。通过清除缓存按钮释放空间。

单个 Oboe 输出、一个线程读取七个文件的同一帧；六轨静音/solo/增益256帧渐变、原曲AB交叉淡化、共享seek，最终限幅防溢出。不是多个播放器同时启动。position 是提交时钟（含输出缓冲延迟），并非硬件呈现时间；seek 后已提交的短缓冲可能仍会播放。

## 真实验证与未验证

- 原生上游 fixture 短片段实际推理：run 50444717494，六份 float WAV，44.1k stereo、有限非零输出；耗时18.00s，RSS1746452KB。fixture实际长度以report帧数为准，不把 `-t 3` 上限当成实际3秒。
- 流式 9秒重复上游 fixture：run 50446496790，覆盖重叠和尾块，六轨格式验证通过。参考幅度对齐另见后续 parity artifact。
- 原生 mixer / WAV 远程 RED→GREEN，ASan/UBSan；test日志保留于 Actions。
- **quality_verified=false**：上述不是音质、音乐真值SDR或 Android 真机证明；没有声称钢琴/吉他分离可靠。
- Android compile/packaging 结果以实际 Actions artifact 为准；真机尚待安装、解码格式/蓝牙/耳机、内存热量、长歌、取消、旋转/后台及声音验收。
- 仅支持 arm64，单/双声道 PCM16 / PCM_FLOAT 解码输出。其他格式明确报错。线性重采样不是高质量抗混叠母带转换。
- 选歌后由前台服务执行分轨，可切到其他应用或锁屏。允许通知后可查看进度并点按返回；拒绝通知不阻止任务。系统杀进程或强行停止会中断任务。离开页面暂停播放。无跨进程续传、无自动恢复缓存列表、无分享导出UI。

## 构建与许可

所有编译/模型推理仅 GitHub hosted runners，Oracle 不加载模型、不跑 Gradle、不安装大型依赖。

工作流：`build.yml`（APK+签名/manifest报告）、`audio-core-tests.yml`、`six-native-validation.yml`、`six-stream-validation.yml`。均支持 feature 分支/手动触发，不修改 main。

APK 包含引擎 MIT 及 Eigen COPYING notices。Oboe 为 Apache-2.0；AndroidX 为 Apache-2.0。模型权重及上游测试音乐的权利独立于引擎许可；仅使用固定上游官方测试 fixture 验证，并非用户指定歌曲，不作商业授权保证。
