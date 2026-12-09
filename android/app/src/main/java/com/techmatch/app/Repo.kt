package com.techmatch.app

import com.google.gson.Gson

class Repo(
    private val api: ApiService,
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val sms: SmsSender,
) {
    suspend fun queue(path: String, body: Map<String, Any?>, smsCommand: String? = null) {
        db.pending().insert(PendingAction(path = path, body = Gson().toJson(body)))
        if (!smsCommand.isNullOrBlank() && prefs.gateway.isNotBlank()) {
            sms.send(prefs.gateway, smsCommand)
        }
    }

    suspend fun flush(): Int {
        var sent = 0
        for (action in db.pending().all()) {
            try {
                api.raw(Api.BASE_URL + action.path, action.body.asJsonBody())
                db.pending().delete(action.id)
                sent++
            } catch (_: Exception) {
                break
            }
        }
        return sent
    }

    suspend fun pendingCount(): Int = db.pending().count()
}
