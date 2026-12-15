package com.example.projectcapstone

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

data class ChatContact(
    val userId: String,
    val name: String,
    val role: String,
    val unreadCount: String,
    val lastMessage: String?,
    val lastMessageAt: String?
)

data class ChatContactsResponse(val contacts: List<ChatContact>)
data class ChatMessage(val id: String, val senderId: String, val body: String, val createdAt: String)
data class ChatMessagesResponse(
    val messages: List<ChatMessage>,
    val lastReadMessageId: String?,
    val partnerLastReadMessageId: String?,
    val hasMore: Boolean
)
data class ChatSendRequest(val body: String)
data class ChatReadRequest(val throughMessageId: String)
data class ChatReadResponse(val lastReadMessageId: String?)

internal fun chatUnread(message: ChatMessage, userId: String, cursor: String?): Boolean =
    message.senderId != userId &&
        (cursor == null || message.id.toBigInteger() > cursor.toBigInteger())

internal fun chatEarlierUnreadPossible(
    loaded: Boolean,
    hasMore: Boolean,
    messages: List<ChatMessage>,
    cursor: String?
): Boolean = loaded && hasMore && messages.firstOrNull()?.let {
    cursor == null || it.id.toBigInteger() > cursor.toBigInteger()
} == true

interface ChatApi {
    @GET("api/chat/contacts")
    suspend fun contacts(@Header("Authorization") authorization: String): ChatContactsResponse

    @GET("api/chat/contacts/{userId}/messages")
    suspend fun messages(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: String,
        @Query("beforeId") beforeId: String? = null
    ): ChatMessagesResponse

    @POST("api/chat/contacts/{userId}/messages")
    suspend fun send(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: String,
        @Body request: ChatSendRequest
    ): ChatMessage

    @POST("api/chat/contacts/{userId}/read")
    suspend fun markRead(
        @Header("Authorization") authorization: String,
        @Path("userId") userId: String,
        @Body request: ChatReadRequest
    ): ChatReadResponse
}
