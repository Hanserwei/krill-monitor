# Krill Monitor

Krill Monitor 是面向 Android 14 及以上系统的 Krill 非官方客户端，与 Krill 官方无隶属关系。

## 当前功能

| 标签 | 可用内容 |
| --- | --- |
| 概览 | 登录后查看今日花费、钱包、请求数、缓存命中率和订阅额度，兑换、使用重置卡和管理好友体验卡。访客可直接查看公告和公开服务 |
| 统计 | 登录后查看 24 小时、7 天或 30 天的用量分析，按时段、模型、密钥等筛选请求日志 |
| 密钥 | 搜索和管理 API Key，配置渠道、余额扣费、IP 白名单及限额，查看单 Key 用量和请求日志 |
| 状态 | 匿名查看渠道历史与性能，并发测速三条线路，在原生模型广场筛选模型、查看报价和试算倍率 |
| 我的 | 登录与退出、跟随系统、浅色或深色，切换动态取色，打开官网服务和本地开源许可 |

默认跟随系统并开启 Material You 动态取色。关闭动态取色后使用 Krill 品牌色。外观保存在 Preferences DataStore。各页右上角可打开「关于应用」，点按版本号可复制。

## 概览与系统公告

- 概览按北京时间（UTC+8）归日，统计缓存 5 分钟。下拉可主动刷新，收到 429 后遵守各接口的冷却时间。部分数据暂时不可用时保留当日已取得的结果，缺失值显示「—」。
- 订阅卡显示官网接入点和额度窗口。美元及 Credits 按剩余比例展示，请求次数按已用比例展示。重置卡先预览具体订阅的可恢复金额，确认后才使用。
- 充值通过 Custom Tabs 打开官网。好友体验卡仅可发给未注册邮箱。官网启用人机验证或验证配置无法确认时，发放和修改需在官网个人中心完成，未领取的邀请可在应用内撤回。浏览器与应用分别登录。
- 顶栏铃铛和系统公告均可匿名访问。公告按官网更新时间倒序展示，优惠码可点按复制。标签由客户端归类，含图片的公告提供官网完整原文入口。已读时间与体验卡使用的随机安装标识保存在单独的本机 DataStore。

## 用量分析与请求日志

- 「统计」默认显示近 7 天的用量。切换周期可查看请求花费、额度扣减明细、请求数、总 Tokens 和思考量，以及按请求数排序的模型和各套餐的已用额度。
- 趋势图可切换费用、请求数或 Tokens。点按或横向拖动选中时段，点击「查看该时段日志」即可筛选。首尾时段只包含查询范围内的部分。点按模型按全名筛选，返回用量分析时保留图表位置。
- 点按概览花费卡查看今日日志，在密钥菜单中选择「查看使用记录」可按 ID 筛选日志。日志支持北京时间预设和自定义起止日期时间，也可按模型、API Key、扣费来源、协议和状态组合筛选。点按标签中的 × 可清除条件。
- 日志每页 20 条，翻页时起止时间固定。下拉刷新会更新相对时间范围。点击汇总条展开五维 Token，点击记录查看接入点、扣费来源和耗时等详情。日志仅在当前账号内存中保留当前页，离页取消请求。

## API 密钥

- 在「密钥」中按名称或前缀搜索，切换全部、近 30 天、近 7 天或今日。汇总覆盖列表中的全部密钥，搜索只过滤卡片。
- 点按卡片查看单 Key 详情，可按时间、模型、状态和协议筛选请求。RPM 和 TPM 来自官网统计。活跃订阅每日消耗覆盖整个账号，点按可查看各额度日与各套餐的明细。
- 在 ⋮ 菜单中编辑渠道与计费设置、查看或复制本机密钥、重命名、轮换、撤销或永久删除。日限额和月限额按 UTC+8 自然日、自然月累计套餐与余额消费。普通白名单留空不限，启用 IP 保护的密钥需要明确确认才能允许任意 IP。
- 创建和轮换只发送一次，超时后请先刷新列表核对。轮换时旧副本会被锁定。新值加密保存后进入配置，保存或跳过配置均需通过系统认证才能查看密钥。保存失败可在当前会话重试本机保存，退出账号或结束进程会丢失待保存值。
- 密钥明文无法从列表找回。确认撤销或永久删除成功后，应用也会移除对应的本机副本。

## 状态与模型广场

三个子页对访客和已登录用户都开放，全部使用匿名 GET。概览访客卡片和「我的」里的模型广场入口也会打开原生页面。

