package com.blueskk.narro.app.feature

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blueskk.narro.app.R
import com.blueskk.narro.app.security.PinVerification
import kotlinx.coroutines.launch

@Composable
internal fun LockScreen(
    biometricEnabled: Boolean,
    verifyPin: suspend (String) -> PinVerification,
    authenticateBiometric: ((Boolean) -> Unit) -> Unit,
    onUnlocked: () -> Unit,
) {
    var pin by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var biometricRequested by rememberSaveable { mutableStateOf(false) }
    val shakeOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val failedText = stringResource(R.string.pin_failed)
    val unavailableText = stringResource(R.string.unknown_error)

    fun requestBiometric() {
        authenticateBiometric { if (it) onUnlocked() }
    }

    fun submitPin(value: String) {
        if (value.length != 4 || verifying) return
        verifying = true
        scope.launch {
            when (val result = verifyPin(value)) {
                PinVerification.Success -> onUnlocked()
                is PinVerification.Failed -> {
                    error = failedText
                    shakeTrigger++
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                }
                is PinVerification.Locked -> {
                    error = resources.getQuantityString(
                        R.plurals.pin_locked_seconds,
                        result.remainingSeconds.toInt(),
                        result.remainingSeconds,
                    )
                    shakeTrigger++
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                }
                PinVerification.Unavailable -> error = unavailableText
            }
            pin = ""
            verifying = false
        }
    }

    fun enterDigit(digit: Int) {
        if (verifying) return
        error = null
        val next = appendPinDigit(pin, digit)
        pin = next
        if (next.length == 4) submitPin(next)
    }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled && !biometricRequested) {
            biometricRequested = true
            requestBiometric()
        }
    }

    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger == 0) return@LaunchedEffect
        shakeOffset.snapTo(0f)
        shakeOffset.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = 450
                -20f at 45
                20f at 90
                -14f at 145
                14f at 200
                -8f at 275
                8f at 350
                0f at 450
            },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.app_name),
            color = MaterialTheme.colorScheme.primary,
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(24.dp))
        Column(
            modifier = Modifier.graphicsLayer { translationX = shakeOffset.value },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(4) { index ->
                    Box(
                        Modifier
                            .size(14.dp)
                            .then(
                                if (index < pin.length) {
                                    Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                                } else {
                                    Modifier.border(
                                        1.5.dp,
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                        CircleShape,
                                    )
                                },
                            ),
                    )
                }
            }
            Box(
                Modifier.fillMaxWidth().height(52.dp),
                contentAlignment = Alignment.Center,
            ) {
                error?.let {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier.width(220.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            listOf(
                listOf(1, 2, 3),
                listOf(4, 5, 6),
                listOf(7, 8, 9),
            ).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    row.forEach { digit ->
                        PinNumberButton(
                            digit = digit,
                            enabled = !verifying,
                            onClick = { enterDigit(digit) },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                if (biometricEnabled) {
                    FilledIconButton(
                        onClick = ::requestBiometric,
                        modifier = Modifier.size(58.dp),
                    ) {
                        Icon(
                            Icons.Default.Fingerprint,
                            stringResource(R.string.biometric_unlock),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.size(58.dp))
                }
                PinNumberButton(
                    digit = 0,
                    enabled = !verifying,
                    onClick = { enterDigit(0) },
                )
                OutlinedIconButton(
                    onClick = {
                        error = null
                        pin = deletePinDigit(pin)
                    },
                    enabled = pin.isNotEmpty() && !verifying,
                    modifier = Modifier.size(58.dp),
                    border = null,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Backspace,
                        stringResource(R.string.delete_pin_digit),
                    )
                }
            }
        }
    }
}

@Composable
private fun PinNumberButton(
    digit: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(58.dp),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) {
                MaterialTheme.colorScheme.outline
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)
            },
        ),
    ) {
        Text(
            digit.toString(),
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

internal fun appendPinDigit(pin: String, digit: Int): String {
    if (digit !in 0..9 || pin.length >= 4) return pin
    return pin + digit
}

internal fun deletePinDigit(pin: String): String = pin.dropLast(1)

@Composable
internal fun PinRegistrationDialog(
    onDismiss: () -> Unit,
    onRegister: suspend (String) -> Boolean,
) {
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (confirming) R.string.pin_confirm_title else R.string.pin_create_title)) },
        text = {
            TextField(
                value = if (confirming) second else first,
                onValueChange = { value ->
                    val filtered = value.filter(Char::isDigit).take(4)
                    if (confirming) second = filtered else first = filtered
                    error = null
                },
                label = { Text(stringResource(R.string.pin_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = error != null,
                supportingText = { error?.let { Text(stringResource(it)) } },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (!confirming) {
                    if (first.length == 4) confirming = true else error = R.string.pin_invalid
                } else if (first != second) {
                    error = R.string.pin_mismatch
                } else {
                    scope.launch { if (onRegister(first)) onDismiss() else error = R.string.unknown_error }
                }
            }) { Text(stringResource(if (confirming) R.string.done else R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

