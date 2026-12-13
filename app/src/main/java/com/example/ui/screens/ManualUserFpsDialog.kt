package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BenchmarkSessionReport
import com.example.data.ManualFpsValidationResult
import com.example.data.ManualFpsValidator
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.GlassSteel
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.NeonRed
import com.example.ui.theme.SurfaceTitaniumBorder
import com.example.ui.theme.SurfaceTitaniumElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ZeroXAccent
import com.example.ui.theme.ZeroXAccentBright
import com.example.ui.theme.ZeroXAccentSoft
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualUserFpsDialog(
    report: BenchmarkSessionReport,
    initialRemoveConfirmation: Boolean = false,
    onSave: (Float?) -> Unit,
    onDismiss: () -> Unit
) {
    val existingFps = report.userReportedFps
    var fpsInput by remember(report.id, existingFps) {
        mutableStateOf(existingFps?.let { ManualFpsValidator.formatFps(it) }.orEmpty())
    }
    var validationError by remember(report.id) { mutableStateOf<String?>(null) }
    var pendingOverwriteFps by remember(report.id) { mutableStateOf<Float?>(null) }
    var pendingRemoveConfirmation by remember(report.id, initialRemoveConfirmation) {
        mutableStateOf(initialRemoveConfirmation && existingFps != null)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("manual_fps_dialog"),
        containerColor = SurfaceTitaniumElevated,
        shape = RoundedCornerShape(20.dp),
        title = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "User-Reported FPS",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                StatusPillBadge(
                    text = "MANUAL",
                    color = ZeroXAccentSoft,
                    showDot = false
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${report.sessionLabel} • ${report.gameTitle}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MetallicSilver,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Enter the FPS you observed in Game Turbo or an external overlay. ZeroX Boost does not measure external game FPS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                when {
                    pendingRemoveConfirmation && existingFps != null -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_fps_remove_confirm_box"),
                            shape = RoundedCornerShape(12.dp),
                            color = GlassSteel,
                            border = BorderStroke(1.dp, NeonRed.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Confirm Removal",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = NeonRed,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Remove User-Reported FPS (${ManualFpsValidator.formatFps(existingFps)} FPS) from ${report.sessionLabel}? Other session metrics will stay unchanged.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    pendingOverwriteFps != null && existingFps != null -> {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_fps_overwrite_confirm_box"),
                            shape = RoundedCornerShape(12.dp),
                            color = GlassSteel,
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.60f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Confirm Overwrite",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AmberWarning,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Replace saved User-Reported FPS (${ManualFpsValidator.formatFps(existingFps)} FPS) with ${ManualFpsValidator.formatFps(pendingOverwriteFps!!)} FPS for ${report.sessionLabel}?",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    else -> {
                        OutlinedTextField(
                            value = fpsInput,
                            onValueChange = {
                                fpsInput = it
                                validationError = null
                            },
                            label = { Text("User-Reported FPS (1–240)", fontSize = 12.sp) },
                            placeholder = { Text("e.g. 59.5", fontSize = 12.sp) },
                            singleLine = true,
                            isError = validationError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_fps_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ZeroXAccentBright,
                                unfocusedBorderColor = SurfaceTitaniumBorder,
                                errorBorderColor = NeonRed,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )

                        if (validationError != null) {
                            Text(
                                text = validationError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = NeonRed,
                                modifier = Modifier.testTag("manual_fps_validation_error")
                            )
                        } else {
                            Text(
                                text = "Supported range: 1 to 240 FPS. Stored separately from device telemetry.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }

                        if (existingFps != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { pendingRemoveConfirmation = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("manual_fps_remove_button")
                                ) {
                                    Text("Remove Entry", color = NeonRed, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                pendingRemoveConfirmation && existingFps != null -> {
                    Button(
                        onClick = { onSave(null) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonRed),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("manual_fps_confirm_remove_button")
                    ) {
                        Text("Confirm Remove", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                pendingOverwriteFps != null -> {
                    Button(
                        onClick = { onSave(pendingOverwriteFps) },
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("manual_fps_confirm_overwrite_button")
                    ) {
                        Text("Confirm Overwrite", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                else -> {
                    Button(
                        onClick = {
                            when (val result = ManualFpsValidator.validateInput(fpsInput)) {
                                is ManualFpsValidationResult.Invalid -> {
                                    validationError = result.errorMessage
                                }
                                is ManualFpsValidationResult.Valid -> {
                                    if (existingFps != null && abs(result.fps - existingFps) > 0.001f) {
                                        pendingOverwriteFps = result.fps
                                    } else {
                                        onSave(result.fps)
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ZeroXAccent),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("manual_fps_save_button")
                    ) {
                        Text("Save", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("manual_fps_cancel_button")
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
