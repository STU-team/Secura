# Secura

[![top language](https://img.shields.io/github/languages/top/STU-team/Secura)](https://github.com/STU-team/Secura)
[![last commit](https://img.shields.io/github/last-commit/STU-team/Secura)](https://github.com/STU-team/Secura/commits/main)
[![license](https://img.shields.io/github/license/STU-team/Secura)](https://github.com/STU-team/Secura/blob/main/LICENSE)

Secura（安引）：面向中老年用户的手机智能引导助手，适老化辅助软件。

长辈在使用手机时一键唤起，应用识别当前页面，通过屏幕高亮与慢速语音分步引导完成操作；遇到广告诱导、支付充值等高风险页面时先停下并提醒。全程只做引导，不自动点击、不接管设备、不读取密码与验证码。

- 参赛方向：AI 融入日常
- 架构依赖方向：`app` → `core-flow` → `core-recognize`（其中 `core-flow -> core-recognize`，`core-recognize` 不依赖上层模块，禁止反向依赖）

## 功能

| 能力 | 入口 | 说明 |
| --- | --- | --- |
| 一键唤起 | 通知栏按钮、音量键、手动开启语音唤醒 | 语音唤醒默认关闭，手动开启只需麦克风；普通话关键词本机离线识别（语言固定 zh）；前摄复核默认关闭 |
| 页面识别 | `core-recognize` | 采集当前页面节点，按场景规则判断广告、购物直播、普通直播、小游戏、游戏、特效拍摄、支付、设置等页面类型与风险等级 |
| 软件使用引导 | 引导中心 → 准备页 → 详情页（`usageguide/`） | 选择带着做 L1、少提示 L2、自己试 L3，跨应用按步骤圈选与短句提示，非视频课程，可随时退出 |
| 三阶段撤架 | `core-flow/.../ScaffoldingPolicy.kt` + A-21 | L1 圈框加完整提示；L2 先短句 8 秒后再圈并播报；L3 先只给目标，25 秒未操作或连错 2 次自动降到 L2 给完整帮助 |
| 走丢恢复 | `core-flow/.../RecoveryPolicy.kt` + A-21 | 偏离引导页提示用户自己点返回、目标在屏外提示滑动查找；不自动点击，连续返回失败建议重讲当前步 |
| 复习卡与常用信息 | `ReviewCardActivity`、`FamilyPresetActivity` | 练完的课程在本机生成复习卡与再练入口；家人备注、电话、住址别名只存本机，可一键清除 |
| 慢速播报 | `core-flow/speak` | 句子切分、语速控制、播放队列，支持中断与重播 |
| 风险拦截 | `app/guard` | 命中广告诱导、支付充值等页面时中止引导并提示 |
| 账号与家庭社区 | `app/account`、`FamilyActivity` | 登录、家庭成员与协助入口 |

## 一次引导的流程

1. 长辈从引导中心选功能进入准备页（权限与准备检查，可选 L1/L2/L3 档位），也可手动开启语音唤醒后喊关键词或点通知栏按钮进入
2. `capture` 采集当前页面快照，交给 `core-recognize` 判定场景
3. `core-flow` 的 `LessonEngine`（C-15）维护会话状态，C-16 按用户操作信号与页面结果裁决是否推进，C-17 决定提示深度，C-18 在走丢时给恢复提示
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
├── permission/                     权限检查与 A-24 权限/敏感输入框/窗口采集收口策略
├── screen/                         屏幕尺寸环境与坐标映射
├── voice/                          关键词唤醒、人脸复核
└── account/                        账号存储

core-flow/src/main/java/com/stuteam/secura/flow/
├── GuideState.kt                   状态定义
├── GuideStateMachine.kt            早期状态机
└── speak/                          句子切分、播放队列、语速

core-recognize/src/main/java/com/stuteam/secura/recognize/
└── RecognitionResult.kt            识别结果模型
```

## 权限与隐私

| 权限 | 用途 | 说明 |
| --- | --- | --- |
| 无障碍服务 | 读取当前页面节点、定位可点击控件 | 需用户在系统设置中手动开启 |
| 悬浮窗 | 绘制高亮框与提示卡 | 仅引导进行中显示 |
| 麦克风（RECORD_AUDIO） | 手动开启语音唤醒时离线听关键词 | 默认关闭，语音服务 START_NOT_STICKY 不自动重启监听；拒绝麦克风权限仍可完整学完点按引导 |
| 前台服务与通知 | 语音唤醒开启时的麦克风前台服务与常驻通知 | 通知权限未授予不阻断引导；前摄复核默认关闭，Manifest 不声明 CAMERA |

不采集密码、验证码、身份证等输入框里已输入的文本（密码与敏感输入框连提示也不读，普通输入框只读占位提示）；系统权限弹窗、状态栏与锁屏期间不采集页面快照；不上传页面截图与录音；学习进度、练习档位与家庭常用预置存本机 SharedPreferences，可在常用信息页一键清除；语音运行时与离线语音识别模型按固定版本与 SHA256 由 `scripts/download-models.*` 本地下载，不随仓库分发。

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

## 功能与入口

主界面只有两页，底部胶囊切换：首页是权限与唤起说明，我的页放账号、家庭社区、隐私说明、应用设置与版本。

- 唤起：推荐从引导中心选课进入准备页开始跟练；语音唤醒默认关闭，手动开启后喊小安小安（只需麦克风权限，前摄复核关闭）或点通知栏立即开启引导
- 引导：高亮圈出下一步该点的位置，配一条大字提示；退出引导按钮默认在屏幕中下位置，若挡住高亮目标再让到顶部
- 拦截：付款、验证码类页面只提醒不代点
- 兜底：认不出当前页面时明确说不确定，给退出路径

## 账号与家庭社区

代码在 `app/src/main/java/com/stuteam/secura/account/`，界面只依赖 `AccountStore` 接口，换后端只换实现。

- 登录：手机号加 6 位验证码，未注册的号码自动建号，老人在设置里不用先走注册流程
- 注册：手机号、验证码、6 位以上密码，密码存 SHA-256，不存明文
- 家庭：家长建家庭后拿到 6 位邀请码，子女用码加入，成员名额按空缺自动分配老人与子女身份
- 存储：SharedPreferences `secura_account`，键为 `accounts`、`families`、`current`、`family_of_<手机号>`；跨设备不同步
- 演示验证码固定 123456，接真实短信只改 `LocalAccountStore` 里的一处校验

## 持续集成

`.github/workflows/android.yml` 在任意分支 push 与 PR 时跑一次编译检查：JDK 21、下载语音依赖（命中缓存则跳过）、`:app:assembleDebug`、APK 作为 artifact 保留七天。`main` 已开分支保护，需要 PR 且 build 检查通过才能合并。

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
