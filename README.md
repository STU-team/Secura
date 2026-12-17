# Secura

[![top language](https://img.shields.io/github/languages/top/STU-team/Secura)](https://github.com/STU-team/Secura)
[![last commit](https://img.shields.io/github/last-commit/STU-team/Secura)](https://github.com/STU-team/Secura/commits/main)
[![license](https://img.shields.io/github/license/STU-team/Secura)](https://github.com/STU-team/Secura/blob/main/LICENSE)

Secura（安引）：面向中老年用户的手机智能引导助手，适老化辅助软件。

长辈在使用手机时一键唤起，应用识别当前页面，通过屏幕高亮与慢速语音分步引导完成操作；遇到广告诱导、支付充值等高风险页面时先停下并提醒。全程只做引导，不自动点击、不接管设备、不读取密码与验证码。

- 参赛方向：AI 融入日常
- 调用链路：`core-recognize`（识别）→ `app`（渲染）→ `core-flow`（状态机与播报）

## 功能

| 能力 | 入口 | 说明 |
| --- | --- | --- |
| 一键唤起 | 音量键、语音关键词 | 无障碍服务与常驻服务提供双通道触发，无需解锁后翻找图标 |
| 页面识别 | `core-recognize` | 采集当前页面节点，按场景规则判断页面类型与风险等级 |
| 分步引导 | `app/guide` | 悬浮高亮目标控件，配合提示卡逐步推进，可随时退出 |
| 慢速播报 | `core-flow/speak` | 句子切分、语速控制、播放队列，支持中断与重播 |
| 风险拦截 | `app/guard` | 命中广告诱导、支付充值等页面时中止引导并提示 |
| 账号与家庭社区 | `app/account`、`FamilyActivity` | 登录、家庭成员与协助入口 |

## 一次引导的流程

1. 长辈按音量键或说出关键词，`voice` 模块完成唤醒（可选前摄人脸复核）
2. `capture` 采集当前页面快照，交给 `core-recognize` 判定场景
3. `core-flow` 的状态机根据场景与上一步结果决定下一步动作
4. `guide` 在高亮层绘制目标控件，`speak` 按队列播报对应话术
5. 命中风险页面时由 `guard` 接管，停止推进并给出提示

## 代码地图

```text
app/src/main/java/com/stuteam/secura/
├── MainActivity.kt                 主界面与入口
├── FamilyActivity.kt               家庭社区
├── LoginActivity.kt                登录
├── ProfileActivity.kt              个人中心
├── PrivacyActivity.kt              隐私说明
├── access/                         无障碍服务、音量键触发
├── capture/                        页面快照采集、识别请求
├── guide/                          引导 / 兜底 / 风险三类悬浮层
├── guard/                          风险拦截控制
├── permission/                     权限检查
├── screen/                         屏幕尺寸环境与坐标映射
├── voice/                          关键词唤醒、人脸复核
└── account/                        账号存储

core-flow/src/main/java/com/stuteam/secura/flow/
├── GuideState.kt                   状态定义
├── GuideStateMachine.kt            状态机
└── speak/                          句子切分、播放队列、语速

core-recognize/src/main/java/com/stuteam/secura/recognize/
└── RecognitionResult.kt            识别结果模型
```

## 权限与隐私

| 权限 | 用途 | 说明 |
| --- | --- | --- |
| 无障碍服务 | 读取当前页面节点、定位可点击控件 | 需用户在系统设置中手动开启 |
| 悬浮窗 | 绘制高亮框与提示卡 | 仅引导进行中显示 |
| 麦克风 | 离线关键词唤醒 | 关键词模型本地运行，音频不出设备 |
| 摄像头 | 前摄人脸复核 | 单次调用，不保存画面 |
| 前台服务 | 保持唤醒与引导 | 服务运行期间常驻通知 |

不读取密码与验证码输入框内容；不上传页面截图与录音；语音运行时与关键词模型按固定版本与 SHA256 本地下载，不随仓库分发。

## 目录结构

```text
Secura/
├── app/                     Android 主模块，界面、悬浮层、无障碍服务、权限
├── core-recognize/          页面识别与场景规则
├── core-flow/               引导状态机与语音播报
├── gradle/                  Gradle wrapper
├── docs/                    全部文档
├── scripts/                 模型下载脚本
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
- `build-tools` 固定 35.0.0，`compileSdk` 34，`minSdk` 26，`targetSdk` 34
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

| 文档 | 内容 |
| --- | --- |
| `docs/任务分工.md` | 任务拆分、开发计划与验收标准 |
| `docs/CONTRIBUTING.md` | 协作规范与提交流程 |
| `docs/架构决策.md` | 关键架构选择与取舍 |
| `docs/话术库.md` | 各场景引导话术 |
| `docs/测试记录.md` | 测试执行记录 |
| `docs/性能数据.md` | 启动、识别与播报耗时 |
| `docs/用户验证.md` | 目标用户试用反馈 |
| `docs/需求变更.md` | 需求变更记录 |
| `docs/AI交互记录.md` | 开发过程中的 AI 辅助记录 |
| `docs/材料/` | 项目计划书、技术研究报告、设计与创新性分析、开发与测试文档等参赛材料 |

## 贡献者

| 贡献者 | 负责范围 |
| --- | --- |
| 易雨杰（[@yyj138](https://github.com/yyj138)） | Android 客户端与悬浮交互、语音双通道唤醒（A-3 及后续）、引导层、界面视觉体系（莫兰迪雾绿与液态玻璃）、账号与家庭社区模块 |
| STU-team 其他成员 | 页面识别与场景规则、引导状态机与语音播报，详见提交历史 |