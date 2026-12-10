package com.techmatch.app

import com.google.gson.GsonBuilder
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.PartMap
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit
import kotlin.jvm.JvmSuppressWildcards

object Api {
    const val BASE_URL = BuildConfig.API_BASE_URL
    const val SOCKET_URL = BuildConfig.SOCKET_URL
}

data class User(
    val id: String = "",
    val phone: String = "",
    val name: String = "",
    val role: String = "",
    val bio: String = "",
    val address: String = "",
    val avatar_url: String = "",
    val sms_enabled: Boolean = true,
    val sms_number: String = "",
    val sms_gateway: String = "",
    val has_password: Boolean = false,
    val created_at: String = "",
    val technician: Technician? = null,
)

data class AuthResponse(val token: String = "", val user: User = User())

data class Simple(
    val ok: Boolean = true,
    val phone: String = "",
    val code: String? = null,
    val error: String? = null,
)

data class TechInfo(
    val user_id: String = "",
    val name: String = "",
    val avatar_url: String = "",
    val address: String = "",
    val rating: Any? = null,
    val verification_status: String = "",
    val completed_jobs: Any? = null,
    val is_available: Boolean = true,
    val skills: List<String> = emptyList(),
    val bio: String = "",
)

data class Technician(
    val user_id: String = "",
    val skills: List<String> = emptyList(),
    val bio: String = "",
    val address: String = "",
    val verification_status: String = "",
    val is_available: Boolean = true,
    val rating: Any? = null,
    val completed_jobs: Any? = null,
    val name: String = "",
    val phone: String = "",
    val avatar_url: String = "",
    val reviews: List<Review> = emptyList(),
)

data class Review(
    val id: String = "",
    val rating: Any? = null,
    val sentiment: String = "",
    val comment: String = "",
    val reviewer_name: String = "",
    val created_at: String = "",
)

data class UserProfile(
    val id: String = "",
    val name: String = "",
    val role: String = "",
    val bio: String = "",
    val address: String = "",
    val avatar_url: String = "",
    val created_at: String = "",
    val technician: Technician? = null,
)

data class RequestVideo(
    val id: String = "",
    val kind: String = "",
    val url: String = "",
    val mime: String = "",
    val size_bytes: Long = 0,
    val duration_sec: Int = 0,
    val sort_order: Int = 0,
)

data class ServiceRequest(
    val id: String = "",
    val homeowner_id: String = "",
    val homeowner_name: String = "",
    val homeowner_avatar_url: String = "",
    val category: String = "",
    val title: String = "",
    val description: String = "",
    val address: String = "",
    val budget_min: Any? = null,
    val budget_max: Any? = null,
    val needs_inspection: Boolean = false,
    val photo_url: String = "",
    val photo_urls: List<String> = emptyList(),
    val videos: List<RequestVideo> = emptyList(),
    val video_url: String = "",
    val comment_count: Int = 0,
    val status: String = "",
    val created_at: String = "",
)

data class RequestComment(
    val id: String = "",
    val request_id: String = "",
    val technician_id: String = "",
    val body: String = "",
    val created_at: String = "",
    val name: String = "",
    val avatar_url: String = "",
    val rating: Any? = null,
    val completed_jobs: Any? = null,
    val verification_status: String = "",
    val is_available: Boolean = true,
    val skills: List<String> = emptyList(),
    val bio: String = "",
    val address: String = "",
)

data class Bid(
    val id: String = "",
    val request_id: String = "",
    val technician_id: String = "",
    val amount: String = "",
    val note: String = "",
    val kind: String = "",
    val status: String = "",
    val created_at: String = "",
    val technician: TechInfo? = null,
)

data class Inspection(
    val id: String = "",
    val request_id: String = "",
    val bid_id: String? = null,
    val technician_id: String = "",
    val scheduled_at: String? = null,
    val notes: String = "",
    val final_amount: String? = null,
    val status: String = "",
)

data class Job(
    val id: String = "",
    val request_id: String = "",
    val bid_id: String = "",
    val homeowner_id: String = "",
    val technician_id: String = "",
    val amount: String = "",
    val status: String = "",
    val title: String = "",
    val category: String = "",
    val address: String = "",
    val other_party: String = "",
    val created_at: String = "",
)

data class Message(
    val id: String = "",
    val request_id: String = "",
    val sender_id: String = "",
    val receiver_id: String = "",
    val body: String = "",
    val is_read: Boolean = false,
    val created_at: String = "",
    val sender_name: String = "",
    val sender_avatar_url: String = "",
    val receiver_name: String = "",
    val receiver_avatar_url: String = "",
    val request_title: String = "",
)

data class Conversation(
    val id: String = "",
    val request_id: String = "",
    val sender_id: String = "",
    val receiver_id: String = "",
    val body: String = "",
    val is_read: Boolean = false,
    val unread: Int = 0,
    val sender_name: String = "",
    val sender_avatar_url: String = "",
    val receiver_name: String = "",
    val receiver_avatar_url: String = "",
    val request_title: String = "",
)

data class AcceptResult(
    val job: Job? = null,
    val request: ServiceRequest? = null,
    val technician: String? = null,
)

data class NotificationRow(
    val id: String = "",
    val user_id: String = "",
    val request_id: String = "",
    val title: String = "",
    val body: String = "",
    val type: String = "",
    val delivered_via: String = "",
    val is_read: Boolean = false,
    val created_at: String = "",
)

