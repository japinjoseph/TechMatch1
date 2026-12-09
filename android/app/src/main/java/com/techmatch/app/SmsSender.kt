package com.techmatch.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.widget.Toast
import androidx.core.content.ContextCompat

class SmsSender(private val context: Context) {
    fun send(to: String, message: String): Boolean {
        if (to.isBlank()) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(context, "SEND_SMS permission needed for offline fallback", Toast.LENGTH_SHORT).show()
            return false
        }
        return try {
            SmsManager.getDefault().sendTextMessage(to, null, message, null, null)
            true
        } catch (e: Exception) {
            Toast.makeText(context, "SMS failed: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
