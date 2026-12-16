package com.stuteam.secura.account

import android.content.Context
import com.stuteam.secura.R
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.random.Random

/**
 * 本地实现：账号、密码哈希、家庭关系都放在 SharedPreferences。
 * 一台手机上能完整跑通创建家庭、生成邀请码、另一个账号加入的流程；
 * 跨设备要互相看到，必须换成联网实现。
 */
class LocalAccountStore(context: Context) : AccountStore {

    private val prefs = context.getSharedPreferences("secura_account", Context.MODE_PRIVATE)

    override fun currentPhone(): String? = prefs.getString(KEY_CURRENT, null)

    override fun sendCode(phone: String): Boolean = phone.length == 11 && phone.all { it.isDigit() }

    override fun loginByCode(phone: String, code: String): Int? {
        if (!sendCode(phone)) return R.string.login_error_phone
        if (code != VERIFY_CODE) return R.string.login_error_code
        prefs.edit().putString(KEY_CURRENT, phone).apply()
        return null
    }

    override fun register(phone: String, code: String, password: String): Int? {
        if (!sendCode(phone)) return R.string.login_error_phone
        if (code != VERIFY_CODE) return R.string.login_error_code
        if (password.length < 6) return R.string.login_error_password
        val all = accounts()
        if (all.has(phone)) return R.string.login_error_exists
        prefs.edit()
            .putString(KEY_ACCOUNTS, all.put(phone, hash(password)).toString())
            .putString(KEY_CURRENT, phone)
            .apply()
        return null
    }

    override fun loginByPassword(phone: String, password: String): Int? {
        val saved = accounts().optString(phone, "")
        if (saved.isEmpty()) return R.string.login_error_missing
        if (saved != hash(password)) return R.string.login_error_wrong
        prefs.edit().putString(KEY_CURRENT, phone).apply()
        return null
    }

    override fun logout() {
        prefs.edit().remove(KEY_CURRENT).apply()
    }

    override fun familyOf(phone: String): Family? {
        val code = prefs.getString(KEY_FAMILY_OF + phone, null) ?: return null
        val json = families().optJSONObject(code) ?: return null
        val members = json.optJSONArray("members") ?: JSONArray()
        val list = (0 until members.length()).map {
            val m = members.getJSONObject(it)
            Member(m.getString("phone"), m.getString("role"))
        }
        return Family(code, json.optString("name"), list)
    }

    override fun createFamily(phone: String, name: String, role: String): Int? {
        if (name.isBlank()) return R.string.family_error_name
        if (familyOf(phone) != null) return R.string.family_error_joined
        val code = newCode()
        val json = JSONObject()
            .put("name", name.trim())
            .put("members", JSONArray().put(JSONObject().put("phone", phone).put("role", role)))
        prefs.edit()
            .putString(KEY_FAMILIES, families().put(code, json).toString())
            .putString(KEY_FAMILY_OF + phone, code)
            .apply()
        return null
    }

    override fun joinFamily(phone: String, code: String): Int? {
        if (familyOf(phone) != null) return R.string.family_error_joined
        val all = families()
        val json = all.optJSONObject(code) ?: return R.string.family_error_no_code
        val members = json.optJSONArray("members") ?: JSONArray()
        val taken = (0 until members.length()).map { members.getJSONObject(it).getString("role") }
        // 空着的那个身份就是新成员的身份
        val role = when {
            !taken.contains(ROLE_ELDER) -> ROLE_ELDER
            !taken.contains(ROLE_CHILD) -> ROLE_CHILD
            else -> return R.string.family_error_taken
        }
        members.put(JSONObject().put("phone", phone).put("role", role))
        prefs.edit()
            .putString(KEY_FAMILIES, all.toString())
            .putString(KEY_FAMILY_OF + phone, code)
            .apply()
        return null
    }

    override fun leaveFamily(phone: String) {
        val code = prefs.getString(KEY_FAMILY_OF + phone, null) ?: return
        val all = families()
        val json = all.optJSONObject(code)
        if (json != null) {
            val members = json.optJSONArray("members") ?: JSONArray()
            val rest = JSONArray()
            for (i in 0 until members.length()) {
                val m = members.getJSONObject(i)
                if (m.getString("phone") != phone) rest.put(m)
            }
            if (rest.length() == 0) all.remove(code) else json.put("members", rest)
        }
        prefs.edit()
            .putString(KEY_FAMILIES, all.toString())
            .remove(KEY_FAMILY_OF + phone)
            .apply()
    }

    private fun accounts(): JSONObject =
        runCatching { JSONObject(prefs.getString(KEY_ACCOUNTS, "{}") ?: "{}") }
            .getOrDefault(JSONObject())

    private fun families(): JSONObject =
        runCatching { JSONObject(prefs.getString(KEY_FAMILIES, "{}") ?: "{}") }
            .getOrDefault(JSONObject())

    private fun newCode(): String {
        val all = families()
        var code: String
        do {
            code = (100000 + Random.nextInt(900000)).toString()
        } while (all.has(code))
        return code
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_FAMILIES = "families"
        const val KEY_CURRENT = "current"
        const val KEY_FAMILY_OF = "family_of_"
        const val VERIFY_CODE = "123456"
        const val ROLE_ELDER = "老人"
        const val ROLE_CHILD = "子女"
    }
}