- **渠道状态**支持 24 小时、3 天、1 周，分别以 1、3、6 小时为一格，按时间从左到右展示最差已知状态。灰色表示无有效样本。可收起渠道、搜索模型、只看当前波动和异常。每个区间缓存 60 秒，限流时共享冷却，失败只显示同区间的旧数据并标注。
- **线路测速**并发请求三条线路的 `/v1/models`，只计到响应头，超时 6 秒。HTTP 200 和 401 参与推荐。本机 HTTP 往返耗时 ≠ 模型推理首字延迟。点复制图标可取得不含路径的 BASE_URL，最后一次成功推荐保存在本机 DataStore。
- **模型广场**支持模型名搜索、速度切换和组合筛选。点模型名复制，点长上下文选项切换报价。`/M` 表示每百万 Tokens。首选全球线路，公开价格缓存 5 分钟，可下拉刷新。接入点用于切换线路倍率，公开渠道分组只用于浏览。官网匿名接口未提供账号渠道倍率，选择试算倍率后显示本机参考价，实际扣费以账号账单为准。

## 登录和本机安全

- 登录页可切换邮箱验证码和密码登录。发码前仅在官网明确返回 `turnstile_enforced=false` 时继续。官网要求人机验证或设置无法确认时，可通过 Custom Tabs 打开官网。Google、GitHub 和 Linux.do 登录只在浏览器中生效。
- 邮箱验证码支持粘贴 1～6 位，TOTP 使用独立的 6 位数字输入框。验证码重发遵循服务端间隔。间隔缺失时在当前会话按规范化邮箱防重。账号锁定只展示服务端提供的重试建议。
- 「记住登录」默认关闭。开启后仅将 Android Keystore 加密的 JWT 写入本机。登录和恢复都需要 `/api/auth/me` 确认身份。退出或账号请求收到 401 时立即清除本应用会话和缓存，保留隔离的密钥密文。
- 账号请求只访问 `https://www.krill-code.com`，响应上限 2 MiB。匿名渠道状态和公告响应上限 8 MiB。两者均禁用 Cookie 和重定向。三条线路独立测速，返回 401 表示匿名请求已到达服务端。
- 保险库按用户和密钥 ID 隔离，使用 AES-256-GCM 和 Android Keystore RSA-OAEP 封装。每次查看或复制均要求强生物识别或设备锁屏凭据。应用退到后台时取消认证、清空可见密钥。会话和保险库位于 `noBackupFilesDir`，云备份和设备迁移仅允许外观设置。

## 开发与验收

使用 JDK 25 和 Android SDK，配置环境变量 `ANDROID_HOME` 或在本地 `local.properties` 中设置 `sdk.dir`。使用 Android Studio 打开工程根目录。命令行环境可执行以下命令。

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
"$ANDROID_HOME/cmdline-tools/latest/bin/android" sdk install platforms/android-37.2
"$ANDROID_HOME/cmdline-tools/latest/bin/android" sdk install build-tools/37.0.0

