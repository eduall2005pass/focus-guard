package com.focusguard.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.focusguard.data.security.SecurityPinManager
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.ui.screens.AdminConsoleDialog
import com.focusguard.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun SetSecurityPinDialog(
    pinManager: SecurityPinManager = LocalContext.current.let { ctx -> remember(ctx) { SecurityPinManager(ctx) } },
    allowDismiss: Boolean = false,
    onPinSetSuccess: () -> Unit,
    onDismiss: () -> Unit = {}
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    FocusGuardTheme {
        AlertDialog(
            onDismissRequest = {
                if (allowDismiss) onDismiss()
            },
            properties = DialogProperties(
                dismissOnBackPress = allowDismiss,
                dismissOnClickOutside = allowDismiss
            ),
            icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = GuardGreenText) },
            title = {
                Text(
                    text = "Set Security PIN",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Create a 4–8 digit PIN to protect Focus Guard security settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )

                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                pin = it
                                errorMessage = null
                            }
                        },
                        label = { Text("New PIN (4–8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                confirmPin = it
                                errorMessage = null
                            }
                        },
                        label = { Text("Confirm PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pin.length < SecurityPinManager.MIN_PIN_LENGTH) {
                            errorMessage = "PIN must be at least 4 digits"
                            return@Button
                        }
                        if (pin != confirmPin) {
                            errorMessage = "PINs do not match"
                            return@Button
                        }
                        if (pinManager.setPin(pin)) {
                            Toast.makeText(context, "Security PIN saved", Toast.LENGTH_SHORT).show()
                            onPinSetSuccess()
                        } else {
                            errorMessage = "Could not save PIN"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GuardGreenContainer,
                        contentColor = GuardGreenText
                    )
                ) {
                    Text("Save PIN", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = if (allowDismiss) {
                {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            } else null,
            containerColor = DarkSurface,
            textContentColor = TextPrimary
        )
    }
}

