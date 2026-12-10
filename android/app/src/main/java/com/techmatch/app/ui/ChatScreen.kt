package com.techmatch.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.techmatch.app.AppState
import com.techmatch.app.Conversation
import com.techmatch.app.MainViewModel

@Composable
fun ChatScreen(state: AppState, viewModel: MainViewModel, onOpenProfile: (String) -> Unit) {
    if (state.chatRequestId.isBlank()) {
        ConversationListScreen(state, viewModel)
    } else {
        ChatThreadScreen(state, viewModel, onOpenProfile)
    }
}

private fun Conversation.otherId(myId: String): String =
    if (sender_id == myId) receiver_id else sender_id

private fun Conversation.otherName(myId: String): String =
    (if (sender_id == myId) receiver_name else sender_name).ifBlank { "User" }

private fun Conversation.otherAvatar(myId: String): String =
    if (sender_id == myId) receiver_avatar_url else sender_avatar_url

private fun Conversation.preview(myId: String): String =
    if (sender_id == myId) "You: $body" else body

@Composable
private fun ConversationListScreen(state: AppState, viewModel: MainViewModel) {
    val myId = state.user?.id.orEmpty()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Conversations",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${state.conversations.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
        if (state.conversations.isEmpty()) {
            EmptyText("No conversations yet. Place an offer or open a request to message the other party.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 12.dp)) {
                items(state.conversations, key = { it.id }) { conversation ->
                    val name = conversation.otherName(myId)
                    val avatar = conversation.otherAvatar(myId)
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable {
                            viewModel.openChat(conversation.request_id, conversation.otherId(myId))
                        },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileImage(avatar, name, 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (conversation.unread > 0) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (conversation.unread > 0) {
                                        Card(
                                            colors = CardDefaults.cardColors(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                            ),
                                            shape = RoundedCornerShape(50),
                                        ) {
                                            Text(
                                                "${conversation.unread}",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    conversation.request_title.ifBlank { "Request" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    conversation.preview(myId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatThreadScreen(state: AppState, viewModel: MainViewModel, onOpenProfile: (String) -> Unit) {
    val myId = state.user?.id.orEmpty()
    val active = state.conversations.firstOrNull { conversation ->
        conversation.request_id == state.chatRequestId &&
            (state.chatWithId.isBlank() || conversation.otherId(myId) == state.chatWithId)
    }
    val otherId = state.chatWithId.ifBlank { active?.otherId(myId).orEmpty() }
    val otherName = active?.otherName(myId) ?: "Conversation"
    val otherAvatar = active?.otherAvatar(myId).orEmpty()
    val requestTitle = active?.request_title.orEmpty()

    var text by remember(state.chatRequestId, state.chatWithId) { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { viewModel.closeChat() }) { Text("← Conversations") }
            Spacer(Modifier.weight(1f))
            if (otherId.isNotBlank()) {
                IconButton(onClick = { onOpenProfile(otherId) }) {
                    Icon(Icons.Default.Email, contentDescription = "Open profile")
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProfileImage(otherAvatar, otherName, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(otherName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                if (requestTitle.isNotBlank()) {
                    Text(
                        requestTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }
        }

        if (state.messages.isEmpty()) {
            Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
                EmptyText("No messages yet. Say hello to start the conversation.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = listState,
            ) {
                var previousSender = ""
                items(state.messages, key = { it.id }) { message ->
                    val mine = message.sender_id == myId
                    val senderName = message.sender_name.ifBlank { "User" }
                    val showAvatar = !mine && message.sender_id != previousSender
                    previousSender = message.sender_id
                    val time = message.created_at.take(16).replace("T", " ")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            mine -> Spacer(Modifier.width(44.dp))
                            showAvatar -> TextButton(
                                onClick = { onOpenProfile(message.sender_id) },
                                modifier = Modifier.width(44.dp),
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                ProfileImage(message.sender_avatar_url, senderName, 24.dp)
                            }
                            else -> Spacer(Modifier.width(44.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (mine) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (mine) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(message.body, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    time + if (mine && message.is_read) " · Seen" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Message") },
                modifier = Modifier.weight(1f),
                maxLines = 6,
            )
            Button(
                onClick = { viewModel.sendMessage(text); text = "" },
                modifier = Modifier.padding(start = 8.dp),
                enabled = text.isNotBlank(),
            ) {
                Text("Send")
            }
        }
    }
}