interface ApiService {
    @POST("auth/request-otp")
    suspend fun requestOtp(@Body body: Map<String, String>): Simple

    @POST("auth/verify-otp")
    suspend fun verifyOtp(@Body body: Map<String, String>): AuthResponse

    @POST("auth/register")
    suspend fun register(@Body body: Map<String, String>): AuthResponse

    @POST("auth/login")
    suspend fun login(@Body body: Map<String, String>): AuthResponse

    @POST("auth/password-reset/request")
    suspend fun requestPasswordReset(@Body body: Map<String, String>): Simple

    @POST("auth/password-reset/verify")
    suspend fun verifyPasswordReset(@Body body: Map<String, String>): AuthResponse

    @POST("auth/password-reset/confirm")
    suspend fun resetPasswordWithCode(@Body body: Map<String, String>): AuthResponse

    @PUT("me/password")
    suspend fun changePassword(@Body body: Map<String, String>): Simple

    @GET("auth/me")
    suspend fun me(): User

    @PUT("me/profile")
    suspend fun updateMyProfile(@Body body: Map<String, @JvmSuppressWildcards Any?>): User

    @GET("technicians")
    suspend fun technicians(
        @Query("search") search: String? = null,
        @Query("skill") skill: String? = null,
    ): List<Technician>

    @GET("technicians/{id}")
    suspend fun technicianProfile(@Path("id") id: String): Technician

    @GET("users/{id}")
    suspend fun publicProfile(@Path("id") id: String): UserProfile

    @GET("technicians/me")
    suspend fun myTechnician(): Technician

    @PUT("technicians/me")
    suspend fun updateProfile(@Body body: Map<String, @JvmSuppressWildcards Any?>): Technician

    @GET("requests")
    suspend fun requests(@Query("scope") scope: String? = null): List<ServiceRequest>

    @GET("requests/{id}")
    suspend fun request(@Path("id") id: String): ServiceRequest

    @POST("requests")
    suspend fun createRequest(@Body body: Map<String, @JvmSuppressWildcards Any?>): ServiceRequest

    @Multipart
    @POST("requests")
    suspend fun createRequestMultipart(
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
        @Part files: List<@JvmSuppressWildcards MultipartBody.Part>,
    ): ServiceRequest

    @PATCH("requests/{id}")
    suspend fun updateRequest(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ServiceRequest

    @Multipart
    @PATCH("requests/{id}")
    suspend fun updateRequestMultipart(
        @Path("id") id: String,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
        @Part files: List<@JvmSuppressWildcards MultipartBody.Part>,
    ): ServiceRequest

    @DELETE("requests/{id}")
    suspend fun deleteRequest(@Path("id") id: String): Simple

    @GET("requests/{id}/comments")
    suspend fun requestComments(@Path("id") id: String): List<RequestComment>

    @POST("requests/{id}/comments")
    suspend fun addRequestComment(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): RequestComment

    @GET("requests/{id}/bids")
    suspend fun bids(@Path("id") id: String): List<Bid>

    @GET("bids")
    suspend fun myBids(): List<Bid>

    @POST("bids")
    suspend fun placeBid(@Body body: Map<String, @JvmSuppressWildcards Any?>): Bid

    @POST("bids/{id}/accept")
    suspend fun acceptBid(@Path("id") id: String): AcceptResult

    @POST("bids/{id}/reject")
    suspend fun rejectBid(@Path("id") id: String): Bid

    @GET("inspections")
    suspend fun inspections(@Query("request_id") requestId: String? = null): List<Inspection>

    @POST("inspections/{id}/complete")
    suspend fun completeInspection(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): Bid

    @GET("jobs")
    suspend fun jobs(): List<Job>

    @POST("jobs/{id}/status")
    suspend fun jobStatus(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): Job

    @POST("reviews")
    suspend fun review(@Body body: Map<String, @JvmSuppressWildcards Any?>): Simple

    @GET("notifications")
    suspend fun notifications(): List<NotificationRow>

    @POST("notifications/{id}/read")
    suspend fun markRead(@Path("id") id: String): Simple

    @POST("messages")
    suspend fun sendMessage(@Body body: Map<String, @JvmSuppressWildcards Any?>): Message

    @GET("messages")
    suspend fun messages(@Query("request_id") requestId: String): List<Message>

    @GET("conversations")
    suspend fun conversations(): List<Conversation>

    @POST("messages/{id}/read")
    suspend fun markMessageRead(@Path("id") id: String): Simple

    @POST("devices/register")
    suspend fun registerDevice(@Body body: Map<String, String>): Simple

    @POST("devices/heartbeat")
    suspend fun heartbeat(): Simple

    @POST
    suspend fun raw(@Url url: String, @Body body: RequestBody): ResponseBody
}

object ApiFactory {
    fun create(prefs: Prefs): ApiService {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BODY
            else HttpLoggingInterceptor.Level.NONE
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                if (prefs.token.isNotBlank()) {
                    builder.addHeader("Authorization", "Bearer ${prefs.token}")
                }
                chain.proceed(builder.build())
            }
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl(Api.BASE_URL)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(GsonBuilder().setLenient().create()))
            .build()
            .create(ApiService::class.java)
    }
}

fun String.asJsonBody(): RequestBody = toRequestBody("application/json".toMediaType())

fun Map<String, Any?>.asJsonBody(): RequestBody =
    com.google.gson.Gson().toJson(this).toRequestBody("application/json".toMediaType())
