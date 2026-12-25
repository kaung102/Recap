package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.TelegramAuthPhase
import com.example.data.remote.TelegramAuthUiState
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val TelegramBlue = Color(0xFF26A5E4)
private val TelegramBlueBg = Color(0x1F26A5E4)
private val TelegramBlueBorder = Color(0x6626A5E4)

@Composable
fun TelegramAccountCard(
    authState: TelegramAuthUiState,
    autoExpandSignal: Int = 0,
    onConnectApi: (apiId: String, apiHash: String) -> Unit,
    onSubmitPhone: (phone: String) -> Unit,
    onSubmitCode: (code: String) -> Unit,
    onSubmitPassword: (password: String) -> Unit,
    onLogout: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var apiIdInput by remember { mutableStateOf("") }
    var apiHashInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("") }
    var codeInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }

    LaunchedEffect(autoExpandSignal) {
        if (autoExpandSignal > 0) {
            expanded = true
        }
    }

    LaunchedEffect(authState.phase) {
        when (authState.phase) {
            TelegramAuthPhase.WAIT_PHONE,
            TelegramAuthPhase.WAIT_CODE,
            TelegramAuthPhase.WAIT_PASSWORD -> expanded = true
            TelegramAuthPhase.READY -> {
                // Clear transient secret inputs from memory after successful sign-in
                apiHashInput = ""
                codeInput = ""
                passwordInput = ""
            }
            else -> Unit
        }
    }

    val isReady = authState.phase == TelegramAuthPhase.READY
    val statusBadge = when (authState.phase) {
        TelegramAuthPhase.READY -> "Connected"
        TelegramAuthPhase.INITIALIZING -> "Connecting..."
        TelegramAuthPhase.WAIT_PHONE -> "Enter Phone"
        TelegramAuthPhase.WAIT_CODE -> "Enter OTP"
        TelegramAuthPhase.WAIT_PASSWORD -> "2FA Needed"
        TelegramAuthPhase.ERROR -> "Error"
        TelegramAuthPhase.DISCONNECTED -> "Private Links"
    }
    val subtitle = when (authState.phase) {
        TelegramAuthPhase.READY -> {
            val who = listOf(authState.displayName, authState.username)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
                .ifBlank { "Account Connected" }
            "$who — t.me/c/... Ready"
        }
        TelegramAuthPhase.INITIALIZING -> "Starting encrypted TDLib session..."
        TelegramAuthPhase.WAIT_PHONE -> "Step 2/3: Enter phone number (+959...)"
        TelegramAuthPhase.WAIT_CODE -> "Step 3/3: Enter OTP code from Telegram"
        TelegramAuthPhase.WAIT_PASSWORD -> "Enter Telegram 2FA Cloud Password"
        TelegramAuthPhase.ERROR -> "Tap to check API ID / Hash or retry"
        TelegramAuthPhase.DISCONNECTED -> "Sign in for t.me/c/... & large videos (>20MB)"
    }

    DarkStudioCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .testTag("telegram_account_header"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isReady) SuccessGreenBg else TelegramBlueBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.Send,
                    contentDescription = "Telegram account",
                    tint = if (isReady) SuccessGreen else TelegramBlue,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Telegram Login (Private Links)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isReady) SuccessGreenBg else TelegramBlueBg,
                border = BorderStroke(1.dp, if (isReady) SuccessGreenBorder else TelegramBlueBorder),
            ) {
                Text(
                    text = statusBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isReady) SuccessGreen else TelegramBlue,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse Telegram login" else "Expand Telegram login",
                tint = TextSecondary,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (authState.phase) {
                    TelegramAuthPhase.DISCONNECTED, TelegramAuthPhase.ERROR -> {
                        Text(
                            text = "my.telegram.org မှ 'API development tools' ကို ဖွင့်ပြီး ကိုယ်ပိုင် App api_id နဲ့ App api_hash ကို ထည့်ပေးပါ။ (Key များကို ဖုန်းတွင်း Keystore ဖြင့် encrypted သိမ်းဆည်းပါသည်)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedTextField(
                            value = apiIdInput,
                            onValueChange = { apiIdInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Telegram API ID") },
                            placeholder = { Text("e.g. 12345678", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            colors = telegramFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telegram_api_id_input"),
                        )
                        OutlinedTextField(
                            value = apiHashInput,
                            onValueChange = { apiHashInput = it.trim() },
                            label = { Text("Telegram API Hash") },
                            placeholder = { Text("32-character hex hash", color = TextMuted) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(14.dp),
                            colors = telegramFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telegram_api_hash_input"),
                        )
                        OutlinedButton(
                            onClick = { onConnectApi(apiIdInput, apiHashInput) },
                            enabled = !authState.isBusy && apiIdInput.isNotBlank() && apiHashInput.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, TelegramBlue),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("telegram_connect_api_button"),
                        ) {
                            if (authState.isBusy) {
                                CircularProgressIndicator(
                                    color = TelegramBlue,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Start Telegram Login")
                        }
                    }

                    TelegramAuthPhase.INITIALIZING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 6.dp),
                        ) {
                            CircularProgressIndicator(
                                color = TelegramBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Telegram session ချိတ်ဆက်နေပါသည်...",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }

                    TelegramAuthPhase.WAIT_PHONE -> {
                        Text(
                            text = "နိုင်ငံကုဒ်ပါတဲ့ သင့် Telegram ဖုန်းနံပါတ် ထည့်ပေးပါ (ဥပမာ +959xxxxxxxxx)။",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            label = { Text("Phone Number (E.164)") },
                            placeholder = { Text("+959123456789", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            shape = RoundedCornerShape(14.dp),
                            colors = telegramFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telegram_phone_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSubmitPhone(phoneInput) },
                                enabled = !authState.isBusy && phoneInput.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, TelegramBlue),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("telegram_send_otp_button"),
                            ) {
                                if (authState.isBusy) {
                                    CircularProgressIndicator(color = TelegramBlue, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Send OTP")
                            }
                            OutlinedButton(
                                onClick = onLogout,
                                enabled = !authState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("telegram_reset_api_button"),
                            ) {
                                Text("Reset")
                            }
                        }
                    }

                    TelegramAuthPhase.WAIT_CODE -> {
                        Text(
                            text = "Telegram app ထဲရောက်လာတဲ့ OTP ဂဏန်း code ကို ထည့်ပေးပါ။",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("OTP Verification Code") },
                            placeholder = { Text("12345", color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            colors = telegramFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telegram_code_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSubmitCode(codeInput) },
                                enabled = !authState.isBusy && codeInput.length >= 4,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, TelegramBlue),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("telegram_verify_code_button"),
                            ) {
                                if (authState.isBusy) {
                                    CircularProgressIndicator(color = TelegramBlue, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Verify OTP")
                            }
                            OutlinedButton(
                                onClick = onLogout,
                                enabled = !authState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Cancel")
                            }
                        }
                    }

                    TelegramAuthPhase.WAIT_PASSWORD -> {
                        val hintLine = if (authState.passwordHint.isNotBlank()) {
                            "2FA Password ထည့်ပေးပါ (Hint: ${authState.passwordHint})။"
                        } else {
                            "သင့် Telegram 2FA Cloud Password ထည့်ပေးပါ။"
                        }
                        Text(
                            text = hintLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("2FA Cloud Password") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = TelegramBlue) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(14.dp),
                            colors = telegramFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telegram_2fa_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSubmitPassword(passwordInput) },
                                enabled = !authState.isBusy && passwordInput.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, TelegramBlue),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("telegram_unlock_2fa_button"),
                            ) {
                                if (authState.isBusy) {
                                    CircularProgressIndicator(color = TelegramBlue, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Unlock")
                            }
                            OutlinedButton(
                                onClick = onLogout,
                                enabled = !authState.isBusy,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Cancel")
                            }
                        }
                    }

                    TelegramAuthPhase.READY -> {
                        Text(
                            text = "ချိတ်ဆက်ထားပြီးပါပြီ။ သင့်အကောင့်ဝင်ထားတဲ့ Private Telegram channel/group link (https://t.me/c/...) နဲ့ ဖိုင်ကြီးတဲ့ Public video (>20MB) တွေကို အပေါ်က Fetch box ထဲမှာ တိုက်ရိုက်ဒေါင်းနိုင်ပါပြီ။",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        OutlinedButton(
                            onClick = onLogout,
                            enabled = !authState.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = EmberRed),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("telegram_logout_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Logout,
                                contentDescription = "Log out of Telegram",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Log Out & Clear Session")
                        }
                    }
                }

                if (!authState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = authState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmberRed,
                    )
                }
                if (!authState.infoMessage.isNullOrBlank() && authState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = authState.infoMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = SuccessGreen,
                    )
                }
            }
        }
    }
}

@Composable
private fun telegramFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = CardSurfaceElevated,
    unfocusedContainerColor = CardSurfaceElevated,
    focusedBorderColor = TelegramBlue,
    unfocusedBorderColor = SubtleBorder,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
)
