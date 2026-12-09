package com.techmatch.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.unit.dp
import com.techmatch.app.AppState
import com.techmatch.app.MainViewModel

@Composable
fun ChatScreen(state: AppState, viewModel: MainViewModel, onOpenProfile: (String) -> Unit) {
    var text by remember(state.chatRequestId) { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (state.conversations.isEmpty()) {
            EmptyText("No conversations yet. Place an offer or open a request to message the other party.")
        } else {
            LazyRow {
                items(state.conversations, key = { it.id }) { conversation ->
                    val sentByMe = conversation.sender_id == state.user?.id
                    val withId = if (sentByMe) conversation.receiver_id else conversation.sender_id
                    val name = if (sentByMe) conversation.receiver_name else conversation.sender_name
                    val avatar = if (sentByMe) conversation.receiver_avatar_url else conversation.sender_avatar_url
                    Card(
                        modifier = Modifier.padding(end = 8.dp, bottom = 8.dp).clickable {
                            viewModel.openChat(conversation.request_id, withId)
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = if (conversation.request_id == state.chatRequestId) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ProfileImage(avatar, name, 28.dp)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        name.ifBlank { "User" },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (conversation.request_id == state.chatRequestId) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                    )
                                    Text(
                                        conversation.request_title,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            if (conversation.unread > 0) {
                                Text("${conversation.unread} unread", style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(onClick = { onOpenProfile(withId) }) { Text("View profile") }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = listState,
            ) {
                var previousSender = ""
                items(state.messages, key = { it.id }) { message ->
                    val mine = message.sender_id == state.user?.id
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

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Message (up to 50,000 characters)") },
                    modifier = Modifier.weight(1f),
                    maxLines = 8,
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
}
