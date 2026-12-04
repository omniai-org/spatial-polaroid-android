# SpatialPolaroid Android

空间拍立得。取景拍摄或从系统照片选择器冲洗一张旧照，显影后倾斜手机或拖动观看，保存 4 秒 H.264 MP4。拍摄后可将原图和短片一起保存。相册导入只新增短片。从原图生成后导出会在 1080p 画布范围内重采样照片纹理。相纸墙中的旧缓存按已有纹理导出。相纸墙保留最近六张空间相纸。

iOS 和 Android 演示均免费，仅供非商业学术研究，与 Apple 无关联。照片只在本机处理。源码许可证由发布者选定。SHARP 衍生权重适用 Apple Machine Learning Research Model License。 [模型许可全文](https://github.com/apple/ml-sharp/blob/main/LICENSE_MODEL)

## 权重下载

模型页提供许可、版本和完整文件列表。Hugging Face 需要先在模型页接受许可，再使用账户的读取权限。 [Hugging Face 模型页](https://huggingface.co/Omni-AI-org/spatial-polaroid-sharp-768) · [ModelScope 模型页](https://www.modelscope.cn/models/omniai.org/spatial-polaroid-sharp-768)

| 文件 | 下载 |
| --- | --- |
| `sharp_768.onnx` | [Hugging Face](https://huggingface.co/Omni-AI-org/spatial-polaroid-sharp-768/resolve/main/sharp_768.onnx) · [ModelScope](https://www.modelscope.cn/models/omniai.org/spatial-polaroid-sharp-768/resolve/master/sharp_768.onnx) |
| `sharp.weights` | [Hugging Face](https://huggingface.co/Omni-AI-org/spatial-polaroid-sharp-768/resolve/main/sharp.weights) · [ModelScope](https://www.modelscope.cn/models/omniai.org/spatial-polaroid-sharp-768/resolve/master/sharp.weights) |

将 `sharp_768.onnx` 和 `sharp.weights` 保存在同一目录。

权重为 SHARP 的衍生模型，仅供非商业研究。手动下载时请同时保留模型仓库中的 `LICENSE_MODEL`。

## 拍摄和观看

取景页用「翻转」切换前后镜头。「相册」从系统照片选择器打开已有照片并显影，「相纸墙」直接打开本机已经生成的空间照片。

显影时显示真实阶段和已用时间。3D 首帧后播放深度扫光和预设运镜，约 2.65 秒后启用陀螺仪与拖动。系统关闭动画时可以直接交互。

拖动和陀螺仪使用 iOS 的输入灵敏度及限幅。合成位移也有上限，避免叠加两种输入时把烘焙网格的外沿带入画面。常规 MP4 使用 iOS 的运镜幅度。

## 本地构建

需要 JDK 17 或 21、Android SDK Platform 35、Build Tools 35.0.0 和 Platform Tools。设置 `ANDROID_HOME`，或在 `local.properties` 中设置 `sdk.dir`。支持 Android 10 及更新系统，设备需 OpenGL ES 3.0。

App 与 SDK 是两个独立 Gradle 根项目。初次构建时，在 App 目录运行：

```sh
git clone https://github.com/omniai-org/spatial-polaroid-android-sdk.git ../spatial-polaroid-android-sdk
git -C ../spatial-polaroid-android-sdk checkout dc38cac4544557207577fa9632b7de065367ca92
```

同级 SDK 存在时使用 Gradle composite build。也可用 `-PspatialSdkPath=/path/to/SharpSpatialAndroidSDK`，或者执行 SDK 的 `./gradlew :sdk:publishReleasePublicationToMavenLocal` 后仅保留 App checkout。App 从 Maven Local 解析 `research.spatial:sharp-spatial-sdk:0.1.0`。

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

使用快门或旧照片时同意许可。默认已配置 Hugging Face 固定版本。先在模型页确认访问，再在 App 输入本仓库的读取令牌。也可用「选择文件夹」选含 `sharp_768.onnx` 和 `sharp.weights` 的目录。两个文件都会校验 SHA-256。三指轻点打开计时面板，再点面板导出 CSV。

## 镜像、签名与发布

可在构建时覆盖 HTTPS 文件目录。默认配置 Hugging Face 和 ModelScope，可用构建参数覆盖。Hugging Face URL 指向 gated repo 固定 commit 的 `resolve` 目录。ModelScope 使用相同文件名和可直连下载的固定版本目录。两个端点都应测试鉴权及跳转。选择单个站点时只连接该站。自动选择先尝试 Hugging Face，下载或哈希失败后尝试 ModelScope。令牌由用户按需输入，只保留在本次会话内。APK 无模型。

```sh
./gradlew :app:assembleRelease \
  -PhuggingFaceBase="https://huggingface.co/OWNER/REPO/resolve/COMMIT" \
  -PmodelScopeBase="https://modelscope.cn/models/OWNER/REPO/resolve/REVISION"

tools="$ANDROID_HOME/build-tools/35.0.0"
"$tools/zipalign" -P 16 -f -v 4 app/build/outputs/apk/release/app-release-unsigned.apk spatial-aligned.apk
"$tools/apksigner" sign --ks /path/to/release.jks --out SpatialPolaroid.apk spatial-aligned.apk
"$tools/apksigner" verify --verbose --print-certs SpatialPolaroid.apk
adb install -r SpatialPolaroid.apk
```

签名密钥由发布者管理。授权账号走完首次下载和备用镜像后，把签名 APK 及 APK SHA-256 发布至 App GitHub Release。SDK 仓库独立打 tag，发布 AAR、Maven 元数据及对应校验值。模型镜像在各自站点配置许可门槛。应用通过 APK 分发。

## 真机实测

2026-12-03，OPPO PFEM10（SM8450，Android 16，arm64，4 KiB 页），ORT 1.22.0，ADB 安装的 Debug APK。首帧从已解码 Bitmap 开始，到 GLES 首轮绘制完成。峰值为整个应用进程的 Linux RSS 高水位，含模型、渲染和进程开销。FPS 为首帧后四个约一秒窗口的提交速率。

| 样片与会话 | 实际后端 | 加载 | 推理 | 烘焙 | 首帧 | FPS | 峰值 RSS |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 同 iPhone 验收的近景，冷启 | CPU | 3.58 s | 49.07 s | 6.05 s | 58.84 s | 60.92 | 2,555 MiB |
| CameraX 实拍，冷启 | NNAPI + CPU | 4.30 s | 56.09 s | 5.09 s | 65.66 s | 61.21 | 3,413 MiB |
| CameraX 连拍，热会话 | NNAPI + CPU | 0 s | 56.85 s | 5.57 s | 62.51 s | 61.15 | 3,574 MiB |

两种后端的表格项目使用了不同照片和会话，不能据此估计 NNAPI 加速比。Android 在该设备上适合先展示显影过程，再展示约 60 fps 的可交互相纸。实时处理速度需要继续优化。

MP4 在真机通过 MediaCodec 导出，近景验证为 H.264、120 帧、30 fps、4.000 秒。实拍 JPEG 和同次录制的 MP4 已在 MediaStore 确认可见。近景与 iPhone 对照及原始 CSV 保留在本地验收目录。Hugging Face 的固定版本已配置。默认的 ModelScope 镜像当前可直接下载。

### 复跑同图基准

Debug APK 可从应用私有目录重复读图。普通构建流程和 Release APK 使用系统照片选择器。先通过 App 确认模型许可与本地安装，再执行：

```sh
app=research.spatial.polaroid
adb shell run-as "$app" mkdir -p files/benchmark
adb shell "run-as $app sh -c 'cat > files/benchmark/input.png'" < /path/to/portrait-input.png
adb shell am start -W -S -f 0x10008000 -n "$app/.MainActivity" \
  --ez benchmark true --ez cpu true --ez video true
# 等待「已存入相册」后读取。
adb exec-out run-as "$app" cat files/benchmark/timing.csv > timing.csv
adb exec-out run-as "$app" cat files/benchmark/orbit.mp4 > orbit.mp4
```

`--ez cpu false` 启用 NNAPI 尝试。「重复基准」复用同一进程中的会话。省略 `--ez video true` 可只测显影与播放。
