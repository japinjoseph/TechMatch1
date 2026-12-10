package com.techmatch.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.techmatch.app.AppState
import com.techmatch.app.Bid
import com.techmatch.app.MainViewModel
import com.techmatch.app.PickedImage
import com.techmatch.app.RequestComment
import com.techmatch.app.RequestDraft
import com.techmatch.app.ServiceRequest
import com.techmatch.app.Technician

private val categories = listOf("electrical", "plumbing", "appliance", "other")
private val addressStopWords = setOf("the", "and", "for", "city", "municipality", "province", "street", "barangay", "brgy")

private fun addressTokens(value: String): List<String> =
    value.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").split(Regex("\\s+"))
        .filter { it.length > 2 && it !in addressStopWords }

private fun nearLabel(techAddress: String, referenceAddress: String): String {
    if (techAddress.isBlank() || referenceAddress.isBlank()) return ""
    val other = addressTokens(referenceAddress).toSet()
    return if (addressTokens(techAddress).any { it in other }) "Near you" else ""
}

@Composable
fun RequestsScreen(
    state: AppState,
    viewModel: MainViewModel,
    technician: Boolean,
    onOpen: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    var showForm by remember { mutableStateOf(false) }
    var editRequest by remember { mutableStateOf<ServiceRequest?>(null) }

    Column(Modifier.fillMaxWidth()) {
        if (!technician) {
            PrimaryButton("+ Post a repair request") { showForm = true }
        }
        if (state.requests.isEmpty()) {
            EmptyText(if (technician) "No open requests right now." else "You have no requests yet.")
        } else {
            LazyColumn {
                items(state.requests, key = { it.id }) { request ->
                    RequestCard(
                        request = request,
                        userId = state.user?.id.orEmpty(),
                        onClick = {
                            viewModel.openRequest(request.id)
                            onOpen(request.id)
                        },
                        onOpenProfile = onOpenProfile,
                        onEdit = { editRequest = request },
                        onDelete = { viewModel.deleteRequest(request.id) },
                    )
                }
            }
        }
    }

    if (showForm) {
        NewRequestDialog(
            onClose = { showForm = false },
            onSubmit = { draft ->
                viewModel.createRequest(draft)
                showForm = false
            },
        )
    }
    editRequest?.let { request ->
        NewRequestDialog(
            request = request,
            onClose = { editRequest = null },
            onSubmit = { draft ->
                viewModel.updateRequest(request.id, draft)
                editRequest = null
            },
        )
    }
}

