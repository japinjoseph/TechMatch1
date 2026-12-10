package com.techmatch.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WbSunny
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.techmatch.app.AppState
import com.techmatch.app.Job
import com.techmatch.app.MainViewModel
import com.techmatch.app.NotificationRow
import kotlinx.coroutines.delay

@Composable
fun JobsScreen(state: AppState, viewModel: MainViewModel) {
    var reviewJob by remember { mutableStateOf<String?>(null) }
    val isTech = state.user?.role == "technician"

    if (state.jobs.isEmpty()) {
        EmptyText("No jobs yet.")
    } else {
        LazyColumn {
            items(state.jobs, key = { it.id }) { job ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(job.title.ifBlank { "Job ${job.id.take(8)}" }, fontWeight = FontWeight.Bold)
                            StatusChip(job.status)
                        }
                        Text("With: ${job.otherParty()}")
                        Text("Amount: ₱${job.amount}  |  ${job.address}")
                        Text(job.id.take(8), style = MaterialTheme.typography.labelSmall)
                        Spacer8()
                        if (isTech) {
                            when (job.status) {
                                "assigned" -> PrimaryButton("Start work") { viewModel.setJobStatus(job.id, "in_progress") }
                                "in_progress" -> PrimaryButton("Mark as completed") { viewModel.setJobStatus(job.id, "completed") }
                            }
                        } else if (job.status == "completed") {
                            PrimaryButton("Rate technician") { reviewJob = job.id }
                        }
                        if (job.status in listOf("assigned", "in_progress")) {
                            TextButton(onClick = { viewModel.setJobStatus(job.id, "cancelled") }) {
                                Text("Cancel job", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    reviewJob?.let { id ->
        ReviewDialog(onClose = { reviewJob = null }, onSubmit = { sentiment, comment ->
            viewModel.review(id, sentiment, comment)
            reviewJob = null
        })
    }
}

private fun Job.otherParty(): String = if (other_party.isNotBlank()) other_party else "Technician"

@Composable
fun ReviewDialog(onClose: () -> Unit, onSubmit: (String, String) -> Unit) {
    var comment by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("How did the technician perform?") },
        text = {
            Column {
                Text("Good performance = 5 stars, poor performance = 1 star.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = comment, onValueChange = { comment = it }, label = { Text("Optional note") }, maxLines = 3)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit("good", comment) }) { Text("Good") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSubmit("poor", comment) }) {
                    Text("Poor", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun AlertsScreen(state: AppState, viewModel: MainViewModel, onOpenRequest: (String) -> Unit) {
    if (state.notifications.isEmpty()) {
        EmptyText("No notifications yet. Bid updates and job alerts will appear here.")
        return
    }
    LazyColumn {
        items(state.notifications, key = { it.id }) { note ->
            NotificationCard(note, onOpen = {
                viewModel.markRead(note.id)
                if (note.request_id.isNotBlank()) onOpenRequest(note.request_id)
            })
        }
    }
}

@Composable
fun NotificationCard(note: NotificationRow, onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable { onOpen() },
        colors = CardDefaults.cardColors(
            containerColor = if (note.is_read) MaterialTheme.colorScheme.surface
            else MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(note.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (note.type.isNotBlank()) StatusChip(note.type)
            }
            Spacer8()
            Text(note.body, style = MaterialTheme.typography.bodyMedium)
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    note.created_at.take(16).replace("T", " "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f),
                )
                if (note.request_id.isNotBlank()) {
                    Text(
                        "View request ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(state: AppState, viewModel: MainViewModel) {
    val context = LocalContext.current
    val user = state.user
    val tech = state.technician
    var name by remember(user?.name) { mutableStateOf(user?.name ?: "") }
    var phone by remember(user?.phone) { mutableStateOf(user?.phone ?: "") }
    var smsEnabled by remember(user?.sms_enabled) { mutableStateOf(user?.sms_enabled ?: true) }
    var smsNumber by remember(user?.sms_number) {
        mutableStateOf(user?.sms_number.orEmpty().ifBlank { user?.phone.orEmpty() })
    }
    var gateway by remember(state.gateway) { mutableStateOf(state.gateway) }
    var skills by remember(tech?.skills) { mutableStateOf(tech?.skills?.joinToString(", ") ?: "") }
    var address by remember(user?.address, tech?.address) {
        mutableStateOf(user?.address?.ifBlank { tech?.address.orEmpty() } ?: tech?.address.orEmpty())
    }
    var available by remember(tech?.is_available) { mutableStateOf(tech?.is_available ?: true) }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var currentPasswordVisible by remember { mutableStateOf(false) }
    var newPasswordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var showAvatar by remember { mutableStateOf(false) }
    var photoMenuOpen by remember { mutableStateOf(false) }
    var pendingAvatarUri by remember { mutableStateOf<Uri?>(null) }
    var pendingAvatarData by remember { mutableStateOf<String?>(null) }
    var autoSaveReady by remember(user?.id) { mutableStateOf(false) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val data = encodeImage(context, uri, maxBytes = 8_000_000, maxDimension = 1600)
        if (data == null) {
            viewModel.notify("Could not read that photo. Try a JPEG or PNG image.")
        } else {
            pendingAvatarUri = uri
            pendingAvatarData = data
        }
    }

    LaunchedEffect(user?.id) { autoSaveReady = true }
    LaunchedEffect(skills, available, autoSaveReady) {
        if (!autoSaveReady || tech == null || user == null) return@LaunchedEffect
        delay(700)
        viewModel.saveProfileDetails(
            name = user.name,
            skills = skills.split(",").map { it.trim() }.filter { it.isNotBlank() },
            available = available,
            silent = true,
        )
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SectionCard("Your profile") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    ProfileImage(
                        user?.avatar_url.orEmpty(),
                        name.ifBlank { "User" },
                        64.dp,
                        onClick = user?.avatar_url?.takeIf { it.isNotBlank() }?.let { { showAvatar = true } },
                    )
                    IconButton(
                        onClick = { photoMenuOpen = true },
                        modifier = Modifier.align(Alignment.TopEnd).size(28.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), CircleShape),
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "Profile photo options",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = photoMenuOpen,
                        onDismissRequest = { photoMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Change photo") },
                            onClick = {
                                photoMenuOpen = false
                                pickPhoto.launch("image/*")
                            },
                        )
                        if (!user?.avatar_url.isNullOrBlank()) {
                            DropdownMenuItem(
                                text = { Text("Remove photo") },
                                onClick = {
                                    photoMenuOpen = false
                                    viewModel.removeAvatar()
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name.ifBlank { "Your name" },
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        address.ifBlank { "Area not set" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    )
                    Text(
                        when {
                            tech != null ->
                                if (available) "Technician · Available for work" else "Technician · Currently offline"
                            user?.role == "technician" -> "Technician"
                            else -> "Homeowner"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer8()
            Text(
                "Tap the picture to view it. Use the ⋯ menu to change or remove it. JPEG, PNG, WebP or GIF up to 8 MB.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (tech != null) {
                Spacer8()
                OutlinedTextField(
                    value = skills,
                    onValueChange = { skills = it },
                    label = { Text("Skills (comma separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer8()
                Button(onClick = { available = !available }) {
                    Text(if (available) "Available for work" else "Currently offline")
                }
            }
        }

        CollapsibleSection("Account details") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Display name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Mobile number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("Address / area") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Only your general area is shared. No exact house number needed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            Spacer8()
            PrimaryButton("Save account details") {
                viewModel.saveAccountDetails(name, phone, address)
            }
        }

        CollapsibleSection("Appearance") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (state.darkMode) Icons.Default.Bedtime else Icons.Default.WbSunny,
                    contentDescription = "Theme",
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (state.darkMode) "Dark theme" else "Light theme",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.darkMode, onCheckedChange = { viewModel.toggleDarkMode() })
            }
        }

        CollapsibleSection("Security") {
            Text(
                if (user?.has_password == true) "Enter your current password to choose a new one."
                else "Set a password to sign in without an SMS code.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (user?.has_password == true) {
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = { currentPassword = it },
                    label = { Text("Current password") },
                    singleLine = true,
                    visualTransformation = if (currentPasswordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { currentPasswordVisible = !currentPasswordVisible }) {
                            Icon(
                                if (currentPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (currentPasswordVisible) "Hide password" else "Show password",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = newPassword,
                onValueChange = { newPassword = it },
                label = { Text("New password") },
                singleLine = true,
                visualTransformation = if (newPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { newPasswordVisible = !newPasswordVisible }) {
                        Icon(
                            if (newPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (newPasswordVisible) "Hide password" else "Show password",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                label = { Text("Confirm new password") },
                singleLine = true,
                visualTransformation = if (confirmPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { confirmPasswordVisible = !confirmPasswordVisible }) {
                        Icon(
                            if (confirmPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (confirmPasswordVisible) "Hide password" else "Show password",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            PrimaryButton(if (user?.has_password == true) "Change password" else "Set password") {
                viewModel.changePassword(currentPassword, newPassword, confirmPassword)
                currentPassword = ""
                newPassword = ""
                confirmPassword = ""
            }
        }

        CollapsibleSection("SMS notifications") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = smsEnabled, onCheckedChange = { smsEnabled = it })
                Spacer(Modifier.width(8.dp))
                Text("Send SMS notifications", style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedTextField(
                value = smsNumber,
                onValueChange = { smsNumber = it },
                label = { Text("SMS number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = gateway,
                onValueChange = { gateway = it },
                label = { Text("SMS gateway number") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Used when the device is offline or a notification needs an SMS fallback.",
                style = MaterialTheme.typography.bodySmall,
            )
            PrimaryButton("Save SMS settings") {
                viewModel.saveSettings(
                    name = name.trim(),
                    smsEnabled = smsEnabled,
                    smsNumber = smsNumber.trim(),
                    smsGateway = gateway.trim(),
                )
            }
        }

        CollapsibleSection("Offline queue") {
            Text("${state.pendingCount} pending action(s)")
            PrimaryButton("Sync now") { viewModel.flush() }
        }

        PrimaryButton("Log out") { viewModel.logout() }
    }

    if (showAvatar) {
        ProfilePhotoDialog(
            user?.avatar_url.orEmpty(),
            name,
            { showAvatar = false },
            onChangePhoto = {
                showAvatar = false
                pickPhoto.launch("image/*")
            },
            onRemovePhoto = user?.avatar_url?.takeIf { it.isNotBlank() }?.let {
                {
                    showAvatar = false
                    viewModel.removeAvatar()
                }
            },
        )
    }

    pendingAvatarData?.let { data ->
        AlertDialog(
            onDismissRequest = { pendingAvatarData = null; pendingAvatarUri = null },
            title = { Text("Profile picture") },
            text = {
                Column {
                    Text("Use this photo as your profile picture?")
                    pendingAvatarUri?.let { uri ->
                        LocalPhotoImage(uri, Modifier.fillMaxWidth().height(160.dp).padding(top = 12.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.saveAvatar(data)
                    pendingAvatarData = null
                    pendingAvatarUri = null
                }) {
                    Text(if (user?.avatar_url.isNullOrBlank()) "Save picture" else "Replace picture")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAvatarData = null; pendingAvatarUri = null }) { Text("Cancel") }
            },
        )
    }
}
