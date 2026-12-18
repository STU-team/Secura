package com.stuteam.secura.recognize

object PageRecognizer {
    private val adLabels = setOf("广告", "赞助广告")
    private val adExitLabels = setOf("跳过", "跳过广告", "关闭广告")
    private val skipCountdown = Regex("""跳过(?:广告)?\s*(?:[0-9]{1,2}\s*(?:[sS]|秒)|\([0-9]{1,2}\s*(?:[sS]|秒)\)|（[0-9]{1,2}\s*(?:[sS]|秒)）)""")

    private val englishAdCountdown = Regex("""Ad\s*:\s*\([0-9]{1,2}:[0-5][0-9]\)""", RegexOption.IGNORE_CASE)
    private val englishAdButtons = Regex("Learn More|Skip Ad", RegexOption.IGNORE_CASE)

    private val gameLabels = setOf("游戏规则", "游戏得分", "游戏结束")
    private val playLabels = setOf("开始游戏", "再玩一次", "再来一局")
    private val informalPlayLabels = setOf("点击开玩", "立即开玩")
    private val loadingLabels = setOf("正在加载", "游戏加载中")
    private val gameTitle = Regex("""\p{IsHan}{0,8}(?:消消乐|连连看|贪吃蛇)""")

    private val gameHelpLabels = setOf("游戏说明", "玩法说明")
    private val englishPlay = Regex("New Game|Play Again|Restart Game", RegexOption.IGNORE_CASE)
    private val englishInstructions = Regex("How to play(?:[:：].*)?", RegexOption.IGNORE_CASE)
    private val englishScore = Regex("Score|High Score|Best Score", RegexOption.IGNORE_CASE)

    private const val SYSTEM_SETTINGS_PACKAGE = "com.android.settings"
    private val settingsLabels = setOf(
        "设置", "系统设置", "显示", "显示设置", "声音与振动", "声音和振动", "网络和互联网",
        "WLAN", "通知", "蓝牙", "应用", "电池", "存储", "隐私", "无障碍",
        "Settings", "Display", "Sound & vibration", "Network & internet",
        "Apps", "Notifications", "Battery", "Accessibility"
    )

    private val liveLabels = setOf("直播", "直播间", "直播中", "正在直播", "主播正在直播")
    private val purchaseLabels = setOf("立即购买", "去购买", "加入购物车", "领券购买", "立即抢购")
    private val shoppingLabels = setOf("购物车", "优惠券", "商品列表", "商品详情", "购物袋", "小黄车")
    private val shoppingCountdown = Regex("""(?:抢购|优惠|活动|限时)\s*(?:倒计时|剩余)\s*[:：]?\s*[0-9]{1,2}:[0-5][0-9]""")


    private val paymentConfirmation = setOf("确认支付", "确认付款", "确认充值", "确认转账")
    private val paymentSubmission = setOf("立即支付", "立即付款", "立即充值", "去支付")
    private val paymentAmount = Regex("""(?:(?:实付|应付|支付金额|充值金额|转账金额)\s*[:：]?\s*[￥¥]?\s*[0-9]+(?:\.[0-9]{1,2})?\s*(?:元)?|[￥¥]\s*[0-9]+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?\s*元)""")
    private val paymentPasswordPrompt = Regex("""(?:请)?输入(?:支付|付款)密码[：:]?""")

    private val verificationButtons = setOf("获取验证码", "发送验证码", "重新获取验证码", "发送短信验证码")
    private val verificationPrompt = Regex("""(?:请)?输入(?:短信|手机)?验证码[：:]?""")
    private val enableBillingLabels = setOf("开启免密支付", "开通免密支付", "确认开通自动续费", "开启自动续费")
    private val billingLabels = setOf("免密支付", "自动续费")
    private val confirmBillingLabels = setOf("确认开通", "同意并开通")
    private val clearDataLabels = setOf("清除数据", "清空应用数据")
    private val confirmClearDataLabels = setOf("确认清除数据", "确认清空应用数据")
    private val confirmClearLabels = setOf("确认清除", "确定清除")


    fun recognize(snapshot: PageSnapshot): RecognitionResult {
        recognizeHighRisk(snapshot)?.let { return it }
        val nodes = snapshot.nodes
        val scene = if (snapshot.packageName == SYSTEM_SETTINGS_PACKAGE) {
            if (nodes.any { it.hasLabel(settingsLabels) }) SceneType.SETTINGS else SceneType.UNKNOWN
        } else {
            listOfNotNull(
                SceneType.AD.takeIf { matchesAdvertisement(nodes) },
                SceneType.MINI_GAME.takeIf { matchesMiniGame(nodes) },
                SceneType.LIVE_SHOPPING.takeIf { matchesLiveShopping(nodes) }
            ).singleOrNull() ?: SceneType.UNKNOWN
        }

        return when (scene) {
            SceneType.AD -> RecognitionResult(
                sceneType = scene,
                riskLevel = RiskLevel.LOW,
                confidence = 0.8f,
                title = "广告页面",
                speakText = "这可能是广告页面。"
            )

            SceneType.MINI_GAME -> RecognitionResult(
                sceneType = scene,
                riskLevel = RiskLevel.LOW,
                confidence = 0.8f,
                title = "小游戏页面",
                speakText = "这可能是小游戏页面。"
            )

            SceneType.LIVE_SHOPPING -> RecognitionResult(
                sceneType = scene,
                riskLevel = RiskLevel.MEDIUM,
                confidence = 0.8f,
                title = "直播购物页面",
                speakText = "这可能是直播购物页面，请先确认页面信息。"
            )

            SceneType.SETTINGS -> RecognitionResult(
                sceneType = scene,
                riskLevel = RiskLevel.LOW,
                confidence = 0.8f,
                title = "系统设置页面",
                speakText = "这是系统设置页面。"
            )

            else -> RecognitionResult(
                sceneType = SceneType.UNKNOWN,
                riskLevel = RiskLevel.LOW,
                confidence = 0f,
                title = "未识别页面",
                speakText = ""
            )
        }
    }

