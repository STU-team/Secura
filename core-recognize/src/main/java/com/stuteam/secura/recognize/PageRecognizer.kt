package com.stuteam.secura.recognize

object PageRecognizer {
    private val adLabels = setOf("广告", "赞助广告")
    private val adExitLabels = setOf("跳过", "跳过广告", "关闭广告")
    private val popupAdLabels = setOf("百度网盟推广")
    private val popupCloseLabels = setOf("弹窗关闭图标")
    private val skipCountdown = Regex("""跳过(?:广告)?\s*(?:[0-9]{1,2}\s*(?:[sS]|秒)|\([0-9]{1,2}\s*(?:[sS]|秒)\)|（[0-9]{1,2}\s*(?:[sS]|秒)）)""")

    private val englishAdCountdown = Regex("""Ad\s*:\s*\([0-9]{1,2}:[0-5][0-9]\)""", RegexOption.IGNORE_CASE)
    private val englishAdButtons = Regex("Learn More|Skip Ad", RegexOption.IGNORE_CASE)
    private val englishSkipAd = Regex("Skip Ad", RegexOption.IGNORE_CASE)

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
        val genericEvidence = PromotionEvidenceDetector.detect(nodes)
        val genericTargets = genericEvidence?.let { PromotionEvidenceDetector.closeTargets(nodes, it) }.orEmpty()
        if (genericTargets.isNotEmpty() && genericEvidence != null) {
            val target = genericTargets.singleOrNull()
            val steps = target?.let { rect ->
                listOf(GuideStep(0, if (genericEvidence.reward) "点这里关闭推广弹窗" else "点这里关闭广告",
                    intArrayOf(rect.left, rect.top, rect.right, rect.bottom)))
            }.orEmpty()
            return RecognitionResult(
                SceneType.AD,
                if (genericEvidence.reward) RiskLevel.MEDIUM else RiskLevel.LOW,
                0.8f,
                if (genericEvidence.reward) "奖励推广页面" else "广告页面",
                "疑似推广页面，请先关闭。",
                steps = steps
            )
        }
        val scene = if (snapshot.packageName == SYSTEM_SETTINGS_PACKAGE) {
            if (nodes.any { it.hasLabel(settingsLabels) }) SceneType.SETTINGS else SceneType.UNKNOWN
        } else {
            listOfNotNull(
                SceneType.AD.takeIf { matchesAdvertisement(snapshot) },
                SceneType.MINI_GAME.takeIf { matchesMiniGame(nodes) },
                SceneType.LIVE_SHOPPING.takeIf { matchesLiveShopping(nodes) }
            ).singleOrNull() ?: SceneType.UNKNOWN
        }

