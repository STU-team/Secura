# Secura

Secura（安引）：面向中老年用户的手机智能引导助手，适老化辅助软件。

长辈在使用手机时一键唤起，应用识别当前页面，通过屏幕高亮与慢速语音分步引导完成操作；遇到广告诱导、支付充值等高风险页面时先停下并提醒。全程只做引导，不自动点击、不接管设备、不读取密码与验证码。

- 参赛方向：AI 融入日常
- 调用链路：`core-recognize`（识别）→ `app`（渲染）→ `core-flow`（状态机与播报）

## 目录结构

```
Secura/
├── app/                     Android 主模块，界面、悬浮层、无障碍服务、权限
├── core-recognize/          页面识别与场景规则
├── core-flow/               引导状态机与语音播报
├── gradle/                  Gradle wrapper
├── docs/                    全部文档
├── settings.gradle.kts      模块声明
├── build.gradle.kts         插件与版本
├── gradle.properties        构建参数
├── gradlew 与 gradlew.bat   构建入口
└── README.md                仓库首页
```

根目录那五个 Gradle 文件（`settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`gradlew`、`gradlew.bat`）必须留在根目录，这是 Gradle 的硬性要求，挪走就无法识别工程。文档统一放 `docs/`，代码各自在自己的模块目录里。

## 构建

首次拉取后，在项目根目录新建 `local.properties`，写入本机 SDK 路径：

```
sdk.dir=D\:\\Android\\android-sdk
```

语音唤醒要用的运行时与模型不进仓库，先跑一次下载脚本（约 70MB，校验 SHA256）：

```
powershell -ExecutionPolicy Bypass -File scripts\download-models.ps1
```

国内直连 GitHub 慢时走镜像：

```
powershell -ExecutionPolicy Bypass -File scripts\download-models.ps1 -Proxy https://gh-proxy.com/
```

脚本会把 `sherpa-onnx.aar` 放进 `app/libs/`，把关键词模型放进 `app/src/main/assets/kws/`，两者都已被 `.gitignore` 排除。

然后执行：

```
gradlew.bat :app:assembleDebug
```

- 需要 JDK 17 及以上，本机可用 `JAVA_HOME=D:\java21`
- `build-tools` 固定 35.0.0，`compileSdk` 34
- `local.properties` 已被忽略，不要提交
- 项目路径含中文，已在 `gradle.properties` 打开 `android.overridePathCheck` 放行
- 只打 `arm64-v8a` 与 `x86_64` 两个架构（真机与模拟器），否则语音模型会让包体翻倍
- 若 Gradle 报代理连接失败（本机 `gradle.properties` 里配了 127.0.0.1:7890 但代理未开），加 `-Dhttp.nonProxyHosts=* -Dhttps.nonProxyHosts=*` 绕过

## 第三方组件

| 组件 | 版本 | 许可证 | 用途 |
| --- | --- | --- | --- |
| sherpa-onnx | 1.12.18 | Apache-2.0 | 离线关键词检测，听是否喊 安引 |
| sherpa-onnx-kws-zipformer-zh-en-3M | 2025-12-20 | Apache-2.0 | 上面的关键词模型 |
| ML Kit face-detection | 16.1.7 | Google SDK 条款 | 前摄复核时判断有没有人脸 |

模型与运行时通过 `scripts/download-models.*` 按固定版本与 SHA256 拉取，不随仓库分发。

## 分支

- `main`：只接受 PR，不直接提交
- `app`：Android 客户端与悬浮交互
- `recognize`：页面识别与场景规则
- `flow`：引导状态机与语音播报

## 文档

- 任务分工与开发计划：`docs/任务分工.md`
- 协作规范：`docs/CONTRIBUTING.md`
- 话术库：`docs/话术库.md`
- 测试记录：`docs/测试记录.md`
