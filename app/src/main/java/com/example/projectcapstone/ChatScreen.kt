package com.example.projectcapstone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import java.time.LocalDate
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.math.BigInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

private const val CHAT_POLL_INTERVAL = 12_000L
private val chatApi: ChatApi by lazy { App.retrofit.create(ChatApi::class.java) }

private fun chatError(error: Exception, onExpired: () -> Unit): String? {
    if (error is CancellationException) throw error
    if (error is HttpException && error.code() == 401) {
        onExpired()
        return null
    }
    return if (error is HttpException) "Chat unavailable (HTTP ${error.code()})."
    else "Chat unavailable. Check your connection."
}

@Composable
private fun chatVisible(): Boolean {
    val owner = LocalLifecycleOwner.current
    var visible by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            visible = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return visible
}

/** Keeps the role screen composed while chat is open so its navigation state is preserved. */
val LocalChatState = androidx.compose.runtime.compositionLocalOf<ChatState> { 
    ChatState(
        isOpen = false,
        setOpen = {},
        unreadCount = 0,
        hasError = false
    )
}

data class ChatState(
    val isOpen: Boolean,
    val setOpen: (Boolean) -> Unit,
    val unreadCount: Int,
    val hasError: Boolean,
    val openChatWithContactName: (String) -> Unit = {}
)

@Composable
fun ChatShell(session: LoginSession, onExpired: () -> Unit, content: @Composable () -> Unit) {
    key(session.token, session.user.id) {
        val authorization = "Bearer ${session.token}"
        val visible = chatVisible()
        var contacts by remember { mutableStateOf<List<ChatContact>?>(null) }
        var contactError by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        var open by remember { mutableStateOf(false) }
        var selectedId by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(visible, refresh) {
            if (visible) {
                while (true) {
                    try {
                        val result = chatApi.contacts(authorization).contacts
                        contacts = result
                        contactError = null
                        if (selectedId != null && result.none { it.userId == selectedId }) {
                            selectedId = null
                        }
                    } catch (e: Exception) {
                        contactError = chatError(e, onExpired)
                    }
                    delay(CHAT_POLL_INTERVAL)
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().then(
                    if (open) Modifier.clearAndSetSemantics { } else Modifier
                )
            ) { content() }
            
            val totalUnread = contacts?.fold(BigInteger.ZERO) { sum, contact ->
                sum + contact.unreadCount.toBigInteger()
            }?.toInt() ?: 0
            
            val chatState = ChatState(
                isOpen = open,
                setOpen = { open = it },
                unreadCount = totalUnread,
                hasError = contactError != null,
                openChatWithContactName = { targetName ->
                    open = true
                    val matched = contacts?.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                    if (matched != null) {
                        selectedId = matched.userId
                    }
                }
            )
            
            androidx.compose.runtime.CompositionLocalProvider(LocalChatState provides chatState) {
                Box(
                    Modifier.fillMaxSize().then(
                        if (open) Modifier.clearAndSetSemantics { } else Modifier
                    )
                ) { content() }
            }
            if (open) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding(), color = MaterialTheme.colorScheme.surface) {
                    val contact = contacts?.firstOrNull { it.userId == selectedId }
                    if (contact == null) {
                        ChatContacts(
                            contacts = contacts, 
                            onSelect = { selectedId = it },
                            onClose = { open = false }
                        )
                    } else {
                        key(contact.userId) {
                            ChatThread(
                                contact = contact,
                                userId = session.user.id.toString(),
                                authorization = authorization,
                                visible = visible,
                                onBack = { selectedId = null },
                                onExpired = onExpired,
                                onContactsChanged = { refresh++ }
                            )
                        }
                    }
                    BackHandler(enabled = open) {
                        if (selectedId != null) selectedId = null else open = false
                    }
                }
            }
            
            if (contactError != null && !open) {
                Text(
                    contactError.orEmpty(),
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).align(Alignment.BottomCenter),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun ChatContacts(contacts: List<ChatContact>?, onSelect: (String) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFFF8F9FA))) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 2.dp
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Messages",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                androidx.compose.material3.IconButton(onClick = onClose) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close chat"
                    )
                }
            }
        }
        
        when {
            contacts == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            contacts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No eligible contacts.", color = Color.Gray) }
            else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                items(contacts, key = { it.userId }) { contact ->
                    val unread = contact.unreadCount.toBigInteger().signum() > 0
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "Open chat with ${contact.name}") {
                                onSelect(contact.userId)
                            }
                            .background(if (unread) Color(0xFFE3F2FD) else Color.Transparent)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(if (unread) Color(0xFF1E88E5) else Color(0xFF90CAF9)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = contact.name.take(1).uppercase(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp
                            )
                        }
                        
                        Spacer(modifier = Modifier.width(16.dp))
                        
                        Column(modifier = Modifier.weight(1f)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    contact.name,
                                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!contact.lastMessageAt.isNullOrBlank()) {
                                    Text(
                                        contact.lastMessageAt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                            
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    contact.lastMessage ?: contact.role,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (unread) Color.Black else Color.Gray,
                                    modifier = Modifier.weight(1f)
                                )
                                
                                if (unread) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFE53935)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = contact.unreadCount,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = Color(0xFFEEEEEE), thickness = 1.dp)
                }
            }
        }
    }
}

