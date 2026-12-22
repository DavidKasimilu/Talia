package com.talia.app.ui.screens

import android.app.Activity
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.talia.app.telecom.CallPhase
import com.talia.app.telecom.OngoingCallHelper
import com.talia.app.telecom.TelecomHelper
import com.talia.app.ui.components.CallAvatar
import com.talia.app.ui.components.CallBottomPanel
import com.talia.app.ui.components.CallHeader
import com.talia.app.ui.components.CallPill
import com.talia.app.ui.components.CallPillButton
import com.talia.app.ui.components.CallUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveCallScreen(
    phoneNumber: String,
    contactName: String?,
    isIncoming: Boolean = false,
    onAcceptCall: (() -> Unit)? = null,
    onDeclineCall: (() -> Unit)? = null,
    onEndCall: (durationSeconds: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val callSession by OngoingCallHelper.sessionFlow.collectAsStateWithLifecycle()
    val isNearEar by OngoingCallHelper.isNearEarFlow.collectAsStateWithLifecycle()
    var showMoreSheet by remember { mutableStateOf(false) }
    var showDialpadSheet by remember { mutableStateOf(false) }

    val toneGenerator = remember {
        try {
            ToneGenerator(AudioManager.STREAM_DTMF, 80)
        } catch (_: Exception) {
            null
        }
    }

    LaunchedEffect(phoneNumber, contactName, isIncoming) {
        OngoingCallHelper.dismissIncomingCallPopup(context)
        val current = OngoingCallHelper.sessionFlow.value
        if (current.phase == CallPhase.IDLE || current.phoneNumber != phoneNumber) {
            if (isIncoming) {
                OngoingCallHelper.startIncomingSession(
                    phoneNumber = phoneNumber,
                    contactName = contactName,
                    openFullScreenImmediately = true
                )
            } else {
                OngoingCallHelper.startOutgoingSession(phoneNumber, contactName)
            }
        } else if (!contactName.isNullOrBlank() && current.contactName.isNullOrBlank()) {
            OngoingCallHelper.updateContactNameIfMissing(phoneNumber, contactName)
        }
    }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        try {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Exception) {}
        OngoingCallHelper.acquireProximitySensor(context)

        onDispose {
            OngoingCallHelper.releaseProximitySensor(context)
            try {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } catch (_: Exception) {}
            try {
                toneGenerator?.stopTone()
                toneGenerator?.release()
            } catch (_: Exception) {}
        }
    }

    val isIncomingRinging = callSession.phase == CallPhase.INCOMING_RINGING
    val isOutgoingDialing = callSession.phase == CallPhase.OUTGOING_DIALING && !isIncomingRinging
    val isCallConnected = callSession.isConnected
    val displayContactName = callSession.contactName?.takeIf { it.isNotBlank() }
        ?: contactName?.takeIf { it.isNotBlank() }
        ?: phoneNumber
    val displayPhoneNumber = callSession.phoneNumber.ifBlank { phoneNumber }

    fun handleAnswer() {
        OngoingCallHelper.answerIncomingCallAndOpenFullScreen(
            context = context,
            phoneNumber = displayPhoneNumber,
            contactName = displayContactName
        )
        onAcceptCall?.invoke()
    }

    fun handleDecline() {
        OngoingCallHelper.declineIncomingCall(context)
        onDeclineCall?.invoke()
    }

    fun handleEndCall() {
        val finalDuration = OngoingCallHelper.getCurrentDurationSeconds()
        OngoingCallHelper.endCall(context)
        onEndCall(finalDuration)
    }

    val simCarrier: String = remember(callSession.carrierName, context) {
        callSession.carrierName?.takeIf { it.isNotBlank() }
            ?: TelecomHelper.getAvailableSimCards(context).firstOrNull()?.carrierName
            ?: "SIM"
    }
    val statusText = when {
        isIncomingRinging -> "Incoming call"
        callSession.phase == CallPhase.HOLDING -> "On hold"
        isCallConnected -> callSession.formattedDuration
        else -> "Calling\u2026"
    }
    val numberText = displayPhoneNumber.takeIf { it.isNotBlank() && it != displayContactName }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CallUi.Background)
            .testTag("active_call_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top: status/timer, name, SIM + number, big avatar (Google Phone layout)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(48.dp))
                CallHeader(
                    status = statusText,
                    name = displayContactName,
                    carrier = simCarrier,
                    number = numberText
                )
                Spacer(modifier = Modifier.weight(1f))
                CallAvatar(name = displayContactName, size = 168.dp)
                Spacer(modifier = Modifier.weight(1f))
            }

            // Bottom control panel
            CallBottomPanel {
                if (isIncomingRinging) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CallPill(
                                color = CallUi.EndRed,
                                icon = Icons.Filled.CallEnd,
                                description = "Decline",
                                width = 168.dp,
                                modifier = Modifier.testTag("decline_call_button")
                            ) { handleDecline() }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = "Decline", color = CallUi.TextSecondary, style = MaterialTheme.typography.labelLarge)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CallPill(
                                color = CallUi.AnswerGreen,
                                icon = Icons.Filled.Call,
                                description = "Answer",
                                width = 168.dp,
                                modifier = Modifier.testTag("answer_call_button")
                            ) { handleAnswer() }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = "Answer", color = CallUi.TextSecondary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Top
                    ) {
                        CallPillButton(
                            icon = Icons.Filled.Dialpad,
                            label = "Keypad",
                            onClick = { showDialpadSheet = true }
                        )
                        CallPillButton(
                            icon = if (callSession.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            label = "Mute",
                            active = callSession.isMuted,
                            onClick = { OngoingCallHelper.toggleMute(context) }
                        )
                        CallPillButton(
                            icon = Icons.Filled.VolumeUp,
                            label = "Speaker",
                            active = callSession.isSpeakerOn,
                            onClick = { OngoingCallHelper.toggleSpeaker(context) }
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    CallPill(
                        color = CallUi.EndRed,
                        icon = Icons.Filled.CallEnd,
                        description = "End Call",
                        modifier = Modifier.testTag("end_call_button")
                    ) { handleEndCall() }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }

    // Dialpad sheet for DTMF input during active call
    if (showDialpadSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDialpadSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF1B1B1B)
        ) {
            DtmfDialpadSheetContent(
                onDigit = { digit ->
                    OngoingCallHelper.playDtmf(digit)
                    toneGenerator?.startTone(
                        when (digit) {
                            '1' -> ToneGenerator.TONE_DTMF_1
                            '2' -> ToneGenerator.TONE_DTMF_2
                            '3' -> ToneGenerator.TONE_DTMF_3
                            '4' -> ToneGenerator.TONE_DTMF_4
                            '5' -> ToneGenerator.TONE_DTMF_5
                            '6' -> ToneGenerator.TONE_DTMF_6
                            '7' -> ToneGenerator.TONE_DTMF_7
                            '8' -> ToneGenerator.TONE_DTMF_8
                            '9' -> ToneGenerator.TONE_DTMF_9
                            '0' -> ToneGenerator.TONE_DTMF_0
                            '*' -> ToneGenerator.TONE_DTMF_S
                            '#' -> ToneGenerator.TONE_DTMF_P
                            else -> ToneGenerator.TONE_DTMF_0
                        },
                        150
                    )
                },
                onClose = { showDialpadSheet = false }
            )
        }
    }

    // Proximity sensor ear blackout overlay to prevent accidental touch
    if (isNearEar) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                }
                .testTag("ear_proximity_blackout_screen")
        )
    }
}

@Composable
private fun MoreSheetItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF1B1B1B),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF333333)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFFCCCCCC),
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Medium
                )
            )
        }
    }
}

@Composable
private fun DtmfDialpadSheetContent(
    onDigit: (Char) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Keypad",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close Keypad",
                    tint = Color.White
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val keys = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )

        keys.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { digit ->
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF303030),
                        modifier = Modifier
                            .size(60.dp)
                            .clickable { onDigit(digit[0]) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = digit,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
