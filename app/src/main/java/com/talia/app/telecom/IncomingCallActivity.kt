package com.talia.app.telecom

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.talia.app.ui.components.CallAvatar
import com.talia.app.ui.components.CallBottomPanel
import com.talia.app.ui.components.CallDtmfPad
import com.talia.app.ui.components.CallHeader
import com.talia.app.ui.components.CallPill
import com.talia.app.ui.components.CallPillButton
import com.talia.app.ui.components.CallUi
import kotlinx.coroutines.delay

/**
 * Full-screen call screen for the lock screen / screen-off case.
 *
 * Launched by the incoming-call notification's full-screen intent. It turns the display on and
 * shows over the keyguard, but ONLY this screen does: the rest of the app never appears over the
 * lock screen. It shows Accept / Decline while ringing, and a small in-call screen (timer, mute,
 * speaker, end) after the call is answered. It closes itself when the call is over.
 */
class IncomingCallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        enableEdgeToEdge()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CallScreen(onClose = { finishAndRemoveTask() })
            }
        }
    }
}

@Composable
private fun CallScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val session by OngoingCallHelper.sessionFlow.collectAsState()
    val popup by OngoingCallHelper.incomingPopupFlow.collectAsState()

    val phase = session.phase
    var callWasSeen by remember { mutableStateOf(false) }
    var showKeypad by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val isRinging = phase == CallPhase.INCOMING_RINGING
    val isInCall = phase == CallPhase.ACTIVE || phase == CallPhase.HOLDING || phase == CallPhase.OUTGOING_DIALING

    // Close when the call is over (declined, ended, or the caller hung up)
    LaunchedEffect(phase) {
        if (isRinging || isInCall) {
            callWasSeen = true
        } else if (callWasSeen) {
            delay(350L)
            onClose()
        }
    }
    // Safety: nothing to show (stale launch)
    LaunchedEffect(Unit) {
        delay(3_000L)
        if (!callWasSeen) onClose()
    }

    val number = session.phoneNumber.ifBlank { popup?.callerNumber.orEmpty() }
    val savedName = (session.contactName ?: popup?.callerName)
        ?.takeIf { it.isNotBlank() && it != number }
    val displayName = savedName ?: number.ifBlank { "Unknown caller" }
    val carrier = session.carrierName ?: popup?.carrierName

    val statusText = when {
        isRinging -> "Incoming call"
        phase == CallPhase.OUTGOING_DIALING -> "Calling\u2026"
        phase == CallPhase.HOLDING -> "On hold"
        isInCall -> session.formattedDuration
        else -> "Call ended"
    }

    // While ringing, Back must not dismiss the call screen by accident
    BackHandler(enabled = isRinging) { }
    BackHandler(enabled = !isRinging) { onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CallUi.Background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                    name = displayName,
                    carrier = carrier,
                    number = if (savedName != null) number else null
                )
                Spacer(modifier = Modifier.weight(1f))
                if (showKeypad && isInCall) {
                    CallDtmfPad(onDigit = { digit -> OngoingCallHelper.playDtmf(digit) })
                } else {
                    CallAvatar(name = displayName, size = 158.dp)
                }
                Spacer(modifier = Modifier.weight(1f))
            }

            CallBottomPanel {
                if (isRinging) {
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
                                width = 168.dp
                            ) { IncomingCallPopupHelper.declineIncomingCall(context) }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = "Decline", color = CallUi.TextSecondary, fontSize = 15.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CallPill(
                                color = CallUi.AnswerGreen,
                                icon = Icons.Filled.Call,
                                description = "Answer",
                                width = 168.dp
                            ) {
                                TaliaOverlayService.dismissCallOverlay(context)
                                OngoingCallHelper.answerIncomingCallAndOpenFullScreen(
                                    context = context,
                                    phoneNumber = number,
                                    contactName = savedName
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = "Answer", color = CallUi.TextSecondary, fontSize = 15.sp)
                        }
                    }
                } else if (isInCall) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        CallPillButton(
                            icon = Icons.Filled.Dialpad,
                            label = "Keypad",
                            active = showKeypad,
                            onClick = { showKeypad = !showKeypad }
                        )
                        CallPillButton(
                            icon = if (session.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            label = "Mute",
                            active = session.isMuted,
                            onClick = { OngoingCallHelper.toggleMute(context) }
                        )
                        CallPillButton(
                            icon = Icons.Filled.VolumeUp,
                            label = "Speaker",
                            active = session.isSpeakerOn,
                            onClick = { OngoingCallHelper.toggleSpeaker(context) }
                        )
                        Box {
                            CallPillButton(
                                icon = Icons.Filled.MoreVert,
                                label = "More",
                                active = showMoreMenu,
                                onClick = { showMoreMenu = true }
                            )
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (phase == CallPhase.HOLDING) "Resume" else "Hold")
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        OngoingCallHelper.toggleHold()
                                    }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    CallPill(
                        color = CallUi.EndRed,
                        icon = Icons.Filled.CallEnd,
                        description = "End call"
                    ) { OngoingCallHelper.endCall(context) }
                    Spacer(modifier = Modifier.height(6.dp))
                } else {
                    Spacer(modifier = Modifier.height(96.dp))
                }
            }
        }
    }
}
