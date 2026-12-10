package com.techmatch.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.techmatch.app.MainViewModel
import com.techmatch.app.R

@Composable
fun TechMatchApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsState()
    TechMatchTheme(darkMode = state.darkMode) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val nav = rememberNavController()
            LaunchedEffect(state.token) {
                val current = nav.currentBackStackEntry?.destination?.route
                if (state.token.isBlank()) {
                    if (current != null && current != "login") {
                        nav.navigate("login") { popUpTo(0) { inclusive = true } }
                    }
                } else if (current == "login") {
                    nav.navigate("main") { popUpTo(0) { inclusive = true } }
                }
            }
            NavHost(
                navController = nav,
                startDestination = if (state.token.isBlank()) "login" else "main",
            ) {
                composable("login") {
                    LoginScreen(state, viewModel)
                }
                composable("main") {
                    MainShell(state, viewModel, nav)
                }
                composable("main?tab={tab}") { entry ->
                    MainShell(
                        state = state,
                        viewModel = viewModel,
                        nav = nav,
                        initialTab = entry.arguments?.getString("tab").orEmpty(),
                    )
                }
                composable("request/{id}") { entry ->
                    RequestDetailScreen(
                        requestId = entry.arguments?.getString("id") ?: "",
                        state = state,
                        viewModel = viewModel,
                        onBack = { nav.popBackStack() },
                        onOpenProfile = { id, requestId ->
                            nav.navigate("profile/$id?request=$requestId")
                        },
                        onOpenChat = { requestId, homeownerId ->
                            viewModel.openChat(requestId, homeownerId)
                            nav.navigate("main?tab=chat")
                        },
                    )
                }
                composable("profile/{id}?request={requestId}") { entry ->
                    ProfileScreen(
                        profileId = entry.arguments?.getString("id") ?: "",
                        requestId = entry.arguments?.getString("requestId").orEmpty(),
                        state = state,
                        viewModel = viewModel,
                        onBack = { nav.popBackStack() },
                        onOpenChat = { requestId, homeownerId ->
                            viewModel.openChat(requestId, homeownerId)
                            nav.navigate("main?tab=chat")
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(
    state: com.techmatch.app.AppState,
    viewModel: MainViewModel,
    nav: androidx.navigation.NavHostController,
    initialTab: String = "",
) {
    val isTechnician = state.user?.role == "technician"
    val tabs = if (isTechnician) {
        listOf("Find Work", "Find Tech", "Chat", "My Offers", "Jobs", "Alerts", "Settings")
    } else {
        listOf("Requests", "Find Tech", "Chat", "Jobs", "Alerts", "Settings")
    }
    var tab by rememberSaveable {
        mutableStateOf(if (initialTab == "chat") tabs.indexOf("Chat").coerceAtLeast(0) else 0)
    }
    val screens = tabs

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.techmatch_logo),
                            contentDescription = null,
                            modifier = Modifier.padding(end = 10.dp).size(30.dp),
                        )
                        Text("TechMatch")
                    }
                },
                actions = {
                    ProfileImage(state.user?.avatar_url ?: "", state.user?.name ?: "", 32.dp)
                    Text(
                        state.user?.name ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp, end = 16.dp),
                    )
                },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = {
                            Icon(
                                imageVector = when (label) {
                                    "Requests", "Find Work" -> Icons.Default.Home
                                    "Find Tech" -> Icons.Default.Search
                                    "My Offers", "Jobs" -> Icons.Default.Work
                                    "Chat" -> Icons.Default.Email
                                    "Alerts" -> Icons.Default.Notifications
                                    else -> Icons.Default.Settings
                                },
                                contentDescription = label,
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ConnectivityBanner(state) { viewModel.flush() }
            MessageBanner(state, viewModel)
            if (state.loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            when (screens.getOrNull(tab)) {
                "Requests", "Find Work" -> RequestsScreen(
                    state = state,
                    viewModel = viewModel,
                    technician = isTechnician,
                    onOpen = { id -> nav.navigate("request/$id") },
                    onOpenProfile = { id -> nav.navigate("profile/$id") },
                )

                "Find Tech" -> TechnicianSearchScreen(
                    state = state,
                    viewModel = viewModel,
                    onOpen = { id -> nav.navigate("profile/$id") },
                )

                "Chat" -> ChatScreen(
                    state = state,
                    viewModel = viewModel,
                    onOpenProfile = { id -> nav.navigate("profile/$id") },
                )
                "My Offers" -> MyBidsScreen(state)
                "Jobs" -> JobsScreen(state, viewModel)
                "Alerts" -> AlertsScreen(
                    state = state,
                    viewModel = viewModel,
                    onOpenRequest = { id -> nav.navigate("request/$id") },
                )
                "Settings" -> SettingsScreen(state, viewModel)
            }
        }
    }
}
