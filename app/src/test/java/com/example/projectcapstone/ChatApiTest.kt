package com.example.projectcapstone

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatApiTest {
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    @Test
    fun contactsAcceptNumericAndStringCountsAndIds() {
        val json = """{"contacts":[
            {"userId":"18446744073709551615","name":"A","role":"upline","unreadCount":2,"lastMessage":null,"lastMessageAt":null},
            {"userId":42,"name":"B","role":"admin","unreadCount":"9007199254740993","lastMessage":"Hi","lastMessageAt":"now"}
        ]}"""
        val contacts = moshi.adapter(ChatContactsResponse::class.java).fromJson(json)!!.contacts
        assertEquals("18446744073709551615", contacts[0].userId)
        assertEquals("2", contacts[0].unreadCount)
        assertEquals("42", contacts[1].userId)
        assertEquals("9007199254740993", contacts[1].unreadCount)
    }

    @Test
    fun messagesAcceptNumericAndStringIdsAndCursors() {
        val adapter = moshi.adapter(ChatMessagesResponse::class.java)
        val page = adapter.fromJson("""{"messages":[
            {"id":"18446744073709551615","senderId":42,"body":"Hi","createdAt":"now"},
            {"id":12,"senderId":"43","body":"Hello","createdAt":"now"}
        ],"lastReadMessageId":0,"hasMore":true}""")!!
        assertEquals("18446744073709551615", page.messages[0].id)
        assertEquals("42", page.messages[0].senderId)
        assertEquals("12", page.messages[1].id)
        assertEquals("0", page.lastReadMessageId)
        assertEquals("18446744073709551614", adapter.fromJson(
            """{"messages":[],"lastReadMessageId":"18446744073709551614","hasMore":false}"""
        )!!.lastReadMessageId)
        val readAdapter = moshi.adapter(ChatReadResponse::class.java)
        assertEquals("0", readAdapter.fromJson("""{"lastReadMessageId":0}""")!!.lastReadMessageId)
        assertEquals("18446744073709551615", readAdapter.fromJson(
            """{"lastReadMessageId":"18446744073709551615"}"""
        )!!.lastReadMessageId)
        assertEquals(
            """{"throughMessageId":"18446744073709551615"}""",
            moshi.adapter(ChatReadRequest::class.java).toJson(ChatReadRequest("18446744073709551615"))
        )
    }

    @Test
    fun unreadDividerAndReadBoundaryRespectCursorAndSender() {
        val messages = listOf(
            ChatMessage("9", "2", "old", "now"),
            ChatMessage("10", "1", "own", "now"),
            ChatMessage("11", "2", "new", "now"),
            ChatMessage("18446744073709551615", "2", "later", "now")
        )
        assertEquals("11", messages.first { chatUnread(it, "1", "9") }.id)
        assertEquals("9", messages.first { chatUnread(it, "1", "0") }.id)
        assertFalse(chatUnread(messages[1], "1", null))
        assertTrue(chatUnread(messages.last(), "1", "9223372036854775807"))
        assertTrue(chatEarlierUnreadPossible(true, true, messages, "0"))
        assertFalse(chatEarlierUnreadPossible(true, true, messages, "9"))
        assertFalse(chatEarlierUnreadPossible(true, false, messages, "0"))
        assertFalse(chatEarlierUnreadPossible(false, true, messages, "0"))
    }
}
