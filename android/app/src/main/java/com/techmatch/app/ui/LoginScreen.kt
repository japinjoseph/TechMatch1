package com.techmatch.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.techmatch.app.AppState
import com.techmatch.app.MainViewModel
import com.techmatch.app.R

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePassword: (() -> Unit)? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = { onTogglePassword?.invoke() }) {
                    Icon(
                        if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                    )
                }
            }
        } else null,
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryAction(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun RoleButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        ),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(label)
    }
}

@Composable
fun LoginScreen(state: AppState, viewModel: MainViewModel) {
    var mode by rememberSaveable { mutableStateOf("signin") }
    var phone by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("homeowner") }
    var address by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmationVisible by remember { mutableStateOf(false) }

    LaunchedEffect(state.devCode) {
        if (state.devCode.isNotBlank()) code = state.devCode
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.background,
                    )
                )
            )
            .imePadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.techmatch_logo),
                contentDescription = "TechMatch logo",
                modifier = Modifier.size(76.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "TechMatch",
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Home repairs, matched fairly.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            ConnectivityBanner(state) { viewModel.flush() }
            Spacer(Modifier.height(24.dp))

            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    when (mode) {
                        "create" -> {
                            Text(
                                "Create your account",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                "Join your neighborhood's trusted repair network.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.height(18.dp))
                            AuthField(name, { name = it }, "Full name", Icons.Default.Person)
                            Spacer(Modifier.height(12.dp))
                            AuthField(
                                phone,
                                { phone = it },
                                "Mobile number",
                                Icons.Default.Phone,
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(12.dp))
                            AuthField(
                                address,
                                { address = it },
                                "Address / area (optional)",
                                Icons.Default.Place,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("I am a", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(6.dp))
                            Row {
                                RoleButton(
                                    "Homeowner",
                                    Icons.Default.Home,
                                    role == "homeowner",
                                    { role = "homeowner" },
                                    Modifier.weight(1f),
                                )
                                Spacer(Modifier.size(10.dp))
                                RoleButton(
                                    "Technician",
                                    Icons.Default.Work,
                                    role == "technician",
                                    { role = "technician" },
                                    Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            AuthField(
                                password,
                                { password = it },
                                "Create password",
                                Icons.Default.Lock,
                                isPassword = true,
                                passwordVisible = passwordVisible,
                                onTogglePassword = { passwordVisible = !passwordVisible },
                            )
                            Spacer(Modifier.height(12.dp))
                            AuthField(
                                confirmation,
                                { confirmation = it },
                                "Confirm password",
                                Icons.Default.Lock,
                                isPassword = true,
                                passwordVisible = confirmationVisible,
                                onTogglePassword = { confirmationVisible = !confirmationVisible },
                                imeAction = ImeAction.Done,
                                onDone = {
                                    viewModel.register(phone.trim(), name.trim(), role, password, confirmation, address.trim())
                                },
                            )
                            Text(
                                "Use at least 8 characters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.height(14.dp))
                            PrimaryAction("Create account") {
                                viewModel.register(phone.trim(), name.trim(), role, password, confirmation, address.trim())
                            }
                            TextButton(onClick = { mode = "signin" }, modifier = Modifier.fillMaxWidth()) {
                                Text("Already have an account? Sign in")
                            }
                        }

                        "recover" -> {
                            Text(
                                "Can't remember your password?",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                "We'll text a code to the mobile number on your account. Enter it to sign right back in.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.height(18.dp))
                            AuthField(
                                phone,
                                { phone = it },
                                "Account mobile number",
                                Icons.Default.Phone,
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(12.dp))
                            PrimaryAction("Send verification code") {
                                viewModel.requestPasswordReset(phone.trim())
                            }
                            Spacer(Modifier.height(16.dp))
                            AuthField(
                                code,
                                { code = it.filter { char -> char.isDigit() }.take(6) },
                                "6-digit code",
                                Icons.Default.Email,
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                                onDone = { viewModel.verifyPasswordReset(phone, code) },
                            )
                            Spacer(Modifier.height(12.dp))
                            PrimaryAction("Verify & sign in") {
                                viewModel.verifyPasswordReset(phone, code)
                            }
                            TextButton(onClick = { mode = "signin" }, modifier = Modifier.fillMaxWidth()) {
                                Text("Back to sign in")
                            }
                        }

                        else -> {
                            Text(
                                "Welcome back",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                "Sign in to find trusted local help.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                            Spacer(Modifier.height(18.dp))
                            AuthField(
                                phone,
                                { phone = it },
                                "Mobile number",
                                Icons.Default.Phone,
                                keyboardType = KeyboardType.Phone,
                            )
                            Spacer(Modifier.height(12.dp))
                            AuthField(
                                password,
                                { password = it },
                                "Password",
                                Icons.Default.Lock,
                                isPassword = true,
                                passwordVisible = passwordVisible,
                                onTogglePassword = { passwordVisible = !passwordVisible },
                                imeAction = ImeAction.Done,
                                onDone = { viewModel.loginWithPassword(phone.trim(), password) },
                            )
                            TextButton(onClick = { mode = "recover"; code = "" }) {
                                Text("Forgot password?")
                            }
                            Spacer(Modifier.height(8.dp))
                            PrimaryAction("Sign in") {
                                viewModel.loginWithPassword(phone.trim(), password)
                            }
                            TextButton(onClick = { mode = "create" }, modifier = Modifier.fillMaxWidth()) {
                                Text("New here? Create an account")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Find a technician near you, compare bids, and pay only for the work you approve.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center,
            )
            MessageBanner(state, viewModel)
        }
    }
}
