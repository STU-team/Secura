# AI 交互记录

日常流水，按时间追加。材料《AI 辅助编程交互记录》从这里摘取代表性条目。

## 字段说明

- 工具：具体到产品名与用途，例如代码生成、报错排查
- 采纳：直接采用 / 修改后采用 / 未采用
- 人工修改：写清改了哪里，不写「稍作调整」这类空话

## 记录

| 日期 | 成员 | 工具 | 任务 | 输入要点 | AI 产出 | 采纳 | 人工修改 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-16 | A | 豆包 | 搭建 Gradle 工程骨架 | 三模块结构、compileSdk 34、同包名规则 | 三个模块的 build.gradle.kts 与 settings.gradle.kts | 修改后采用 | 补 wrapper 缺失文件，路径含中文加 overridePathCheck |
| 2026-12-16 | A | 豆包 | 排查构建失败 | PKIX 证书错误、build-tools 34 缺失、中文路径报错 | 三类原因的定位与改法 | 修改后采用 | 代理写进用户级配置不进仓库，build-tools 显式钉 35.0.0 |
| 2026-12-16 | A | 豆包 | 实现悬浮按钮与音量键唤起 | 需可拖动吸边、长按 0.5 秒、任意界面可用 | FloatingEntryView 与 VolumeKeyTrigger 初版 | 修改后采用 | 增加音量恢复，改自绘避免新增图片资源 |
| 2026-12-16 | A | 豆包 | 实现引导层渲染 | 遮罩挖洞、圈选、提示条不超两行 | GuideOverlayView 初版 | 修改后采用 | 补安全区取交集，提示条超出底部时翻到上方 |
| 2026-12-16 | A | 豆包 | 整理 Android Studio 启动报错 | 报错截图与进程信息 | 锁冲突定位与处理步骤 | 直接采用 | 无 |
| 2026-12-17 | C | 豆包 | 实现 C-3 语音播报模块 | 按分工 C-3：默认 0.8 倍速可调 0.6–1.0、长句断句、0.3 秒起播延迟、打断/重播/静音、无引擎降级；纯 Kotlin 层可单测 | SpeechSpeed、SentenceSplitter、SpeakQueue、SpeechSpeaker 与 22 个单测 | 修改后采用 | 起播延迟改为主线程 Handler 延迟喂句；修正静音状态迁移；补全队列重播与单测；以 main 表格格式追加本条 |
| 2026-12-18 | C | 豆包 | 实现 C-4 话术资源化与加载 | 六个场景话术落结构化资源，按场景+步骤索引加载，缺项兜底不崩溃，支持占位符插值 | SceneScript、ScriptLoader、ScriptInterpolator、AssetScriptLoader、scripts.json 与 11 个单测 | 修改后采用 | 未新增第三方 JSON 库，解析用 Android 内置 org.json；内置纯 Kotlin 表作为 JSON 解析失败的回退；补越界与缺失占位符用例 |
| 2026-12-18 | C | 豆包 | 话术精简与播报前提示音 | 六场景播报句压到短句口语、一句 ≤16 字；提示音缓和不惊吓，用 ToneGenerator；每句前响，两句间隔 ≤5 秒则不响 | ChimeGate（间隔规则，可单测）、ChimePlayer（ToneGenerator 短音）、SpeechSpeaker 接入、话术双数据源同步精简，新增 5 个 ChimeGate 用例并更新话术断言 | 修改后采用 | const val 移入 companion object；提示音走通知声道、音量 60、180ms；≤5s 阈值与规则抽离到纯 Kotlin 层，绑定层只发声 |
| 2026-12-18 | C | 豆包 | 停用提示音并补唤醒应答句 | 撤销播报前提示音接入（代码保留备用）；唤醒词改「小安小安」；C 侧先备好命中唤醒后的应答句「我在」，进入引导前播报 | ReplyScript/ReplyLoader（纯 Kotlin 应答句表，可单测）、AssetScriptLoader 解析 replies 段回退内置表、SpeechSpeaker.replyToWake() 应答接口、keywords.txt 换词，新增 3 个 ReplyLoader 用例 | 修改后采用 | 提示音类与单测保留但 SpeechSpeaker 不再调用；应答句与场景话术分离成独立 ReplyLoader；JSON replies 段缺失时回退内置表；唤醒词换词后的命中率留待真机验证，A 的服务编排（应答后再 enter）本轮未接 |
| 2026-12-26 | B | Codex | 合并主线并按 B-14 至 B-25 检查 | 保留两方测试记录，核查课程加载、直达入口与风险边界 | 修订加载器、匹配器、判定器，新增 8 项回归并核查 APK 资源 | 单测通过，待真机验证 | 记录 A 采集隐私及 C 推进联调项，未使用真实个人数据 |
| 2026-12-28 | C | 豆包 | 实现 C-15 引导会话状态机 2.0 | 基于最新 main（7814fa6）重置 flow；九态迁移、错误按步累计、回退清计数、风险安全停止硬锁、退出清空；只消费 core-recognize 的 StepResolution/StepOutcome，不依赖 app 模块 | LessonState/LessonViewState/LessonEngine 与 LessonEngineTest 21 例；core-flow 共 91 例通过、assembleDebug 成功；更新任务分工、测试记录、ADR-034 | 直接采用（单测验证），待人工代码审阅 | 暂无人工改动；提交前需在 Android Studio 复核迁移表与字段命名，A-21 联调时确认 LessonViewState 渲染字段是否够用 |
| 2026-12-28 | C | 豆包 | 实现 C-16 多信号完成判定与防误推进 | 综合 B-19 StepOutcome、A-20 UserActionSignal、洞外误触与几何命中；坐标点对但页面没变不推进、洞外温和提示、长按不足纠正、连续两次误推进防护；core-flow 不得依赖 app | CoreActionSignal DTO、LessonStepCompletionEvaluator（25 例）、LessonVerdictBridge（8 例）、LessonEngine.blockWithReason；core-flow 共 124 例通过；ADR-035 | 修改后采用 | 评审中把 COMPLETED 优先级调到洞外信号之前（洞外触摸不落 App，不能否决延迟到达的页面完成）；A-20 无按压时长，holdDurationMs 设为可空并在缺失时退化为动作类型提示，不臆测时长；测试夹具第二次升级文案需显式传入 |
| 2026-12-28 | C | 豆包 | 实现 C-17 三阶段撤架策略（本地分支 c17-scaffolding，未推远程，等 C-16 PR #19 合并后 rebase） | L1/L2/L3 提示深度；L2 8 秒无正确操作才高亮、L3 两次错误或超时降 L2；按完成次数与用户偏好推荐起始级；不持久化 | ScaffoldingPolicy（无状态推荐/映射）+ ScaffoldingSession（按步计时/错误/揭示，nowMs 注入）+ 18 例单测；core-flow 共 142 例通过；ADR-036 | 修改后采用 | 区分“页面加载超时 step.timeoutMs”与“用户操作超时”，后者才触发 L3 降级（前者归 C-18 走丢恢复）；失败自动降 L2 时 forcedHelp 立即给帮助，正常撤架到 L2 才走 8 秒延迟；手势动画仅 L1、洞外防误触建议与步骤触摸模式正交；修正一处测试把 tick 揭示原因误写成 USER_SELECTED |
| 2026-12-28 | C | 豆包 | 实现 C-18 走丢恢复、滚动探索与 UNKNOWN 兜底（本地 flow，C-17 之后连续提交，最后统一 PR） | 不自动点陌生按钮；连续 3 次回不到路径停止循环建议从当前步重练；空矩形不画误导高亮；目标屏外提示滑动；完全 UNKNOWN 给安全退出 | RecoveryPolicy（五态决策+方向推断+常见包名中文）+ RecoverySession（返回失败计数/换步清零/重启保持）+ 17 例单测；core-flow 共 159 例通过；ADR-037 | 修改后采用 | 用 RecoverySnapshot 与 B-16/无障碍解耦，策略不读 PageSnapshot；历史路径只存包名/引导标记/步骤标题或应用名（C-23 隐私）；滚动找目标不计入返回失败；修正测试把 failures 误传给快照工厂导致计数恒为 0 的传参错误 |
| 2026-12-28 | C | 豆包 | 实现 C-20 健康/生活/安全 10 项内容包 + 3 套认知题库（本地 flow，连续提交，最后统一 PR） | B-14 全过；2 项 HALF 不越过支付确认；认知课标示意界面、不碰真实付款码/链接；SOS 无真实拨号 | health 4（吃药提醒/天气/挂号 HALF/水电 HALF）+ safety 6（退出广告 P0/SOS 禁拨/骚扰拦截/3 认知课）共 10 JSON；assets/quiz 3 套×4 题；新增全量引导校验与题库校验 2 测试，core-recognize 113 全绿；ADR-039 | 修改后采用 | 先写 HALF 模板验证 STOP_BEFORE_CONFIRM 结构再批量；题库因 B-14 无答题判定类型且 B-20 未完成，独立放 assets/quiz（guides 外避免被 loadCatalog 扫描）并定 schemaVersion=1 暂定契约；广告/厂商包名/微信路径待真机校准，ready 保持 false；catalog 卡片已存在且 id 完全对齐，未改 ready |

