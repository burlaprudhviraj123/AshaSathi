package org.arogyasathi.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.arogyasathi.app.agent.RouteResult
import java.util.Locale

/**
 * Senior-friendly, voice-first bottom sheet for AshaSathi.
 *
 * One clear focus per state:
 * - Listening: large pulsing Stop mic button + plain "Speak now" prompt.
 * - Thinking: calm spinner + "Understanding…".
 * - Confirm: high-contrast question card + two large Confirm / Cancel buttons.
 * - Ready / Reply: large readable reply + one big Tap-to-Speak button + optional "Type instead".
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AgentSheet(
    languageTag: String,
    agentState: AgentState,
    listeningLevel: Float,
    agentMessage: String,
    transcript: String,
    suggestions: List<String>,
    pendingConfirm: RouteResult.Confirm?,
    typedCommand: String,
    activePatientName: String? = null,
    onTypedCommandChange: (String) -> Unit,
    onToggleListening: () -> Unit,
    onSubmitText: (String) -> Unit,
    onConfirmAction: () -> Unit,
    onCancelConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isTe = languageTag.startsWith("te")
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showKeyboardInput by remember { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "micPulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseScale",
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Ui.Surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Ui.Line),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Minimal header: title + single X close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (isTe) {
                        "ఆశాసాథి సహాయకుడు"
                    } else {
                        "AshaSathi (${languageTag.substringBefore("-").uppercase(Locale.ROOT)})"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ui.Teal,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = if (isTe) "మూసివేయి" else "Close",
                        tint = Ui.Ink,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            if (!activePatientName.isNullOrBlank()) {
                Surface(
                    color = Ui.PaleTeal,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Text(
                        text = if (isTe) "రోగి: $activePatientName" else "Patient: $activePatientName",
                        color = Ui.Teal,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            when {
                // ── STATE 1: Borderline confidence confirmation (large, crystal clear) ──
                pendingConfirm != null -> {
                    Surface(
                        color = Ui.Paper,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (transcript.isNotBlank()) {
                                Text(
                                    text = "“$transcript”",
                                    fontSize = 14.sp,
                                    color = Ui.Muted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Text(
                                text = pendingConfirm.prompt,
                                fontSize = 20.sp,
                                lineHeight = 27.sp,
                                fontWeight = FontWeight.Bold,
                                color = Ui.Ink,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onCancelConfirm,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFFECEFF1),
                                contentColor = Ui.Ink,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isTe) "వద్దు" else "Cancel",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Button(
                            onClick = onConfirmAction,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Ui.Teal,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isTe) "సరే" else "Confirm",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                // ── STATE 2: Listening ──
                agentState == AgentState.Listening -> {
                    Text(
                        text = if (isTe) "వింటున్నాను… మాట్లాడండి" else "Listening… speak now",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ui.Ink,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(112.dp)
                                .scale(pulse + listeningLevel * 0.1f)
                                .clip(CircleShape)
                                .background(Ui.Coral.copy(alpha = 0.18f)),
                        )
                        Surface(
                            onClick = onToggleListening,
                            shape = CircleShape,
                            color = Ui.Coral,
                            shadowElevation = 6.dp,
                            modifier = Modifier.size(88.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Stop,
                                    contentDescription = if (isTe) "ఆపి చేయండి" else "Stop listening",
                                    tint = Color.White,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (isTe) "పూర్తయిన తర్వాత నొక్కండి" else "Tap to finish",
                        fontSize = 16.sp,
                        color = Ui.Muted,
                    )
                }

                // ── STATE 3: Thinking ──
                agentState == AgentState.Thinking -> {
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator(
                        color = Ui.Teal,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = if (isTe) "అర్థం చేసుకుంటున్నాను…" else "Understanding…",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ui.Ink,
                    )
                    Spacer(Modifier.height(20.dp))
                }

                // ── STATE 4: Ready / Reply / Refused / NeedsSlot ──
                else -> {
                    Text(
                        text = agentMessage.ifBlank {
                            if (isTe) "మీకు ఎలా సహాయం చేయాలి?" else "How can I help you?"
                        },
                        fontSize = 19.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ui.Ink,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (transcript.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isTe) "విన్నది: “$transcript”" else "Heard: “$transcript”",
                            fontSize = 14.sp,
                            color = Ui.Muted,
                            textAlign = TextAlign.Center,
                        )
                    }

                    if (suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            suggestions.take(3).forEach { hint ->
                                Surface(
                                    onClick = { onSubmitText(hint) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = Ui.PaleTeal,
                                ) {
                                    Text(
                                        text = hint,
                                        color = Ui.Teal,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // Big primary voice button in thumb zone
                    Surface(
                        onClick = onToggleListening,
                        shape = CircleShape,
                        color = Ui.Teal,
                        shadowElevation = 6.dp,
                        modifier = Modifier.size(80.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = if (isTe) "మాట్లాడండి" else "Tap to speak",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (isTe) "మాట్లాడటానికి నొక్కండి" else "Tap to speak",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ui.Ink,
                    )

                    Spacer(Modifier.height(12.dp))

                    // Quiet secondary option: reveal typing only when needed
                    TextButton(
                        onClick = { showKeyboardInput = !showKeyboardInput },
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Keyboard,
                            contentDescription = null,
                            tint = Ui.Muted,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isTe) "టైప్ చేయండి" else "Type instead",
                            color = Ui.Muted,
                            fontSize = 15.sp,
                        )
                    }

                    AnimatedVisibility(visible = showKeyboardInput) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = typedCommand,
                                onValueChange = onTypedCommandChange,
                                modifier = Modifier.weight(1f),
                                placeholder = {
                                    Text(
                                        if (isTe) "ఇక్కడ రాయండి…" else "Type what you need…",
                                        fontSize = 15.sp,
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Ui.Teal,
                                    unfocusedBorderColor = Color(0xFFD5DCE0),
                                ),
                            )
                            Surface(
                                onClick = {
                                    if (typedCommand.isNotBlank()) {
                                        onSubmitText(typedCommand)
                                        onTypedCommandChange("")
                                    }
                                },
                                shape = CircleShape,
                                color = if (typedCommand.isNotBlank()) Ui.Teal else Color(0xFFCFD8DC),
                                modifier = Modifier.size(52.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = if (isTe) "పంపండి" else "Send",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