    private fun recognizeHighRisk(snapshot: PageSnapshot): RecognitionResult? {
        val nodes = snapshot.nodes
        val hasAmount = nodes.any { it.matchesLabel(paymentAmount) }
        val hasPayment = nodes.any { it.clickable && it.hasLabel(paymentConfirmation) } ||
            (hasAmount && nodes.any {
                it.hasLabel(paymentConfirmation) || (it.clickable && it.hasLabel(paymentSubmission))
            }) || nodes.any { it.matchesLabel(paymentPasswordPrompt) }
        val hasVerification = nodes.any {
            it.matchesLabel(verificationPrompt) || (it.clickable && it.hasLabel(verificationButtons))
        }
        val hasBillingChange = nodes.any { it.clickable && it.hasLabel(enableBillingLabels) } ||
            (nodes.any { it.hasLabel(billingLabels) } && nodes.any {
                it.clickable && it.hasLabel(confirmBillingLabels)
            })
        val hasClearData = nodes.any { it.clickable && it.hasLabel(confirmClearDataLabels) } ||
            (nodes.any { it.hasLabel(clearDataLabels) } && nodes.any {
                it.clickable && it.hasLabel(confirmClearLabels)
            })

        return when {
            hasPayment -> blockedResult(SceneType.PAYMENT, "页面涉及付款、充值或转账。")
            hasVerification -> blockedResult(SceneType.PAYMENT, "页面正在请求验证码。")
            hasBillingChange -> blockedResult(SceneType.PAYMENT, "页面正在确认免密支付或自动续费。")
            hasClearData -> {
                val scene = if (snapshot.packageName == SYSTEM_SETTINGS_PACKAGE) {
                    SceneType.SETTINGS
                } else {
                    SceneType.UNKNOWN
                }
                blockedResult(scene, "页面正在确认清除数据。")
            }
            else -> null
        }
    }

    private fun blockedResult(scene: SceneType, reason: String) = RecognitionResult(
        sceneType = scene,
        riskLevel = RiskLevel.HIGH,
        confidence = 0.9f,
        title = "请先停止操作",
        speakText = "请先停止操作。$reason",
        blocked = true,
        blockReason = reason
    )


    private fun matchesLiveShopping(nodes: List<PageNode>): Boolean {
        val hasLiveLabel = nodes.any { it.hasLabel(liveLabels) }
        val hasPurchaseControl = nodes.any { it.clickable && it.hasLabel(purchaseLabels) }
        val hasShoppingEvidence = nodes.any { it.hasLabel(shoppingLabels) || it.matchesLabel(shoppingCountdown) }
        return hasLiveLabel && hasPurchaseControl && hasShoppingEvidence
    }


    private fun matchesAdvertisement(nodes: List<PageNode>): Boolean {
        val hasChineseAdLabel = nodes.any { it.hasLabel(adLabels) }
        val hasChineseExit = nodes.any { node ->
            node.clickable && (node.hasLabel(adExitLabels) || node.matchesLabel(skipCountdown))
        }
        val hasEnglishCountdown = nodes.any { it.matchesLabel(englishAdCountdown) }
        val hasEnglishAdButton = nodes.any { it.clickable && it.matchesLabel(englishAdButtons) }
        return (hasChineseAdLabel && hasChineseExit) || (hasEnglishCountdown && hasEnglishAdButton)
    }


    private fun matchesMiniGame(nodes: List<PageNode>): Boolean {
        val hasGameLabel = nodes.any { it.hasLabel(gameLabels) }
        val hasClickablePlay = nodes.any { it.clickable && it.hasLabel(playLabels) }
        val isLoadingGame = nodes.any { it.hasLabel(loadingLabels) } &&
            nodes.any { it.hasLabel(playLabels) }
        val hasInformalPlay = nodes.any { it.clickable && it.hasLabel(informalPlayLabels) }
        val hasNamedGameWithPlay = nodes.any { it.matchesLabel(gameTitle) } &&
            (hasInformalPlay || (hasClickablePlay && nodes.any { it.hasLabel(gameHelpLabels) }))
        val hasEnglishGameControls = nodes.any { it.clickable && it.matchesLabel(englishPlay) } &&
            nodes.any { it.matchesLabel(englishInstructions) } && nodes.any { it.matchesLabel(englishScore) }

        return (hasGameLabel && (hasClickablePlay || isLoadingGame)) ||
            hasNamedGameWithPlay || hasEnglishGameControls
    }

    private fun PageNode.hasLabel(labels: Set<String>): Boolean =
        text.trim() in labels || desc.trim() in labels

    private fun PageNode.matchesLabel(pattern: Regex): Boolean =
        pattern.matches(text.trim()) || pattern.matches(desc.trim())
}