        return when (scene) {
            SceneType.AD -> {
                val isCashReward = nativeCashRewardTargets(snapshot).isNotEmpty()
                val isLoginOffer = optionalLoginPromotionTargets(snapshot).isNotEmpty()
                RecognitionResult(
                    sceneType = scene,
                    riskLevel = if (isCashReward || isLoginOffer) RiskLevel.MEDIUM else RiskLevel.LOW,
                    confidence = 0.8f,
                    title = when {
                        isCashReward -> "红包推广页面"
                        isLoginOffer -> "登录推广页面"
                        else -> "广告页面"
                    },
                    speakText = when {
                        isCashReward -> "这可能是红包推广页面，请先关闭。"
                        isLoginOffer -> "这一页可以跳过登录，请点右上角跳过。"
                        else -> "这可能是广告页面。"
                    },
                    steps = advertisementExitSteps(snapshot)
                )
            }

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


    private fun matchesAdvertisement(snapshot: PageSnapshot): Boolean {
        val nodes = snapshot.nodes
        val hasChineseAdLabel = nodes.any { it.hasLabel(adLabels) && it.bounds.hasArea() }
        val hasChineseExit = nodes.any { node ->
            node.clickable && node.bounds.hasArea() &&
                (node.hasLabel(adExitLabels) || node.matchesLabel(skipCountdown))
        }
        val hasEnglishCountdown = nodes.any { it.matchesLabel(englishAdCountdown) }
        val hasEnglishAdButton = nodes.any { it.clickable && it.matchesLabel(englishAdButtons) }
        return (hasChineseAdLabel && hasChineseExit) || (hasEnglishCountdown && hasEnglishAdButton) ||
            popupAdCloseTargets(nodes).isNotEmpty() || nativePromotionTargets(snapshot).isNotEmpty() ||
            nativeCashRewardTargets(snapshot).isNotEmpty() || optionalLoginPromotionTargets(snapshot).isNotEmpty()
    }


    private fun advertisementExitSteps(snapshot: PageSnapshot): List<GuideStep> {
        val nodes = snapshot.nodes
        val cashRewardTargets = nativeCashRewardTargets(snapshot)
        val loginTargets = optionalLoginPromotionTargets(snapshot)
        val popupTargets = popupAdCloseTargets(nodes) + nativePromotionTargets(snapshot) + cashRewardTargets
        val explicitTargets = nodes.filter { node ->
            node.clickable && node.bounds.hasArea() &&
                (node.hasLabel(adExitLabels) || node.matchesLabel(englishSkipAd))
        }.map { it.bounds }
        val target = (popupTargets + explicitTargets + loginTargets).distinct().singleOrNull() ?: return emptyList()
        val hint = when {
            target in cashRewardTargets -> "点这里关闭红包弹窗"
            target in loginTargets -> "点这里跳过登录"
            target in popupTargets -> "点这里关闭广告"
            else -> "点这里跳过广告"
        }
        return listOf(
            GuideStep(0, hint, intArrayOf(target.left, target.top, target.right, target.bottom))
        )
    }

    /** 只认可与可见推广容器右上角相邻的弹窗关闭图标。 */
    private fun popupAdCloseTargets(nodes: List<PageNode>): List<ScreenRect> {
        val panels = nodes.filter { it.hasLabel(popupAdLabels) && it.bounds.hasArea() }.map { it.bounds }
        return nodes.filter { node ->
            val close = node.bounds
            node.clickable && node.hasLabel(popupCloseLabels) && close.hasArea() &&
                panels.any { panel ->
                    val width = close.right - close.left
                    val height = close.bottom - close.top
                    close.left >= panel.right - 2 * width &&
                        close.right <= panel.right + width &&
                        close.bottom in (panel.top - 2 * height)..(panel.top + height)
                }
        }.map { it.bounds }.distinct()
    }

    /** 已在书城真机确认的图片福利弹窗，要求推广图片与关闭图标属于同一容器。 */
    private fun nativePromotionTargets(snapshot: PageSnapshot): List<ScreenRect> {
        if (snapshot.packageName != "com.heytap.book") return emptyList()
        val dialogId = "com.heytap.book:id/layoutUserWelfareDialog"
        val images = snapshot.nodes.filter {
            it.parentResourceId == dialogId && it.className == "android.widget.ImageView" &&
                it.clickable && it.bounds.hasArea()
        }
        val promos = images.filter { it.resourceId == "com.heytap.book:id/dialogView" }
        return images.filter { node ->
            val close = node.bounds
            node.resourceId == "com.heytap.book:id/imgClose" && promos.any { promo ->
                val card = promo.bounds
                val height = close.bottom - close.top
                close.left >= card.left && close.right <= card.right &&
                    close.top in card.bottom..(card.bottom + 2 * height)
            }
        }.map { it.bounds }.distinct()
    }

    /** 现金红包模板：明确红包及提现文案、右上角小叉和同容器居中领取图标同时存在。 */
    private fun nativeCashRewardTargets(snapshot: PageSnapshot): List<ScreenRect> {
        val nodes = snapshot.nodes
        val title = nodes.filter {
            it.hasLabel(setOf("恭喜！你收到新人现金红包", "恭喜! 你收到新人现金红包")) &&
                it.bounds.hasArea()
        }
        val withdrawals = nodes.filter { it.hasLabel(setOf("可提现至支付宝")) && it.bounds.hasArea() }
        if (withdrawals.isEmpty() || title.isEmpty()) return emptyList()

        val controls = nodes.filter {
            it.className == "android.widget.ImageView" && it.clickable && it.bounds.hasArea() &&
                it.resourceId.startsWith(snapshot.packageName + ":id/") &&
                it.parentResourceId.startsWith(snapshot.packageName + ":id/")
        }
        return controls.filter { node ->
            val close = node.bounds
            val width = close.right - close.left
            val height = close.bottom - close.top
            width in (height / 2)..(height * 2) && title.any { heading ->
                close.right >= heading.bounds.right &&
                    close.left >= heading.bounds.right - width &&
                    close.bottom in (heading.bounds.top - 2 * height)..heading.bounds.top &&
                    controls.any { open ->
                        val bounds = open.bounds
                        open.parentResourceId == node.parentResourceId &&
                            bounds.top >= heading.bounds.bottom &&
                            bounds.right - bounds.left >= width * 1.5f &&
                            (bounds.left + bounds.right) / 2 in heading.bounds.left..heading.bounds.right &&
                            withdrawals.any { withdrawal -> bounds.bottom <= withdrawal.bounds.top }
                    }
            }
        }.map { it.bounds }.distinct()
    }

    /** 拼多多真机：可选登录推广页须同时有登录方式、服务协议、其他登录方式以及右上角跳过。 */
    private fun optionalLoginPromotionTargets(snapshot: PageSnapshot): List<ScreenRect> {
        if (snapshot.packageName != "com.xunmeng.pinduoduo") return emptyList()
        val nodes = snapshot.nodes
        val consent = nodes.any {
            it.hasLabel(setOf("登录即表示同意服务协议与隐私政策")) && it.bounds.hasArea()
        }
        val alternative = nodes.any { it.hasLabel(setOf("其他方式登录")) && it.bounds.hasArea() }
        val login = nodes.filter { it.hasLabel(setOf("微信登录")) && it.clickable && it.bounds.hasArea() }
        if (!consent || !alternative || login.isEmpty()) return emptyList()

        return nodes.filter { node ->
            val skip = node.bounds
            node.clickable && node.hasLabel(setOf("跳过")) && skip.hasArea() &&
                login.any { button ->
                    skip.left >= button.bounds.right &&
                        skip.bottom < button.bounds.top
                }
        }.map { it.bounds }.distinct()
    }

    private fun ScreenRect.hasArea(): Boolean = right > left && bottom > top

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