./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleRelease
bash tools/release-apk.test.sh
```

- 调试版位于 `app/build/outputs/apk/debug/app-debug.apk`。
- 经 R8 完整优化和资源压缩的未签名版位于 `app/build/outputs/apk/release/app-release-unsigned.apk`。
- 测试使用 Ktor MockEngine、可控时钟和临时目录，覆盖认证流程、响应上限、一次性写入、匿名请求隔离、渠道历史聚合、测速超时与推荐、模型筛选与多模态报价、会话失效、密钥编解码与隔离、轮换保护、渠道互斥、白名单和限额校验、缓存、外观设置、路由栈、北京时间分桶、协议映射、日志筛选与分页。JVM 测试使用临时密钥，系统认证仍需在设置了锁屏凭据的 Android 设备上验证。
- 发布脚本测试在临时目录内生成一次性 PKCS#12 密钥并校验签名产物，无需正式密钥，不改动 `dist/`。

## 技术栈

版本目录见 [gradle/libs.versions.toml](gradle/libs.versions.toml)，构建配置见 [app/build.gradle.kts](app/build.gradle.kts)。Wrapper 固定分发包 SHA-256。使用 AGP 内置 Kotlin 支持，编译器与 Compose、Serialization 插件版本一致。

| 组件 | 版本 |
| --- | --- |
| Gradle / Android Gradle Plugin / R8 | 9.9.4 / 9.5.3 / 9.5.29 |
| Kotlin、Compose 编译器插件、Serialization 插件 | 2.5.0 |
| JDK / JVM 字节码 | 25 / 21 |
| minSdk / compileSdk / targetSdk / Build Tools | 34 / 37.2 / 37 / 37.0.0 |
| Compose BOM / UI、Foundation / Material 3 / Material Icons Extended | 2026.12.00 / 1.13.1 / 1.5.0 / 1.7.8 |
| Navigation 3 Runtime、UI / Lifecycle ViewModel、Runtime Compose | 1.2.2 / 2.11.1 |
| Activity Compose / Core KTX / Browser / DataStore Preferences | 1.13.1 / 1.20.0 / 1.10.0 / 1.3.0 |
| Ktor Core、OkHttp、Content Negotiation、Kotlinx JSON、Mock | 3.6.3 |
| kotlinx.serialization JSON / kotlinx.coroutines Android、Test | 1.13.0 / 1.11.0 |
| Coil Compose / JUnit | 3.7.0 / 4.13.2 |

[Android 17 QPR2](https://developer.android.com/blog/posts/android-17-qpr-2-is-live-in-aosp) 提供 37.2 编译平台，[targetSdk 只指定主版本](https://developer.android.com/studio/publish/versioning)。[Kotlin 的完全支持表](https://kotlinlang.org/docs/gradle-configure-project.html) 对 2.5.0 列到 Gradle 9.8.1 和 AGP 9.4.1。此工程使用 [AGP 9.5](https://developer.android.com/build/releases/agp-9-5-0-release-notes) 和 Gradle 9.9.4，通过本地构建、单测、Lint 和 release 签名验证。

[Material 3 1.5.0](https://developer.android.com/jetpack/androidx/releases/compose-material3) 提供 `MaterialExpressiveTheme`。加载指示器 `LoadingIndicator` 的实验性 API 标注仅限于 `LoadingState`。

## 工程目录

```text
.
├── settings.gradle.kts · build.gradle.kts · gradle.properties
├── gradlew · gradlew.bat
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── app/
│   ├── build.gradle.kts · proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml · res/ · assets/licenses/
│       │   └── java/com/hanserwei/krill_monitor/
│       │       ├── MainActivity.kt · AccountViewModel.kt · AppearanceViewModel.kt
│       │       ├── navigation/        Navigation 3 强类型路由和五标签框架
│       │       ├── core/
│       │       │   ├── designsystem/ Expressive 主题、色彩、形状、排版和组件
│       │       │   ├── model/        UTC+8 时间、十进制金额、结果和错误
│       │       │   ├── network/      账号和匿名客户端、响应上限、冷却和内存缓存
│       │       │   ├── security/     Keystore 会话、密钥保险库和系统认证
│       │       │   ├── settings/     DataStore 外观偏好、公告已读时间、线路推荐和安装标识
│       │       │   └── ui/           加载、空态、重试、Custom Tabs 和剪贴板
│       │       └── feature/
│       │           ├── auth/ · overview/ · announcements/ · analytics/
│       │           └── keys/ · status/ · profile/
│       └── test/java/com/hanserwei/krill_monitor/
├── .github/workflows/ci.yml
└── tools/release-apk.sh · tools/release-apk.test.sh
```

## 签名与发布

[CI](.github/workflows/ci.yml) 会在推送 master、提交 Pull Request、推送版本标签和手动运行时构建调试版、运行单测和 Lint、测试 release 签名流程并上传调试 APK。标签发布任务单独保存 R8 的 `mapping.txt`。

本地发布使用工作区外的 PKCS#12 密钥库，别名为 `krill-monitor`，密钥密码与密钥库密码相同。设置 `ANDROID_KEYSTORE_PATH` 和 `ANDROID_KEYSTORE_PASSWORD` 后运行 `./tools/release-apk.sh v0.2.3`。标签必须匹配模块的 `versionName`。

[发布脚本](tools/release-apk.sh) 调用 `./gradlew assembleRelease`，随后执行 16 KiB 原生库对齐、签名和验签，检查包名、版本、SDK 和调试标志，并逐字节比对 APK 中的三份协议文件。输出为 `dist/krill-monitor-<版本>.apk`、`dist/SHA256SUMS` 和 `dist/ANDROID-SIGNING-CERT.txt`。

正式发布前更新 `versionCode` 和 `versionName`，添加 `docs/releases/<标签>.md`，配置仓库 Secrets 中的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`，再推送对应的 `vX.Y.Z` 标签。

## 接口与许可

[接口记录](docs/krill-api.md)列出官网概览、公告、用量分析、日志、密钥、渠道状态和模型广场契约、联调范围及历史背景。项目使用 [MIT License](LICENSE)，第三方组件见[第三方声明](THIRD_PARTY_NOTICES.md)。修改协议时请同步更新 `app/src/main/assets/licenses/`，由[发布测试](tools/release-apk.test.sh)校验。