@Composable
private fun ChatThread(
    contact: ChatContact,
    userId: String,
    authorization: String,
    visible: Boolean,
    onBack: () -> Unit,
    onExpired: () -> Unit,
    onContactsChanged: () -> Unit
) {
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var lastRead by remember { mutableStateOf<String?>(null) }
    var partnerLastRead by remember { mutableStateOf<String?>(null) }
    var hasMore by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val mutex = remember { Mutex() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val visibleThroughId by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { (it.key as? String)?.toBigIntegerOrNull() }
                .maxOrNull()?.toString()
        }
    }

    fun merge(old: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> =
        (old + incoming).associateBy { it.id }.values.sortedBy { it.id.toBigInteger() }

    LaunchedEffect(visible, refresh) {
        if (visible) {
            while (true) {
                try {
                    mutex.withLock {
                        val page = chatApi.messages(authorization, contact.userId)
                        var newer = merge(emptyList(), page.messages)
                        val oldNewest = messages.lastOrNull()?.id
                        var before = newer.firstOrNull()?.id
                        var more = page.hasMore
                        // Bridge pages if more than one page arrived between polls.
                        while (oldNewest != null && before != null && before.toBigInteger() > oldNewest.toBigInteger() && more) {
                            val gap = chatApi.messages(authorization, contact.userId, before)
                            newer = merge(gap.messages, newer)
                            val next = gap.messages.minByOrNull { it.id.toBigInteger() }?.id
                            more = gap.hasMore && next != null && next.toBigInteger() < before.toBigInteger()
                            before = next
                        }
                        messages = merge(messages, newer)
                        lastRead = page.lastReadMessageId
                        partnerLastRead = page.partnerLastReadMessageId
                        if (!loaded) hasMore = page.hasMore
                        loaded = true
                        error = null
                    }
                } catch (e: Exception) {
                    error = chatError(e, onExpired)
                }
                delay(CHAT_POLL_INTERVAL)
            }
        }
    }
    LaunchedEffect(loaded) {
        if (loaded && messages.isNotEmpty()) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it >= messages.size }
            val firstUnreadIndex = messages.indexOfFirst {
                chatUnread(it, userId, lastRead)
            }
            listState.scrollToItem(if (firstUnreadIndex >= 0) firstUnreadIndex else messages.lastIndex)
        }
    }

    val firstUnread = messages.firstOrNull { chatUnread(it, userId, lastRead) }?.id
    // The cursor alone cannot tell whether earlier unloaded messages were sent by this contact.
    // Treat that range as unread until it is loaded or the read cursor is reached.
    val earlierUnreadPossible = chatEarlierUnreadPossible(loaded, hasMore, messages, lastRead)

    LaunchedEffect(visibleThroughId) {
        val throughId = visibleThroughId
        if (loaded && throughId != null && !earlierUnreadPossible) {
            try {
                val res = mutex.withLock {
                    chatApi.markRead(authorization, contact.userId, ChatReadRequest(throughId))
                }
                if (res.lastReadMessageId != lastRead) {
                    lastRead = res.lastReadMessageId
                    onContactsChanged()
                }
            } catch (_: Exception) {}
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF8F9FA))) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 2.dp
        ) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.IconButton(onClick = onBack) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.Black
                    )
                }
                
                Spacer(modifier = Modifier.width(8.dp))
                
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E88E5)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = contact.name.take(1).uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
                
                Spacer(modifier = Modifier.width(12.dp))
                
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        contact.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        contact.role,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (error != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text(error.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { refresh++ }) { Text("Retry") }
            }
        }
        if (hasMore && messages.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth()
                    .background(if (earlierUnreadPossible) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp)
            ) {
                if (earlierUnreadPossible) {
                    Text(
                        "Earlier unread messages may exist. Load older messages before marking as read.",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val loadOlder: () -> Unit = {
                    val before = messages.first().id
                    busy = true
                    scope.launch {
                        try {
                            var scrollTo: Int? = null
                            mutex.withLock {
                                val page = chatApi.messages(authorization, contact.userId, before)
                                messages = merge(messages, page.messages)
                                lastRead = page.lastReadMessageId
                                partnerLastRead = page.partnerLastReadMessageId
                                hasMore = page.hasMore
                                error = null
                                val firstNew = messages.indexOfFirst { chatUnread(it, userId, lastRead) }
                                if (firstNew >= 0) scrollTo = firstNew
                                else if (page.messages.isNotEmpty()) scrollTo = 0
                            }
                            scrollTo?.let { listState.requestScrollToItem(it) }
                        } catch (e: Exception) {
                            error = chatError(e, onExpired)
                        } finally {
                            busy = false
                        }
                    }
                }
                if (earlierUnreadPossible) {
                    Button(enabled = !busy, onClick = loadOlder) { Text("Load older messages") }
                } else {
                    TextButton(enabled = !busy, onClick = loadOlder) { Text("Load older messages") }
                }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!loaded) {
                item(key = "loading") {
                    if (error == null) CircularProgressIndicator(Modifier.padding(16.dp))
                }
            } else if (messages.isEmpty()) {
                item(key = "empty") { Text("No messages yet.", Modifier.padding(16.dp)) }
            }
            itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                val currentDate = try { message.createdAt.take(10) } catch (_: Exception) { "" }
                val prevDate = if (index > 0) {
                    try { messages[index - 1].createdAt.take(10) } catch (_: Exception) { "" }
                } else ""

                val showDateHeader = index == 0 || (currentDate.isNotBlank() && currentDate != prevDate)
                if (showDateHeader && currentDate.isNotBlank()) {
                    val today = LocalDate.now().toString()
                    val yesterday = LocalDate.now().minusDays(1).toString()
                    val dateLabel = when (currentDate) {
                        today -> "Today"
                        yesterday -> "Yesterday"
                        else -> currentDate
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                            color = Color.Gray.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = dateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.DarkGray,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                val isMe = message.senderId == userId
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    if (message.id == firstUnread) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.Gray.copy(alpha = 0.5f))
                        Text(
                            if (earlierUnreadPossible) "Unread messages below" else "New messages",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (isMe) 16.dp else 4.dp,
                                bottomEnd = if (isMe) 4.dp else 16.dp
                            ),
                            color = if (isMe) Color(0xFF1E88E5) else Color(0xFFF1F3F4),
                            shadowElevation = 1.dp,
                            modifier = Modifier.weight(1f, fill = false).padding(end = if (isMe) 0.dp else 40.dp, start = if (isMe) 40.dp else 0.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                if (!isMe) {
                                    Text(contact.name, style = MaterialTheme.typography.labelMedium, color = Color(0xFF1976D2), modifier = Modifier.padding(bottom = 2.dp))
                                }
                                Text(message.body, color = if (isMe) Color.White else Color.Black, fontSize = 15.sp)
                                Row(
                                    modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val shortTime = try {
                                        val timePart = message.createdAt.substringAfter('T').substringAfter(' ')
                                        timePart.take(5) // "12:30"
                                    } catch (e: Exception) {
                                        message.createdAt.take(5)
                                    }
                                    Text(
                                        shortTime,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isMe) Color.White.copy(alpha = 0.7f) else Color.Gray
                                    )
                                    if (isMe) {
                                        val isRead = partnerLastRead != null && message.id.toBigInteger() <= partnerLastRead!!.toBigInteger()
                                        Icon(
                                            if (isRead) Icons.Default.DoneAll else Icons.Default.Done,
                                            contentDescription = if (isRead) "Read" else "Sent",
                                            modifier = Modifier.size(14.dp),
                                            tint = if (isRead) Color(0xFF4FC3F7) else Color.White.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a message...", color = Color.Gray) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                maxLines = 3,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFFF1F3F4),
                    unfocusedContainerColor = Color(0xFFF1F3F4),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                enabled = draft.isNotBlank() && !busy,
                onClick = {
                    val body = draft.trim()
                    busy = true
                    scope.launch {
                        try {
                            mutex.withLock {
                                chatApi.send(authorization, contact.userId, ChatSendRequest(body))
                                if (draft.trim() == body) draft = ""
                                error = null
                            }
                            onContactsChanged()
                            refresh++
                        } catch (e: Exception) {
                            error = chatError(e, onExpired)
                        } finally {
                            busy = false
                        }
                    }
                },
                shape = CircleShape,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(48.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))
            ) { 
                Text("➤", fontSize = 20.sp, color = Color.White) 
            }
        }
    }
}