@Composable
fun RequestCard(
    request: ServiceRequest,
    userId: String,
    onClick: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(request.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                StatusChip(request.status)
            }
            Spacer4()
            Text("${request.category.replaceFirstChar { it.uppercase() }}  |  ${request.address}", style = MaterialTheme.typography.bodySmall)
            Row(
                modifier = Modifier.clickable { onOpenProfile(request.homeowner_id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileImage(
                    request.homeowner_avatar_url,
                    request.homeowner_name.ifBlank { "Homeowner" },
                    20.dp,
                )
                Spacer(Modifier.padding(start = 6.dp))
                Text(
                    "Posted by ${request.homeowner_name.ifBlank { "Homeowner" }}",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (request.description.isNotBlank()) {
                Text(request.description, style = MaterialTheme.typography.bodyMedium)
            }
            RequestMediaStrip(request)
            Spacer4()
            Text(
                "Budget: ${money(request.budget_min)} - ${money(request.budget_max)}" +
                    if (request.needs_inspection) "  |  Inspection requested" else "",
                style = MaterialTheme.typography.labelMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(request.id.take(8), style = MaterialTheme.typography.labelSmall)
                if (canEditRequest(request, userId)) {
                    TextButton(onClick = onEdit) { Text("Edit") }
                }
                if (canDeleteRequest(request, userId)) {
                    TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClick) {
                    Icon(Icons.Default.Comment, contentDescription = "Open comments")
                }
                Text("${request.comment_count}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

fun money(value: Any?): String = when (value) {
    null -> "?"
    is Number -> "₱${value.toLong()}"
    else -> "₱$value"
}

private fun ownsRequest(request: ServiceRequest, userId: String): Boolean =
    userId.isNotBlank() && request.homeowner_id == userId

private fun canEditRequest(request: ServiceRequest, userId: String): Boolean =
    ownsRequest(request, userId) && request.status in listOf("open", "bidding", "inspection")

private fun canDeleteRequest(request: ServiceRequest, userId: String): Boolean =
    ownsRequest(request, userId) && request.status in listOf("open", "bidding", "inspection", "cancelled")

@Composable
fun NewRequestDialog(
    request: ServiceRequest? = null,
    onClose: () -> Unit,
    onSubmit: (RequestDraft) -> Unit,
) {
    val initialCategory = if (request != null && categories.contains(request.category)) request.category else categories[0]
    var category by remember { mutableStateOf(initialCategory) }
    var title by remember { mutableStateOf(request?.title.orEmpty()) }
    var description by remember { mutableStateOf(request?.description.orEmpty()) }
    var address by remember { mutableStateOf(request?.address.orEmpty()) }
    var budgetMin by remember { mutableStateOf(request?.budget_min?.toString().orEmpty()) }
    var budgetMax by remember { mutableStateOf(request?.budget_max?.toString().orEmpty()) }
    var inspection by remember { mutableStateOf(request?.needs_inspection ?: false) }
    var photos by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var mediaError by remember { mutableStateOf("") }
    val context = LocalContext.current

    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { picked ->
        val added = mutableListOf<PickedImage>()
        var failed = 0
        for (uri in picked) {
            val bytes = encodeImageBytes(context, uri, maxBytes = 8_000_000, maxDimension = 2000)
            if (bytes == null) failed++ else added += PickedImage(uri, bytes)
        }
        photos = (photos + added).distinctBy { it.uri.toString() }.take(5)
        mediaError = if (failed > 0) "Some photos could not be read. Try JPEG or PNG images." else ""
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            readVideo(context, uri)
            videoUri = uri
            mediaError = ""
        } catch (error: IllegalArgumentException) {
            mediaError = error.message ?: "Could not use this video"
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (request == null) "Post a repair request" else "Edit repair request") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Problem title") }, singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Caption / details") }, minLines = 3, maxLines = Int.MAX_VALUE)
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true)
                OutlinedTextField(value = budgetMin, onValueChange = { budgetMin = it }, label = { Text("Budget min") }, singleLine = true)
                OutlinedTextField(value = budgetMax, onValueChange = { budgetMax = it }, label = { Text("Budget max") }, singleLine = true)
                Button(onClick = {
                    category = categories[(categories.indexOf(category) + 1) % categories.size]
                }) { Text("Category: $category (tap to change)") }
                Button(onClick = { inspection = !inspection }) {
                    Text("Physical inspection: ${if (inspection) "YES" else "NO"}")
                }
                Spacer8()
                Button(onClick = { pickPhotos.launch("image/*") }, enabled = photos.size < 5) {
                    Text("Add photos (${photos.size}/5)")
                }
                if (photos.isNotEmpty()) {
                    Text("New photos (${photos.size}/5)", style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        photos.forEachIndexed { index, image ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))) {
                                    LocalPhotoImage(image.uri, Modifier.fillMaxSize())
                                }
                                TextButton(onClick = { photos = photos.filterIndexed { i, _ -> i != index } }) {
                                    Text("Remove", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                Button(onClick = { pickVideo.launch("video/*") }) {
                    Text(if (videoUri == null) "Add video (1 minute max)" else "Video ready (tap to replace)")
                }
                if (videoUri != null) {
                    TextButton(onClick = { videoUri = null }) { Text("Remove video") }
                }
                if (request != null && (request.viewerItems().isNotEmpty())) {
                    Text(
                        "Current photos and video are kept unless you add new files.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (mediaError.isNotBlank()) {
                    Text(mediaError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(
                    RequestDraft(
                        fields = mapOf(
                            "category" to category,
                            "title" to title,
                            "description" to description,
                            "address" to address,
                            "budget_min" to budgetMin.ifBlank { null },
                            "budget_max" to budgetMax.ifBlank { null },
                            "needs_inspection" to inspection,
                        ),
                        photos = photos,
                        video = videoUri,
                    )
                )
            }) { Text(if (request == null) "Post" else "Save changes") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun RequestDetailScreen(
    requestId: String,
    state: AppState,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenProfile: (String, String) -> Unit,
    onOpenChat: (String, String) -> Unit,
) {
    LaunchedEffect(requestId) {
        viewModel.openRequest(requestId)
        viewModel.loadRequestComments(requestId)
    }

    val request = state.requests.find { it.id == requestId }
    val bids = state.bids.filter { it.request_id == requestId }
    val inspections = state.inspections.filter { it.request_id == requestId }
    val comments = state.requestComments.filter { it.request_id == requestId }
    val isHomeowner = state.user?.role == "homeowner"
    var bidDialog by remember { mutableStateOf(false) }
    var quoteInspection by remember { mutableStateOf<String?>(null) }
    var comment by remember { mutableStateOf("") }
    var editDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            if (!isHomeowner && request != null) {
                TextButton(onClick = { onOpenChat(requestId, request.homeowner_id) }) {
                    Text("Message homeowner")
                }
            }
            if (request != null) {
                if (canEditRequest(request, state.user?.id.orEmpty())) {
                    TextButton(onClick = { editDialog = true }) { Text("Edit") }
                }
                if (canDeleteRequest(request, state.user?.id.orEmpty())) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (request == null) {
            EmptyText("Loading request...")
            return@Column
        }

        SectionCard(request.title) {
            StatusChip(request.status)
            Spacer8()
            Text("${request.category} | ${request.address}")
            Row(
                modifier = Modifier.clickable { onOpenProfile(request.homeowner_id, requestId) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileImage(
                    request.homeowner_avatar_url,
                    request.homeowner_name.ifBlank { "Homeowner" },
                    24.dp,
                )
                Spacer(Modifier.padding(start = 8.dp))
                Text(
                    "Posted by ${request.homeowner_name.ifBlank { "Homeowner" }}",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Text(request.description)
            Text("Ref: ${request.id.take(8)}  |  Budget ${money(request.budget_min)} - ${money(request.budget_max)}")
            Spacer8()
            RequestMediaStrip(request)
        }

        if (!isHomeowner) {
            PrimaryButton("+ Place a bid") { bidDialog = true }
        }

        SectionCard("Offers (${bids.size})") {
            if (bids.isEmpty()) EmptyText("No offers yet.")
            for (bid in bids) {
                BidRow(
                    bid = bid,
                    isHomeowner = isHomeowner,
                    myId = state.user?.id ?: "",
                    onAccept = { viewModel.acceptBid(bid.id) },
                    onReject = { viewModel.rejectBid(bid.id) },
                    onOpenTechnician = { onOpenProfile(bid.technician_id, requestId) },
                    onMessageTechnician = { onOpenChat(requestId, bid.technician_id) },
                    referenceAddress = request.address,
                )
            }
        }

        SectionCard("Technician notes (${comments.size})") {
            if (comments.isEmpty()) EmptyText("No technician comments yet.")
            for (item in comments) {
                CommentRow(
                    item = item,
                    referenceAddress = request.address,
                    onClick = { onOpenProfile(item.technician_id, requestId) },
                )
            }
            if (!isHomeowner) {
                Spacer8()
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Comment for the homeowner") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                PrimaryButton("Post comment") {
                    viewModel.postComment(requestId, comment)
                    comment = ""
                }
            }
        }

        if (inspections.isNotEmpty()) {
            SectionCard("Inspections (${inspections.size})") {
                for (inspection in inspections) {
                    Text(
                        "${inspection.status.uppercase()}  |  ${inspection.notes}" +
                            (inspection.final_amount?.let { "  |  Final: ₱$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (!isHomeowner && inspection.technician_id == state.user?.id && inspection.status == "scheduled") {
                        TextButton(onClick = { quoteInspection = inspection.id }) { Text("Submit final quote") }
                    }
                }
            }
        }
    }

    if (bidDialog) {
        BidDialog(onClose = { bidDialog = false }, onSubmit = { amount, note, kind ->
            viewModel.placeBid(requestId, amount, note, kind)
            bidDialog = false
        })
    }

    quoteInspection?.let { id ->
        FinalQuoteDialog(onClose = { quoteInspection = null }, onSubmit = { notes, amount ->
            viewModel.completeInspection(id, notes, amount)
            quoteInspection = null
        })
    }

    if (editDialog && request != null) {
        NewRequestDialog(
            request = request,
            onClose = { editDialog = false },
            onSubmit = { draft ->
                viewModel.updateRequest(requestId, draft)
                editDialog = false
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this post?") },
            text = { Text("Offers, comments and messages on this post will also be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteRequest(requestId)
                    confirmDelete = false
                    onBack()
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun CommentRow(item: RequestComment, referenceAddress: String = "", onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileImage(item.avatar_url, item.name, 32.dp)
                Spacer(Modifier.padding(start = 8.dp))
                Column {
                    Text(item.name, fontWeight = FontWeight.Bold)
                    Text(
                        "★ ${ratingText(item.rating)}  |  ${item.completed_jobs ?: 0} jobs  |  ${item.verification_status}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    val nearby = nearLabel(item.address, referenceAddress)
                    Text(
                        "Area: ${item.address.ifBlank { "Area not set" }}${if (nearby.isNotBlank()) "  |  $nearby" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer4()
            Text(item.body, style = MaterialTheme.typography.bodyMedium)
            Text(item.created_at.take(16), style = MaterialTheme.typography.labelSmall)
        }
    }
}

fun ratingText(value: Any?): String = when (value) {
    null -> "0.0"
    is Number -> java.lang.String.format(java.util.Locale.US, "%.1f", value.toDouble())
    else -> value.toString()
}

@Composable
fun TechnicianSearchScreen(
    state: com.techmatch.app.AppState,
    viewModel: MainViewModel,
    onOpen: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = state.techSearch,
            onValueChange = { viewModel.searchTechnicians(it) },
            label = { Text("Search technician by name, skill or area") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        when {
            state.techSearch.isBlank() -> EmptyText("Type a name, skill or area to find available technicians.")
            state.technicians.isEmpty() -> EmptyText("No available technicians matched your search.")
            else -> LazyColumn {
                items(state.technicians, key = { it.user_id }) { tech ->
                    TechnicianCard(tech, onClick = { onOpen(tech.user_id) })
                }
            }
        }
    }
}

@Composable
fun TechnicianCard(tech: Technician, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileImage(tech.avatar_url, tech.name, 44.dp)
                Spacer(Modifier.padding(start = 10.dp))
                Column {
                    Text(tech.name, fontWeight = FontWeight.Bold)
                    Text(
                        "★ ${ratingText(tech.rating)}  |  ${tech.completed_jobs ?: 0} jobs  |  ${tech.verification_status}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer4()
            Text(tech.skills.joinToString(", ").ifBlank { "No skills listed" }, style = MaterialTheme.typography.bodySmall)
            Text(tech.address.ifBlank { "Area not set" }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ProfileScreen(
    profileId: String,
    requestId: String = "",
    state: com.techmatch.app.AppState,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenChat: (String, String) -> Unit,
) {
    LaunchedEffect(profileId) { viewModel.openProfile(profileId, requestId) }
    val profile = state.userProfile?.takeIf { it.id == profileId }
    val tech = profile?.technician
    val isTechnician = profile?.role == "technician" || tech != null
    val name = profile?.name.orEmpty().ifBlank { tech?.name.orEmpty() }.ifBlank { "User" }
    val avatar = profile?.avatar_url.orEmpty().ifBlank { tech?.avatar_url.orEmpty() }
    var showPhoto by remember(avatar) { mutableStateOf(false) }
    val address = tech?.address.orEmpty().ifBlank { profile?.address.orEmpty() }
    val request = state.requests.find { it.id == requestId }
    val nearby = nearLabel(address, request?.address.orEmpty())
    val canChat = requestId.isNotBlank() && ((isTechnician && state.user?.role == "homeowner") || (!isTechnician && state.user?.role == "technician"))
    val reviews = tech?.reviews.orEmpty()

    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Spacer(Modifier.weight(1f))
            if (isTechnician && state.user?.role == "homeowner" && requestId.isNotBlank()) {
                Button(onClick = { viewModel.chooseTechnician(profileId, requestId) }) {
                    Text("Choose this technician")
                }
            }
        }
        if (profile == null) {
            EmptyText("Loading profile...")
            return@Column
        }
        SectionCard(name) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProfileImage(
                    avatar,
                    name,
                    64.dp,
                    onClick = avatar.takeIf { it.isNotBlank() }?.let { { showPhoto = true } },
                )
                Spacer(Modifier.padding(start = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${address.ifBlank { "Area not set" }}${if (nearby.isNotBlank()) "  |  $nearby" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    )
                    Text(
                        if (isTechnician) tech?.verification_status.orEmpty().ifBlank { "Technician" } else "Homeowner",
                        fontWeight = FontWeight.Bold,
                    )
                    if (isTechnician) {
                        Text(
                            "★ ${ratingText(tech?.rating)}  |  ${tech?.completed_jobs ?: 0} completed jobs",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            if (tech?.is_available == true) "Available for work" else "Currently unavailable",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                if (canChat) {
                    IconButton(onClick = { onOpenChat(requestId, profileId) }) {
                        Icon(Icons.Default.Email, contentDescription = "Message $name")
                    }
                }
            }
            if (isTechnician) {
                Spacer8()
                Text(
                    "Skills: ${tech?.skills.orEmpty().joinToString(", ").ifBlank { "None listed" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (isTechnician) {
            SectionCard("Reviews (${reviews.size})") {
                if (reviews.isEmpty()) EmptyText("No reviews yet.")
                for (review in reviews) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text("★ ${ratingText(review.rating)}  |  ${review.sentiment}", fontWeight = FontWeight.Bold)
                            if (review.comment.isNotBlank()) Text(review.comment, style = MaterialTheme.typography.bodySmall)
                            Text("${review.reviewer_name}  |  ${review.created_at.take(16)}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
    if (showPhoto) ProfilePhotoDialog(avatar, name, { showPhoto = false })
}

@Composable
fun BidRow(
    bid: Bid,
    isHomeowner: Boolean,
    myId: String,
    referenceAddress: String = "",
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onOpenTechnician: () -> Unit,
    onMessageTechnician: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("₱${bid.amount}", fontWeight = FontWeight.Bold)
                StatusChip(bid.status)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clickable(onClick = onOpenTechnician),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileImage(bid.technician?.avatar_url.orEmpty(), bid.technician?.name ?: "Technician", 32.dp)
                Spacer(Modifier.padding(start = 8.dp))
                Column {
                    Text(bid.technician?.name ?: "Technician", fontWeight = FontWeight.Bold)
                    Text(
                        "★ ${ratingText(bid.technician?.rating)}  |  ${bid.technician?.completed_jobs ?: 0} jobs  |  ${bid.technician?.verification_status.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    val nearby = nearLabel(bid.technician?.address.orEmpty(), referenceAddress)
                    Text(
                        "Area: ${bid.technician?.address.orEmpty().ifBlank { "Area not set" }}${if (nearby.isNotBlank()) "  |  $nearby" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                if (bid.kind == "inspection") "Inspection offer" else "Quote",
                style = MaterialTheme.typography.bodySmall,
            )
            if (bid.note.isNotBlank()) Text(bid.note, style = MaterialTheme.typography.bodySmall)
            Text("Ref: ${bid.id.take(8)}", style = MaterialTheme.typography.labelSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpenTechnician) { Text("View profile") }
                if (isHomeowner && bid.status != "rejected" && bid.status != "withdrawn") {
                    TextButton(onClick = onMessageTechnician) { Text("Message technician") }
                }
                if (isHomeowner && bid.status == "pending") {
                    Button(onClick = onAccept, modifier = Modifier.padding(end = 8.dp)) { Text("Choose") }
                    OutlinedButton(onClick = onReject) { Text("Reject") }
                } else if (!isHomeowner && bid.technician_id == myId && bid.status == "pending") {
                    Text("Your offer - waiting", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun BidDialog(onClose: () -> Unit, onSubmit: (String, String, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("quote") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Submit an offer") },
        text = {
            Column {
                OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (₱)") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, maxLines = 3)
                Button(onClick = { kind = if (kind == "quote") "inspection" else "quote" }) {
                    Text("Type: ${if (kind == "quote") "Final quote" else "Inspection fee"}")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(amount, note, kind) }) { Text("Send") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun FinalQuoteDialog(onClose: () -> Unit, onSubmit: (String, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Final quote after inspection") },
        text = {
            Column {
                OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Final amount (₱)") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("What was wrong?") }, maxLines = 3)
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(notes, amount) }) { Text("Send quote") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
fun MyBidsScreen(state: AppState) {
    if (state.bids.isEmpty()) {
        EmptyText("You have not placed any offers yet.")
        return
    }
    LazyColumn {
        items(state.bids, key = { it.id }) { bid ->
            val request = state.requests.find { it.id == bid.request_id }
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(request?.title ?: "Request ${bid.request_id.take(8)}", fontWeight = FontWeight.Bold)
                        StatusChip(bid.status)
                    }
                    Text("₱${bid.amount}  |  ${bid.kind}  |  ${bid.note}")
                }
            }
        }
    }
}
