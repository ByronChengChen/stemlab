# v3 交付记录（2026-12-19）

## APK
- 文件：`/home/ubuntu/repos/stemlab/delivery/apk-v3/StemLab-Six-v3.apk`
- 字节数：11429697
- SHA-256：`fb1289d67d6c0f72f1c1f545b8b166d28d82fe8f1585f3f1bc81f8cd7fafb700`
- 构建源提交：`57103f3a469594ecf9ee78897d225864b74e0339`
- CI：https://github.com/ByronChengChen/stemlab/actions/runs/50447203003 （success）
- 实际二进制manifest读取：`com.byron.stemlab.six` / versionCode 3 / `0.3.0-six-preview` / minSdk26 target34。
- ZIP完整性通过；实际包含 `arm64-v8a/libstemlab.so`、`liboboe.so`、`libc++_shared.so`。
- CI apksigner 验证 v2 有效；签名证书 SHA256 `b7ffab4cff42193386525b03d2f883af41f539ca55b9e425ef8443c582e90116`，固定公开demo key。
- 不包含网络权限。模型不捆绑APK，只接受指定SHA256的本地SAF导入。

## 真实测试
- 混音/WAV测试 RED：50444769588、50444925894、50445083837；GREEN：50446496796（ASan/UBSan）。输出共享六轨和、渐变/solo/mute/AB/seek、float WAV读写。
- 重采样 RED：50446841233（缺失Resampler）；GREEN：50447203003，4 tests / 0 failures。输入采样率检查、同率保持、跨调用连续、末端帧数。
- 流式六轨 RED：50446305316（缺失separation.hpp）；GREEN：50446496790。
- 最终参考对齐、静音/取消： https://github.com/ByronChengChen/stemlab/actions/runs/50447308336 （success）。9秒396900帧，六轨44.1k stereo float，有限非零输出；对比关闭shift的原生全缓冲路径，最大相对RMSE `2.172620636997176e-06`。此结果是同一引擎的流式一致性，不是官方PyTorch/音质真值对齐。
- `delivery/final-stream-evidence/edges.txt`：PASS silence finite zero output and cancellation before model loading。
- 上游初始真实短fixture run50444717494；实际输入长度以report为准，不能将命令 `-t 3` 描述为实际3秒。9秒循环fixture不是9秒独立音乐。
- 之前parity run50446769067：39.43s，RSS1867160KB，仅GitHub x64 runner，不是手机性能。

## 待真机验收 / 限制
安装启动、SAF授权、各格式MediaCodec输出、模型导入、飞行模式真实分轨、长歌内存/温度、耳机/蓝牙、输出流断开、分轨中取消、seek瞬态与音量、音质钢琴/吉他泄漏均尚未真机验证。UI/JNI/MediaCodec没有设备级自动化测试，不能把构建通过称为手机上已可用。

保持前台分轨；不支持后台保活，离开页面暂停播放。线性重采样无抗混叠滤波；播放线程错误目前暂停但没有细分错误回传；position是提交帧时钟。无音频焦点/媒体会话整合。后续完整产品化需补这些项。

明确路线变化：ONNX六轨未验证；采用MIT原生引擎，FP16权重文件+FP32推理；流式shifts=0。旧四轨app完全不编入新APK。未修改main、DavMusic或生产服务；Oracle无模型下载/加载/推理/导出/编译/Gradle。
