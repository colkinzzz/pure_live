# Pure Live 极氪 SA8295 车机适配版（PureLive Car）

基于上游 [`liuchuancong/pure_live`](https://github.com/liuchuancong/pure_live)（`master` 分支 `v3.1.19`）改造，通过编译开关 `--dart-define=PURELIVE_CAR=true` 与 Gradle `-Pcar=1` 隔离构建独立可共存车机包（`com.mystyle.purelive.car` / **纯粹直播 Car**），针对 **极氪 SA8295（Android 12 / API 32，`2560×1600 @ 160dpi`，右侧分屏 `1696×1600, x=864`）** 深度优化。

## 核心车机特性

1. **160dpi 大屏全局 UI 缩放与分屏实时同步**
   - 启动挂载 `ScaledWidgetsFlutterBinding`，默认 **`1.20x`** 全局缩放（同步缩放布局与触控热区），并在 **设置 → 视频设置 → 车机适配** 提供 **`1.00x ~ 1.60x`** 实时调节滑块。
   - 原生 `com.mystyle.purelive/car_window` 通道实时推送全屏 ↔ 右侧分屏状态及系统栏 Insets；`CarViewport` 保留顶部状态栏与底部 Dock 安全区并精确扣减输入法键盘高度。
   - 首页使用 `CarSideNavigation`：全屏态自动展开为 `136dp`（图标 + 文字横排），右侧分屏态自动收窄为 `84dp` 紧凑侧栏；卡片网格分别标定为全屏 **4 列** / 分屏 **3 列**。

2. **类车机版爱奇艺的标准影视音频通路（不在媒体中心常驻）**
   - 车机版在编译期跳过 `MediaSessionBootstrap` / `AudioService` 初始化，并通过 `android/app/src/car/AndroidManifest.xml` 移除 `AudioService`（`MediaBrowserService`）与 `MediaButtonReceiver`，因此 **车机媒体中心不会常驻 Pure Live 音源图标**。
   - 挂载轻量 `CarAudioFocusDriver`：仅在直播播放时申请标准 `USAGE_MEDIA + CONTENT_TYPE_MOVIE` 的 `AUDIOFOCUS_GAIN`，打开直播自动暂停车机音乐，切回音乐 App 时自动暂停直播且绝不反抢焦点。
   - `mpv` 默认优先 `ao=audiotrack,aaudio,opensles` 并开启 **双声道立体声安全下混（`audio-channels=stereo`）**，防止多声道直播在车载功放通路无声；提供 **车机导航播报压低音量** 开关（默认关适配头枕独立播报，开启适配全车混音压低至 35%）。

3. **直播间车机横屏体验与 5G 以太网/隧道恢复**
   - 车机大屏（全屏及右侧分屏）统一使用 **左视频 + 右弹幕/选线双栏布局**；控键栏高度扩至 `64dp`、按钮热区 `≥ 48dp`；禁用易误触的左侧亮度滑动手势、隐藏手机电量角标与竖屏/PiP 入口；在右侧分屏中点击全屏仅做分屏窗内铺满，不隐藏车机系统栏与底部 Dock。
   - 将 `ConnectivityResult.ethernet`（极氪 5G T-Box）同等视为高速免流网络默认高画质起播，并在断网恢复时按 `1s / 2s / 4s / 8s` 退避自动重连；封面解码 `memCacheWidth` 归档至固定档位桶（`120~1280`），解码缓存上限提升至 `180 MiB`。

## 构建命令

```bash
flutter build apk --release --split-per-abi \
  --target-platform android-arm64 \
  --dart-define=PURELIVE_CAR=true \
  --dart-define=PURELIVE_BUILD_SOURCE=github-car \
  --android-project-arg car=1
```

## 模拟器调试（API 32）

- 模拟极氪全屏：`adb shell wm size 2560x1600` && `adb shell wm density 160`
- 模拟右侧分屏：`adb shell wm size 1696x1600` && `adb shell wm density 160`

## GitHub Actions 签名配置（可选）

若需用固定发布证书实现免卸载覆盖安装，可在仓库 `Settings → Secrets and variables → Actions` 配置：
- `CAR_KEYSTORE_BASE64`
- `CAR_STORE_PASSWORD`
- `CAR_KEY_ALIAS`
- `CAR_KEY_PASSWORD`
