package com.talia.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.talia.app.data.models.ContactItem
import com.talia.app.telecom.TelecomHelper

/**
 * Google Messages "New chat" screen: back arrow, "To:" field with a "With:" SIM chip,
 * then the contacts in rounded cards. Same API as the old dialog.
 */
@Composable
fun NewChatDialog(
    contacts: List<ContactItem>,
    onDismiss: () -> Unit,
    onStartChat: (number: String, name: String?) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current

    val simLabel = remember {
        try {
            TelecomHelper.getAvailableSimCards(context).firstOrNull()?.carrierName
        } catch (_: Exception) {
            null
        }
    }

    val filteredContacts = remember(contacts, query) {
        if (query.isBlank()) contacts
        else {
            val q = query.trim().lowercase()
            contacts.filter {
                it.displayName.lowercase().contains(q) || it.primaryNumber.contains(q)
            }
        }
    }
    val typedNumber = query.trim()
    val typedLooksLikeNumber = typedNumber.isNotBlank() && typedNumber.any { it.isDigit() } &&
        typedNumber.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(onBack = onDismiss)
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0xFF1F1F1F)),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxHeight()
                .background(Color(0xFF1F1F1F))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .testTag("new_chat_dialog")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color(0xFFE2E2E2)
                    )
                }
                Text(
                    text = "New chat",
                    fontSize = 22.sp,
                    color = Color(0xFFE2E2E2),
                    modifier = Modifier.padding(start = 8.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFF2A2A2A))
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "To:", fontSize = 17.sp, color = Color(0xFFC6C6C6))
                    Spacer(modifier = Modifier.width(18.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Name, phone number, or group",
                                fontSize = 17.sp,
                                color = Color(0xFFC6C6C6)
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color(0xFFE2E2E2), fontSize = 17.sp),
                            cursorBrush = SolidColor(Color(0xFFE2E2E2)),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = {
                                if (typedLooksLikeNumber) onStartChat(typedNumber, null)
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("new_chat_recipient_input")
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Filled.Clear,
                                contentDescription = "Clear",
                                tint = Color(0xFFC6C6C6),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "With:", fontSize = 17.sp, color = Color(0xFFC6C6C6))
                    Spacer(modifier = Modifier.width(14.dp))
                    Row(
                        modifier = Modifier
                            .border(1.dp, Color(0xFF474747), RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 22.dp, height = 28.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFFB80672)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "1",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White
                            )
                        }
                        Text(
                            text = simLabel ?: "SIM",
                            fontSize = 17.sp,
                            color = Color(0xFFE2E2E2),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (typedLooksLikeNumber) {
                    item(key = "send_to_typed_number") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(28.dp))
                                .background(Color(0xFF2A2A2A))
                                .clickable { onStartChat(typedNumber, null) }
                                .padding(horizontal = 20.dp, vertical = 18.dp)
                                .testTag("start_chat_with_number_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            ChatAvatarCircle(name = "#", seed = typedNumber)
                            Text(
                                text = "Send to $typedNumber",
                                fontSize = 18.sp,
                                color = Color(0xFFE2E2E2)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }

                itemsIndexed(
                    filteredContacts,
                    key = { index, contact -> "new_chat_contact_${contact.id}_${contact.primaryNumber}_$index" }
                ) { index, contact ->
                    val shape = RoundedCornerShape(
                        topStart = if (index == 0) 28.dp else 4.dp,
                        topEnd = if (index == 0) 28.dp else 4.dp,
                        bottomStart = if (index == filteredContacts.lastIndex) 28.dp else 4.dp,
                        bottomEnd = if (index == filteredContacts.lastIndex) 28.dp else 4.dp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color(0xFF2A2A2A))
                            .clickable { onStartChat(contact.primaryNumber, contact.displayName) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ChatAvatarCircle(name = contact.displayName, seed = contact.displayName)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.displayName,
                                fontSize = 18.sp,
                                color = Color(0xFFE2E2E2),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = contact.primaryNumber,
                                fontSize = 15.sp,
                                color = Color(0xFFC6C6C6),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ChatAvatarCircle(name: String, seed: String) {
    val palette = listOf(
        Color(0xFFFF63B8), Color(0xFFFA903E), Color(0xFF7FD6C2),
        Color(0xFFB8965D), Color(0xFF8AB4F8), Color(0xFFC6A0F6)
    )
    PhotoAvatar(
        name = name,
        size = 46.dp,
        background = palette[kotlin.math.abs(seed.hashCode()) % palette.size],
        letterColor = Color(0xFF1F1F1F),
        fontSize = 22.sp
    )
}
