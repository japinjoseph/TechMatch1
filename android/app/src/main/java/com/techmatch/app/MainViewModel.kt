package com.techmatch.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.techmatch.app.ui.readVideo
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

data class PickedImage(
    val uri: Uri,
    val bytes: ByteArray,
    val mime: String = "image/jpeg",
)

data class RequestDraft(
    val fields: Map<String, Any?>,
    val photos: List<PickedImage> = emptyList(),
    val video: Uri? = null,
)

data class AppState(
    val token: String = "",
    val user: User? = null,
    val requests: List<ServiceRequest> = emptyList(),
    val bids: List<Bid> = emptyList(),
    val inspections: List<Inspection> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val notifications: List<NotificationRow> = emptyList(),
    val conversations: List<Conversation> = emptyList(),
    val messages: List<Message> = emptyList(),
    val chatRequestId: String = "",
    val chatWithId: String = "",
    val darkMode: Boolean = false,
    val technician: Technician? = null,
    val userProfile: UserProfile? = null,
    val profileRequestId: String = "",
    val techSearch: String = "",
    val technicians: List<Technician> = emptyList(),
    val techProfile: Technician? = null,
    val requestComments: List<RequestComment> = emptyList(),
    val pendingCount: Int = 0,
    val online: Boolean = true,
    val loading: Boolean = false,
    val gateway: String = "",
    val message: String = "",
    val devCode: String = "",
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val appContext = app
    private val prefs = Prefs(app)
    private val api = ApiFactory.create(prefs)
    private val db = AppDatabase.build(app)
    private val sms = SmsSender(app)
    private val repo = Repo(api, db, prefs, sms)
    private val network = NetworkMonitor(app)
    private val realtime = Realtime(prefs)
    private var pollingStarted = false

    private val _state = MutableStateFlow(
        AppState(
            token = prefs.token,
            user = if (prefs.token.isNotBlank()) prefs.cachedUser() else null,
            gateway = prefs.gateway,
            darkMode = prefs.darkMode,
        )
    )
    val state: StateFlow<AppState> = _state

    init {
        viewModelScope.launch {
            network.online.collect { online ->
                _state.update { it.copy(online = online) }
                if (online && prefs.token.isNotBlank()) {
                    runCatching { api.heartbeat() }
                    flush()
                    refresh()
                }
            }
        }
        if (prefs.token.isNotBlank()) {
            watchRealtime()
            if (network.online.value) viewModelScope.launch { refresh() }
            startHeartbeat()
            startPolling()
        }
    }

    private fun watchRealtime() {
        realtime.connect { event, _ ->
            viewModelScope.launch {
                if (event == "notification" || event == "bid:new" || event == "bid:accepted" ||
                    event == "request:updated" || event == "job:created" || event == "job:updated"
                ) {
                    refresh(silent = true)
                }
                if (event == "message:new") {
                    if (_state.value.chatRequestId.isBlank()) {
                        refresh(silent = true)
                    } else {
                        loadMessages()
                    }
                }
            }
        }
    }

    private fun startPolling() {
        if (pollingStarted) return
        pollingStarted = true
        viewModelScope.launch {
            while (isActive) {
                delay(20_000)
                if (_state.value.online && prefs.token.isNotBlank() && !_state.value.loading) {
                    runCatching { refresh(silent = true) }
                }
            }
        }
    }

    private fun startHeartbeat() {
        viewModelScope.launch {
            while (isActive) {
                delay(60_000)
                if (_state.value.online && prefs.token.isNotBlank()) {
                    runCatching { api.heartbeat() }
                }
            }
        }
    }

    private fun say(message: String) {
        _state.update { it.copy(message = message) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = "") }
    }

    fun notify(message: String) {
        say(message)
    }

    private fun cacheProfile(user: User) {
        prefs.userId = user.id
        prefs.userName = user.name
        prefs.userRole = user.role
        prefs.userPhone = user.phone
        prefs.bio = user.bio
        prefs.address = user.address
        prefs.avatarUrl = user.avatar_url
        prefs.smsEnabled = user.sms_enabled
        prefs.smsNumber = user.sms_number
        prefs.hasPassword = user.has_password
        if (user.sms_gateway.isNotBlank()) prefs.gateway = user.sms_gateway
    }

    fun saveAuth(result: AuthResponse) {
        prefs.token = result.token
        cacheProfile(result.user)
        _state.update { it.copy(token = result.token, user = result.user) }
        watchRealtime()
        startHeartbeat()
        startPolling()
        registerDevice("android-${result.user.id}")
        viewModelScope.launch { refresh() }
    }

    fun register(
        phone: String,
        name: String,
        role: String,
        password: String,
        confirmation: String,
        address: String = "",
    ) {
        if (phone.isBlank()) { say("Mobile number is required"); return }
        if (name.isBlank()) { say("Name is required"); return }
        if (password.length < 8) { say("Password must be at least 8 characters"); return }
        if (password != confirmation) { say("Passwords do not match"); return }
        viewModelScope.launch {
            try {
                val body = mutableMapOf(
                    "phone" to phone,
                    "name" to name,
                    "role" to role,
                    "password" to password,
                )
                if (address.isNotBlank()) body["address"] = address.trim()
                saveAuth(api.register(body))
                say("Account created. Welcome to TechMatch!")
            } catch (e: Exception) {
                say(e.message ?: "Could not create account")
            }
        }
    }

    fun requestPasswordReset(phone: String) {
        val number = phone.trim()
        if (number.isBlank()) { say("Enter the mobile number used by your account"); return }
        viewModelScope.launch {
            try {
                val result = api.requestPasswordReset(mapOf("phone" to number))
                val destination = result.phone.ifBlank { number }
                val dev = result.code.orEmpty()
                if (dev.isNotBlank()) _state.update { it.copy(devCode = dev) }
                say(if (dev.isNotBlank()) "Code: $dev (test mode - auto-filled)" else "Code sent to $destination")
            } catch (e: Exception) {
                say(e.message ?: "Could not send code")
            }
        }
    }

    fun verifyPasswordReset(phone: String, code: String) {
        val number = phone.trim()
        val entered = code.trim()
        if (number.isBlank()) { say("Enter your mobile number first"); return }
        if (entered.isBlank()) { say("Enter the verification code"); return }
        viewModelScope.launch {
            try {
                saveAuth(api.verifyPasswordReset(mapOf("phone" to number, "code" to entered)))
                say("Welcome back! You are signed in.")
            } catch (e: Exception) {
                say(e.message ?: "Could not verify code")
            }
        }
    }

    fun loginWithPassword(phone: String, password: String) {
        viewModelScope.launch {
            try {
                saveAuth(api.login(mapOf("phone" to phone, "password" to password)))
            } catch (e: Exception) {
                say(e.message ?: "Sign in failed")
            }
        }
    }

    fun requestOtp(phone: String, name: String, role: String) {
        viewModelScope.launch {
            try {
                val body = mutableMapOf("phone" to phone)
                if (name.isNotBlank()) body["name"] = name
                if (role.isNotBlank()) body["role"] = role
                val result = api.requestOtp(body)
                val dev = result.code.orEmpty()
                if (dev.isNotBlank()) _state.update { it.copy(devCode = dev) }
                say(if (dev.isNotBlank()) "Code: $dev (test mode - auto-filled)" else "Code sent to $phone")
            } catch (e: Exception) {
                say(e.message ?: "Could not send code")
            }
        }
    }

    fun verifyOtp(phone: String, code: String) {
        viewModelScope.launch {
            try {
                saveAuth(api.verifyOtp(mapOf("phone" to phone, "code" to code)))
            } catch (e: Exception) {
                say(e.message ?: "Verification failed")
            }
        }
    }

    suspend fun refresh(silent: Boolean = false) {
        if (prefs.token.isBlank()) return
        if (!_state.value.online) {
            _state.update { it.copy(loading = false, pendingCount = repo.pendingCount()) }
            return
        }
        if (!silent) _state.update { it.copy(loading = true) }
        try {
            val me = api.me()
            cacheProfile(me)
            prefs.gateway = me.sms_gateway
            val technician = if (me.role == "technician") {
                runCatching { api.myTechnician() }.getOrNull()
            } else null

            val requests = api.requests()
            val jobs = api.jobs()
            val notes = api.notifications()
            val bids = if (me.role == "technician") api.myBids() else emptyList()
            val inspections = api.inspections()
            val conversations = api.conversations()

            _state.update {
                it.copy(
                    user = me,
                    technician = technician,
                    gateway = prefs.gateway,
                    requests = requests,
                    jobs = jobs,
                    notifications = notes,
                    bids = bids,
                    inspections = inspections,
                    conversations = conversations,
                    pendingCount = repo.pendingCount(),
                    loading = false,
                )
            }
            if (_state.value.chatRequestId.isNotBlank()) loadMessages()
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, message = e.message ?: "Refresh failed") }
        }
    }

    fun refreshInBackground() = viewModelScope.launch { refresh() }

    fun openRequest(id: String) = viewModelScope.launch {
        realtime.joinRequest(id)
        try {
            _state.update { it.copy(bids = api.bids(id)) }
        } catch (e: Exception) {
            say(e.message ?: "Could not load bids")
        }
        loadRequestComments(id)
    }

    fun loadRequestComments(id: String) = viewModelScope.launch {
        try {
            _state.update { it.copy(requestComments = api.requestComments(id)) }
        } catch (e: Exception) {
            say(e.message ?: "Could not load comments")
        }
    }

    fun postComment(requestId: String, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            try {
                api.addRequestComment(requestId, mapOf("body" to body.trim()))
                _state.update { it.copy(requestComments = api.requestComments(requestId)) }
                say("Comment posted.")
            } catch (e: Exception) {
                say(e.message ?: "Could not post comment")
            }
        }
    }

    fun searchTechnicians(query: String) {
        _state.update { it.copy(techSearch = query) }
        if (query.isBlank()) {
            _state.update { it.copy(technicians = emptyList()) }
            return
        }
        viewModelScope.launch {
            try {
                val rows = api.technicians(search = query.trim())
                if (_state.value.techSearch == query) _state.update { it.copy(technicians = rows) }
            } catch (e: Exception) {
                say(e.message ?: "Could not search technicians")
            }
        }
    }

    fun openProfile(id: String, requestId: String = "") = viewModelScope.launch {
        _state.update { it.copy(userProfile = null, profileRequestId = requestId) }
        try {
            val profile = api.publicProfile(id)
            val request = if (requestId.isNotBlank() && _state.value.requests.none { it.id == requestId }) {
                try { api.request(requestId) } catch (_: Exception) { null }
            } else null
            _state.update { current ->
                current.copy(
                    userProfile = profile,
                    requests = if (request != null) current.requests.filterNot { it.id == requestId } + request else current.requests,
                )
            }
        } catch (e: Exception) {
            say(e.message ?: "Could not load profile")
        }
    }

    fun openTechnicianProfile(id: String, requestId: String = "") = openProfile(id, requestId)

    fun closeTechnicianProfile() {
        _state.update { it.copy(techProfile = null) }
    }

    fun saveProfile(body: Map<String, Any?>) {
        viewModelScope.launch {
            try {
                api.updateProfile(body)
                say("Profile saved.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not save profile")
            }
        }
    }

    fun saveProfileDetails(
        name: String,
        address: String? = null,
        skills: List<String>? = null,
        available: Boolean? = null,
        silent: Boolean = false,
    ) {
        val body = mutableMapOf<String, Any?>("name" to name)
        if (address != null) body["address"] = address
        if (skills != null) body["skills"] = skills
        if (available != null) body["is_available"] = available
        viewModelScope.launch {
            try {
                api.updateMyProfile(body)
                if (!silent) say("Profile saved.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not save profile")
            }
        }
    }

    fun saveAccountDetails(name: String, phone: String, address: String) {
        val body = mutableMapOf<String, Any?>("name" to name.trim(), "address" to address.trim())
        if (phone.isNotBlank()) body["phone"] = phone.trim()
        viewModelScope.launch {
            try {
                api.updateMyProfile(body)
                say("Account details saved.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not save account details")
            }
        }
    }

    fun saveSettings(
        name: String,
        smsEnabled: Boolean,
        smsNumber: String,
        smsGateway: String,
        skills: List<String>? = null,
        address: String? = null,
        available: Boolean? = null,
    ) {
        val body = mutableMapOf<String, Any?>(
            "name" to name,
            "sms_enabled" to smsEnabled,
            "sms_number" to smsNumber,
            "sms_gateway" to smsGateway,
        )
        if (skills != null) body["skills"] = skills
        if (address != null) body["address"] = address
        if (available != null) body["is_available"] = available
        viewModelScope.launch {
            try {
                api.updateMyProfile(body)
                say("Settings saved.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not save settings")
            }
        }
    }

    fun saveAvatar(dataUrl: String) {
        viewModelScope.launch {
            try {
                api.updateMyProfile(mapOf("avatar_data_url" to dataUrl))
                say("Profile picture updated.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not save profile picture")
            }
        }
    }

    fun removeAvatar() {
        viewModelScope.launch {
            try {
                api.updateMyProfile(mapOf("avatar_url" to ""))
                say("Profile photo removed.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not remove profile picture")
            }
        }
    }

    fun changePassword(current: String, next: String, confirm: String) {
        if (next.length < 8) {
            say("Password must be at least 8 characters")
            return
        }
        if (next != confirm) {
            say("New passwords do not match")
            return
        }
        val body = mutableMapOf("new_password" to next)
        if (current.isNotBlank()) body["current_password"] = current
        viewModelScope.launch {
            try {
                api.changePassword(body)
                say("Password updated.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not update password")
            }
        }
    }

    private fun Map<String, Any?>.asPartFields(): Map<String, RequestBody> =
        mapNotNull { (key, value) ->
            value?.let { key to it.toString().toRequestBody("text/plain".toMediaType()) }
        }.toMap()

    private fun mediaParts(draft: RequestDraft): List<MultipartBody.Part> {
        val parts = mutableListOf<MultipartBody.Part>()
        draft.photos.forEachIndexed { index, image ->
            parts += MultipartBody.Part.createFormData(
                "photos",
                "photo${index + 1}.jpg",
                image.bytes.toRequestBody(image.mime.toMediaType()),
            )
        }
        draft.video?.let { uri ->
            val picked = readVideo(appContext, uri)
            val extension = when (picked.mime) {
                "video/webm" -> "webm"
                "video/quicktime" -> "mov"
                else -> "mp4"
            }
            parts += MultipartBody.Part.createFormData(
                "video",
                "video.$extension",
                picked.bytes.toRequestBody(picked.mime.toMediaType()),
            )
        }
        return parts
    }

    fun createRequest(draft: RequestDraft) {
        if (draft.photos.isEmpty() && draft.video == null) {
            createRequest(draft.fields)
            return
        }
        viewModelScope.launch {
            try {
                api.createRequestMultipart(draft.fields.asPartFields(), mediaParts(draft))
                say("Request posted with photos/video. Technicians can now bid.")
                refresh()
            } catch (e: IOException) {
                say("Photos and videos need a connection. Request was not queued.")
            } catch (e: Exception) {
                say(e.message ?: "Could not post request")
            }
        }
    }

    fun updateRequest(requestId: String, draft: RequestDraft) {
        if (draft.photos.isEmpty() && draft.video == null) {
            updateRequest(requestId, draft.fields)
            return
        }
        viewModelScope.launch {
            try {
                api.updateRequestMultipart(requestId, draft.fields.asPartFields(), mediaParts(draft))
                say("Request and media updated.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not update request")
            }
        }
    }

    fun createRequest(body: Map<String, Any?>) {
        viewModelScope.launch {
            try {
                api.createRequest(body)
                say("Request posted. Technicians can now bid.")
                refresh()
            } catch (e: IOException) {
                repo.queue("requests", body)
                say("Offline: request queued. It will sync when data returns.")
                refreshLocalCount()
            } catch (e: Exception) {
                say(e.message ?: "Could not post request")
            }
        }
    }

    fun updateRequest(requestId: String, body: Map<String, Any?>) {
        viewModelScope.launch {
            if (!_state.value.online) {
                say("Editing a request requires a connection.")
                return@launch
            }
            try {
                api.updateRequest(requestId, body)
                say("Request updated.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not update request")
            }
        }
    }

    fun deleteRequest(requestId: String) {
        viewModelScope.launch {
            if (!_state.value.online) {
                say("Deleting a request requires a connection.")
                return@launch
            }
            try {
                api.deleteRequest(requestId)
                say("Request deleted.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not delete request")
            }
        }
    }

    fun placeBid(requestId: String, amount: String, note: String, kind: String) {
        val body = mapOf<String, Any?>(
            "request_id" to requestId,
            "amount" to amount,
            "note" to note,
            "kind" to kind,
        )
        viewModelScope.launch {
            if (!_state.value.online) {
                repo.queue("bids", body, "BID ${requestId.take(8)} $amount $note".trim())
                say("Offline: bid queued and sent by SMS.")
                refreshLocalCount()
                return@launch
            }
            try {
                api.placeBid(body)
                say(if (kind == "inspection") "Inspection offer sent." else "Bid sent.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not place bid")
            }
        }
    }

    fun acceptBid(bidId: String) {
        viewModelScope.launch {
            if (!_state.value.online) {
                repo.queue("bids/$bidId/accept", emptyMap(), "ACCEPT ${bidId.take(8)}")
                say("Offline: acceptance queued and sent by SMS.")
                refreshLocalCount()
                return@launch
            }
            try {
                api.acceptBid(bidId)
                say("Bid accepted.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not accept bid")
            }
        }
    }

    fun chooseTechnician(technicianId: String, requestId: String) {
        val bid = _state.value.bids.find {
            it.technician_id == technicianId && it.request_id == requestId
        }
        if (bid == null) {
            say("Open an offer from this technician first.")
            return
        }
        acceptBid(bid.id)
    }

    fun rejectBid(bidId: String) {
        viewModelScope.launch {
            try {
                api.rejectBid(bidId)
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not reject bid")
            }
        }
    }

    fun completeInspection(id: String, notes: String, finalAmount: String) {
        val body = mapOf<String, Any?>("notes" to notes, "final_amount" to finalAmount)
        viewModelScope.launch {
            if (!_state.value.online) {
                repo.queue("inspections/$id/complete", body)
                say("Offline: final quote queued.")
                refreshLocalCount()
                return@launch
            }
            try {
                api.completeInspection(id, body)
                say("Final quote sent to homeowner.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not send final quote")
            }
        }
    }

    fun setJobStatus(jobId: String, status: String) {
        val body = mapOf<String, Any?>("status" to status)
        viewModelScope.launch {
            if (!_state.value.online) {
                repo.queue("jobs/$jobId/status", body)
                say("Offline: status update queued.")
                refreshLocalCount()
                return@launch
            }
            try {
                api.jobStatus(jobId, body)
                say("Job updated.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not update job")
            }
        }
    }

    fun review(jobId: String, sentiment: String, comment: String) {
        viewModelScope.launch {
            try {
                api.review(mapOf("job_id" to jobId, "sentiment" to sentiment, "comment" to comment))
                say(if (sentiment == "good") "Marked as good performance." else "Marked as poor performance.")
                refresh()
            } catch (e: Exception) {
                say(e.message ?: "Could not submit review")
            }
        }
    }

    fun openChat(requestId: String, withId: String) {
        _state.update { it.copy(chatRequestId = requestId, chatWithId = withId) }
        viewModelScope.launch { loadMessages() }
    }

    fun closeChat() {
        _state.update { it.copy(chatRequestId = "", chatWithId = "", messages = emptyList()) }
        refreshInBackground()
    }

    private suspend fun loadMessages() {
        val requestId = _state.value.chatRequestId
        if (requestId.isBlank()) return
        try {
            val rows = api.messages(requestId)
            _state.update { it.copy(messages = rows) }
            rows.filter { !it.is_read && it.receiver_id == prefs.userId }
                .forEach { runCatching { api.markMessageRead(it.id) } }
            _state.update { it.copy(conversations = api.conversations()) }
        } catch (e: Exception) {
            say(e.message ?: "Could not load messages")
        }
    }

    fun sendMessage(body: String) {
        val text = body.trim()
        if (text.isBlank() || _state.value.chatRequestId.isBlank()) return
        viewModelScope.launch {
            try {
                val payload = mutableMapOf<String, Any?>(
                    "request_id" to _state.value.chatRequestId,
                    "body" to text,
                )
                if (_state.value.user?.role == "homeowner" && _state.value.chatWithId.isNotBlank()) {
                    payload["technician_id"] = _state.value.chatWithId
                }
                api.sendMessage(payload)
                loadMessages()
            } catch (e: Exception) {
                say(e.message ?: "Could not send message")
            }
        }
    }

    fun toggleDarkMode() {
        prefs.darkMode = !prefs.darkMode
        _state.update { it.copy(darkMode = prefs.darkMode) }
    }

    fun markRead(id: String) {
        viewModelScope.launch {
            runCatching { api.markRead(id) }
            refresh()
        }
    }

    fun registerDevice(token: String) {
        viewModelScope.launch {
            runCatching { api.registerDevice(mapOf("token" to token)) }
        }
    }

    fun setGateway(value: String) {
        prefs.gateway = value.trim()
        _state.update { it.copy(gateway = prefs.gateway) }
        say("SMS gateway number saved.")
    }

    fun flush() = viewModelScope.launch {
        val sent = repo.flush()
        _state.update { it.copy(pendingCount = repo.pendingCount()) }
        if (sent > 0) say("$sent queued action(s) synced.")
        refresh()
    }

    private suspend fun refreshLocalCount() {
        _state.update { it.copy(pendingCount = repo.pendingCount()) }
    }

    fun logout() {
        val dark = prefs.darkMode
        realtime.disconnect()
        prefs.clear()
        prefs.darkMode = dark
        _state.update {
            AppState(online = _state.value.online, darkMode = dark)
        }
    }
}