@Composable
fun EnterSecurityPinDialog(
    pinManager: SecurityPinManager = LocalContext.current.let { ctx -> remember(ctx) { SecurityPinManager(ctx) } },
    onPinVerified: () -> Unit,
    onCancel: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(pinManager.getRemainingLockoutSeconds()) }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = pinManager.getRemainingLockoutSeconds()
        }
    }

    FocusGuardTheme {
        AlertDialog(
            onDismissRequest = onCancel,
            icon = { Icon(Icons.Default.Password, contentDescription = null, tint = GuardGreenText) },
            title = {
                Text(
                    text = "Enter Security PIN",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Enter your security PIN to access protected settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )

                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                pin = it
                                errorMessage = null
                            }
                        },
                        enabled = lockoutSeconds <= 0,
                        label = { Text("Security PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val displayError = if (lockoutSeconds > 0) {
                        "Too many failed attempts. Try again in ${lockoutSeconds}s."
                    } else {
                        errorMessage
                    }
                    if (displayError != null) {
                        Text(
                            text = displayError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = lockoutSeconds <= 0,
                    onClick = {
                        val remaining = pinManager.getRemainingLockoutSeconds()
                        if (remaining > 0) {
                            lockoutSeconds = remaining
                            return@Button
                        }
                        if (pinManager.verifyPin(pin)) {
                            onPinVerified()
                        } else {
                            pin = ""
                            val updatedLockout = pinManager.getRemainingLockoutSeconds()
                            if (updatedLockout > 0) {
                                lockoutSeconds = updatedLockout
                                errorMessage = null
                            } else {
                                errorMessage = "Incorrect PIN. Please try again."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GuardGreenContainer,
                        contentColor = GuardGreenText
                    )
                ) {
                    Text("Unlock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancel) {
                    Text("Cancel", color = TextMuted)
                }
            },
            containerColor = DarkSurface,
            textContentColor = TextPrimary
        )
    }
}

@Composable
fun ChangeSecurityPinDialog(
    pinManager: SecurityPinManager = LocalContext.current.let { ctx -> remember(ctx) { SecurityPinManager(ctx) } },
    allowDismiss: Boolean = true,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmNewPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableIntStateOf(pinManager.getRemainingLockoutSeconds()) }

    fun handleDismiss() {
        SecurityPinManager.lockSession()
        onDismiss()
    }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0) {
            delay(1000L)
            lockoutSeconds = pinManager.getRemainingLockoutSeconds()
        }
    }

    FocusGuardTheme {
        AlertDialog(
            onDismissRequest = {
                if (allowDismiss) handleDismiss()
            },
            properties = DialogProperties(
                dismissOnBackPress = allowDismiss,
                dismissOnClickOutside = allowDismiss
            ),
            icon = { Icon(Icons.Default.Password, contentDescription = null, tint = GuardGreenText) },
            title = {
                Text(
                    text = "Change Security PIN",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                oldPin = it
                                errorMessage = null
                            }
                        },
                        enabled = lockoutSeconds <= 0,
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = newPin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                newPin = it
                                errorMessage = null
                            }
                        },
                        enabled = lockoutSeconds <= 0,
                        label = { Text("New PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = confirmNewPin,
                        onValueChange = {
                            if (it.length <= SecurityPinManager.MAX_PIN_LENGTH && it.all { char -> char.isDigit() }) {
                                confirmNewPin = it
                                errorMessage = null
                            }
                        },
                        enabled = lockoutSeconds <= 0,
                        label = { Text("Confirm New PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val displayError = if (lockoutSeconds > 0) {
                        "Too many failed attempts. Try again in ${lockoutSeconds}s."
                    } else {
                        errorMessage
                    }
                    if (displayError != null) {
                        Text(
                            text = displayError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = lockoutSeconds <= 0,
                    onClick = {
                        val remaining = pinManager.getRemainingLockoutSeconds()
                        if (remaining > 0) {
                            lockoutSeconds = remaining
                            return@Button
                        }
                        if (!pinManager.verifyPin(oldPin)) {
                            oldPin = ""
                            val updatedLockout = pinManager.getRemainingLockoutSeconds()
                            if (updatedLockout > 0) {
                                lockoutSeconds = updatedLockout
                                errorMessage = null
                            } else {
                                errorMessage = "Current PIN is incorrect"
                            }
                            return@Button
                        }
                        if (newPin.length < SecurityPinManager.MIN_PIN_LENGTH) {
                            errorMessage = "New PIN must be at least 4 digits"
                            return@Button
                        }
                        if (newPin != confirmNewPin) {
                            errorMessage = "New PINs do not match"
                            return@Button
                        }
                        if (pinManager.setPin(newPin)) {
                            Toast.makeText(context, "PIN changed successfully", Toast.LENGTH_SHORT).show()
                            handleDismiss()
                        } else {
                            errorMessage = "Could not change PIN"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GuardGreenContainer,
                        contentColor = GuardGreenText
                    )
                ) {
                    Text("Update PIN", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = if (allowDismiss) {
                {
                    TextButton(onClick = { handleDismiss() }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            } else null,
            containerColor = DarkSurface,
            textContentColor = TextPrimary
        )
    }
}

@Composable
fun SecurityThreeDotMenu(
    modifier: Modifier = Modifier,
    tint: Color = TextPrimary,
    pinManager: SecurityPinManager? = null,
    dpcController: DevicePolicyController? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val actualPinManager = pinManager ?: remember(context) { SecurityPinManager(context) }
    val actualDpcController = dpcController ?: remember(context) { DevicePolicyController(context) }

    var showPinDialog by remember { mutableStateOf(false) }
    var showSetPinDialog by remember { mutableStateOf(false) }
    var showSecurityOptionsDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                showPinDialog = false
                showSetPinDialog = false
                showSecurityOptionsDialog = false
                showChangePinDialog = false
                SecurityPinManager.lockSession()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            SecurityPinManager.lockSession()
        }
    }

    if (showSetPinDialog) {
        SetSecurityPinDialog(
            pinManager = actualPinManager,
            allowDismiss = true,
            onPinSetSuccess = {
                showSetPinDialog = false
                showSecurityOptionsDialog = true
            },
            onDismiss = {
                showSetPinDialog = false
            }
        )
    }

    if (showPinDialog) {
        EnterSecurityPinDialog(
            pinManager = actualPinManager,
            onPinVerified = {
                showPinDialog = false
                showSecurityOptionsDialog = true
            },
            onCancel = {
                showPinDialog = false
            }
        )
    }

    if (showSecurityOptionsDialog) {
        AdminConsoleDialog(
            dpcController = actualDpcController,
            onChangePin = {
                showSecurityOptionsDialog = false
                showChangePinDialog = true
            },
            onDismiss = {
                showSecurityOptionsDialog = false
                SecurityPinManager.lockSession()
            }
        )
    }

    if (showChangePinDialog) {
        ChangeSecurityPinDialog(
            pinManager = actualPinManager,
            onDismiss = { showChangePinDialog = false }
        )
    }

    Box(modifier = modifier) {
        IconButton(
            onClick = {
                if (actualPinManager.isPinSet()) {
                    showPinDialog = true
                } else {
                    showSetPinDialog = true
                }
            }
        ) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = "Security Options",
                tint = tint
            )
        }
    }
}
