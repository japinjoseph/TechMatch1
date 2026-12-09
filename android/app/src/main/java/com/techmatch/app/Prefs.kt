package com.techmatch.app

import android.content.Context

class Prefs(context: Context) {
    private val store = context.applicationContext.getSharedPreferences("techmatch", Context.MODE_PRIVATE)

    var token: String
        get() = store.getString("token", "") ?: ""
        set(value) = store.edit().putString("token", value).apply()

    var userId: String
        get() = store.getString("user_id", "") ?: ""
        set(value) = store.edit().putString("user_id", value).apply()

    var userName: String
        get() = store.getString("user_name", "") ?: ""
        set(value) = store.edit().putString("user_name", value).apply()

    var userRole: String
        get() = store.getString("user_role", "") ?: ""
        set(value) = store.edit().putString("user_role", value).apply()

    var userPhone: String
        get() = store.getString("user_phone", "") ?: ""
        set(value) = store.edit().putString("user_phone", value).apply()

    var gateway: String
        get() = store.getString("gateway", "") ?: ""
        set(value) = store.edit().putString("gateway", value).apply()

    var bio: String
        get() = store.getString("bio", "") ?: ""
        set(value) = store.edit().putString("bio", value).apply()

    var avatarUrl: String
        get() = store.getString("avatar_url", "") ?: ""
        set(value) = store.edit().putString("avatar_url", value).apply()

    var address: String
        get() = store.getString("address", "") ?: ""
        set(value) = store.edit().putString("address", value).apply()

    var smsEnabled: Boolean
        get() = store.getBoolean("sms_enabled", true)
        set(value) = store.edit().putBoolean("sms_enabled", value).apply()

    var smsNumber: String
        get() = store.getString("sms_number", "") ?: ""
        set(value) = store.edit().putString("sms_number", value).apply()

    var hasPassword: Boolean
        get() = store.getBoolean("has_password", false)
        set(value) = store.edit().putBoolean("has_password", value).apply()

    var darkMode: Boolean
        get() = store.getBoolean("dark_mode", false)
        set(value) = store.edit().putBoolean("dark_mode", value).apply()

    fun cachedUser(): User = User(
        id = userId,
        name = userName,
        role = userRole,
        phone = userPhone,
        bio = bio,
        address = address,
        avatar_url = avatarUrl,
        sms_enabled = smsEnabled,
        sms_number = smsNumber,
        sms_gateway = gateway,
        has_password = hasPassword,
    )

    fun clear() = store.edit().clear().apply()
}
