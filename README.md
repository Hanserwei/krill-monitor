# Krill Monitor

Krill Monitor 是面向 Android 14 及以上系统的 Krill 非官方客户端，与 Krill 官方无隶属关系。

## 当前功能

| 标签 | 可用内容 |
| --- | --- |
| 概览 | 登录和访客入口、账户功能快捷方式、渠道状态和模型广场 |
| 统计 | 访客登录引导和已登录空态 |
| 密钥 | 仅列出当前账号的本机密钥，查看与复制各需一次系统认证 |
| 状态 | 匿名刷新渠道概况，独立测量三条线路的 HTTP 延迟，打开官网状态页和模型广场 |
| 我的 | 登录与退出、跟随系统、浅色或深色，切换动态取色，打开官网服务和本地开源许可 |

默认跟随系统并开启 Material You 动态取色。关闭动态取色后使用 Krill 品牌色。外观保存在 Preferences DataStore。各页右上角可打开「关于应用」，点按版本号可复制。

## 登录和本机安全

- 登录页可切换邮箱验证码和密码登录。发码前仅在官网明确返回 `turnstile_enforced=false` 时继续。官网要求人机验证或设置无法确认时，可通过 Custom Tabs 打开官网。Google、GitHub 和 Linux.do 登录只在浏览器中生效。
- 邮箱验证码支持粘贴 1～6 位，TOTP 使用独立的 6 位数字输入框。验证码重发遵循服务端间隔。间隔缺失时在当前会话按规范化邮箱防重。账号锁定只展示服务端提供的重试建议。
- 「记住登录」默认关闭。开启后仅将 Android Keystore 加密的 JWT 写入本机。登录和恢复都需要 `/api/auth/me` 确认身份。退出或账号请求收到 401 时立即清除本应用会话和缓存，保留隔离的密钥密文。
- 账号请求只访问 `https://www.krill-code.com`，响应上限 2 MiB。匿名渠道状态响应上限 8 MiB。两者均禁用 Cookie 和重定向。三条线路独立测速，返回 401 表示匿名请求已到达服务端。
- 保险库按用户和密钥 ID 隔离，使用 AES-256-GCM 和 Android Keystore RSA-OAEP 封装。每次查看或复制均要求强生物识别或设备锁屏凭据。应用退到后台时取消认证、清空可见密钥。会话和保险库位于 `noBackupFilesDir`，云备份和设备迁移仅允许外观设置。

远端密钥创建、轮换和用量查询界面仍待接入。当前提供一次性写请求通道和本机保险库，空库没有可查看的密钥。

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
- 测试使用 Ktor MockEngine、可控时钟和临时目录，覆盖认证流程、响应上限、一次性写入、匿名测速、会话失效、密钥编解码与隔离、缓存、外观设置和路由栈。JVM 测试使用临时密钥，系统认证仍需在设置了锁屏凭据的 Android 设备上验证。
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
│       │       │   ├── settings/     DataStore 外观偏好
│       │       │   └── ui/           加载、空态、重试、Custom Tabs 和剪贴板
│       │       └── feature/
│       │           ├── auth/ · overview/ · analytics/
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

[接口记录](docs/krill-api.md)保存后续接入所需的历史背景。项目使用 [MIT License](LICENSE)，第三方组件见[第三方声明](THIRD_PARTY_NOTICES.md)。修改协议时请同步更新 `app/src/main/assets/licenses/`，由[发布测试](tools/release-apk.test.sh)校验。
