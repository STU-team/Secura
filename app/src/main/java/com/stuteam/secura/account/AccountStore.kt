package com.stuteam.secura.account

import android.content.Context

/** 家庭里的一个人 */
data class Member(val phone: String, val role: String)

/** 一个家庭：6 位邀请码、名字、成员 */
data class Family(val code: String, val name: String, val members: List<Member>)

/**
 * 账号与家庭的门面。界面只认这一层，
 * 换联网实现时给 get 换一个返回即可，页面不动。
 */
interface AccountStore {

    fun currentPhone(): String?

    /** 验证码下发，返回 false 表示号码格式不对 */
    fun sendCode(phone: String): Boolean

    /** 验证码登录，成功返回 null，失败返回错误文案资源 */
    fun loginByCode(phone: String, code: String): Int?

    fun register(phone: String, code: String, password: String): Int?

    fun loginByPassword(phone: String, password: String): Int?

    fun logout()

    fun familyOf(phone: String): Family?

    fun createFamily(phone: String, name: String, role: String): Int?

    fun joinFamily(phone: String, code: String): Int?

    fun leaveFamily(phone: String)

    companion object {
        fun get(context: Context): AccountStore = LocalAccountStore(context)
    }
}