| 2026-12-30 | C | 豆包 | 实现 C-21 话术库 2.0、掌握度评估与三步复习卡生成 | 最新 main 8543998（PR#20 flow 已合入、PR#21 合入 A-21/A-23/A-24）；A-22 对接规则（full/short 直接用 hintFull/hintShort，不另写长文案）；A-23 LocalReviewCardBuilder 留替换口；C-15 错误计数与 C-17 档位 | GuidePhraseLibrary/GuidePhraseResolver 四通道+key 回退、ReviewCardGenerator 恰好 3 条≤14 字且只取静态文案、MasteryEvaluator 60/25/15 评分与等级、AssetGuidePhraseLibrary、guide_phrases.json；新增 25 测试，core-flow 184 全绿、assembleDebug 通过；话术库.md 第七节、ADR-040 | 修改后采用 | 不另写全套长话术（遵循 A-22），纠正/鼓励先用通用池+wx_video_call 覆盖，定制句待长辈试用；复习卡隐私用“不接收聊天/页面文本”的输入面保证而非事后过滤；评分阈值为初版，待 C-24 试用校准；未改 app，A-21/A-23 接线与 StepPracticeStat 采集待联调；仅普通话，粤语暂缓 |

| 2026-12-30 | C | 豆包 | 实现 C-22 风险语音打断、HALF 核对清单与 SOS 提醒（本地 flow，随统一 PR） | C-21 已本地提交 3b1025d；A-21 Policy 安全态原本只 onStopSpeaking 不播风险，且 tick/撤架揭示路径可能在安全态补播步骤；C-5 RiskScriptResolver 仅旧护航流程引用；B-20 运行时截断进行中 | GuideSafetyScripts（HIGH/HALF/SOS，挂号/缴费清单细化，复用 C-5 退出句，不朗读 blockReason）、RiskSpeechArbitrator 互斥闸（同临界区 stop+urgent、安全锁丢步骤语音、SOS advisory 不锁、500ms SLA）、SpeakerSpeechSink + SpeechSpeaker.speakImmediate；LessonEngine 清单可注入；app Policy/Controller/Service 接线；新增 18 测试，core-flow 202 全绿（23 XML）、:app:compileDebugKotlin 通过；话术库 7.4、ADR-041、测试记录 | 修改后采用 | 500ms 只保证策略层同步下发，真机 TTS 出声延迟待 C-24；风险原因不进 TTS 防页面敏感文本读出（C-23 隐私），屏幕仍展示；SOS 是 FULL 课故用非锁定提醒避免误锁；app 改动仅语音回调缝，未动 A 的状态机/渲染；B-20 截断判定与清单 UI 待联调 |
| 2026-12-30 | C | 豆包 | 实现 C-23 脱敏学习漏斗、会话清理接口与日志隐私（本地 flow，随统一 PR） | 台账要求只存引导 ID 与统计值、不存页面文本/聊天/截图；退出后引用与 OCR 缓存释放；日志搜不到测试密码/验证码/模拟手机号；C-21 StepPracticeStat 需对齐 retry/dwell；唯一文件日志为 wake_trace.log | learning 包：漏斗模型+Tracker+LessonViewStateBridge+FunnelStore/Codec+FunnelPrivacy+SessionCleaner；StepPracticeStat 默认值扩 retryCount/dwellMs 与 toPracticeStats；app LocalFunnelStore（独立 SP 并纳入一键清除）、Policy stop 释放引用+INTERRUPTED、Service 清 OCR、WakeTrace/识别 logcat 脱敏；新增 26 测试，core-flow 228 全绿（28 XML）、:app:assembleDebug 通过；ADR-042、测试记录、台账与代码地图 | 修改后采用 | 隐私靠“模型无文本字段”的输入面缺失而非事后过滤，redact 仅兜底误传入；回退“上一步”不把离开步误标完成、重进耗时/错误跨访问累计（错误按绝对值增量换算兼容引擎重置）；漏斗仅本机存储不上传；真机日志搜索/堆释放验收与 A-21/A-23 消费 toPracticeStats 待联调 |
