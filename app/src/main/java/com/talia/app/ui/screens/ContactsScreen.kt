package com.talia.app.ui.screens

import android.content.Intent
import android.provider.ContactsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.talia.app.data.models.ContactItem
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import com.talia.app.ui.components.PhotoAvatar
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import com.talia.app.telecom.SimCardInfo
import com.talia.app.telecom.TelecomHelper
import com.talia.app.ui.components.ContactAvatar
import com.talia.app.ui.components.SimSelectionDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import com.talia.app.ui.components.EmptyState
import com.talia.app.ui.components.SectionHeader
import com.talia.app.ui.components.TaliaSearchBar
import com.talia.app.ui.theme.Sizing
import com.talia.app.ui.theme.Spacing
import com.talia.app.ui.theme.taliaColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    contacts: List<ContactItem>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onStartSms: (String, String?) -> Unit,
    onStartCall: (String, String?) -> Unit,
    onWhatsAppCall: (String, String?) -> Unit = { _, _ -> },
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var selectedContact by remember { mutableStateOf<ContactItem?>(null) }
    var callNumberTarget by remember { mutableStateOf<String?>(null) }
    var availableSims by remember { mutableStateOf<List<SimCardInfo>>(emptyList()) }

    fun placeCall(number: String, name: String? = null) {
        val clean = number.trim()
        if (TelecomHelper.isUssdCode(clean)) {
            TelecomHelper.makeCall(context, clean)
            return
        }
        onStartCall(number, name)
    }

    val filteredContacts = remember(contacts, searchQuery) {
        val uniqueContacts = contacts.distinctBy { it.id.takeIf { id -> id != 0L } ?: it.primaryNumber }
        if (searchQuery.isBlank()) uniqueContacts
        else {
            val q = searchQuery.trim().lowercase()
            uniqueContacts.filter {
                it.displayName.lowercase().contains(q) ||
                        it.primaryNumber.contains(q) ||
                        it.allNumbers.any { num -> num.contains(q) }
            }
        }
    }

    // Favorites = starred contacts in the phone's contacts, "Your info" = the owner profile
    val starredIds by produceState(initialValue = emptySet<Long>(), contacts) {
        value = withContext(Dispatchers.IO) {
            val ids = HashSet<Long>()
            try {
                context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts._ID),
                    "${ContactsContract.Contacts.STARRED}=1",
                    null,
                    null
                )?.use { c -> while (c.moveToNext()) ids.add(c.getLong(0)) }
            } catch (_: Exception) {}
            ids
        }
    }
    val profileInfo by produceState<Pair<String, String?>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.query(
                    ContactsContract.Profile.CONTENT_URI,
                    arrayOf(ContactsContract.Profile.DISPLAY_NAME, ContactsContract.Profile.PHOTO_THUMBNAIL_URI),
                    null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        if (name.isNullOrBlank()) null else name to c.getString(1)
                    } else null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    val favorites = remember(filteredContacts, starredIds) {
        filteredContacts.filter { it.id in starredIds }.sortedBy { it.displayName.lowercase() }
    }
    val letterGroups = remember(filteredContacts, starredIds) {
        filteredContacts.filter { it.id !in starredIds }
            .sortedBy { it.displayName.lowercase() }
            .groupBy { c ->
                val first = c.displayName.trim().firstOrNull()
                if (first != null && first.isLetter()) first.uppercaseChar().toString() else "..."
            }
            .toSortedMap(compareBy<String> { if (it == "...") "" else it })
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("contacts_screen")) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Search bar with profile avatar (shared component)
            TaliaSearchBar(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = "Search contacts",
                inputTestTag = "search_contacts_input",
                modifier = Modifier.padding(horizontal = Spacing.screenEdge, vertical = Spacing.sm),
                trailing = {
                    if (searchQuery.isEmpty()) {
                        PhotoAvatar(
                            name = profileInfo?.first ?: "Me",
                            size = Sizing.avatarSm,
                            background = MaterialTheme.colorScheme.surfaceContainerHighest,
                            photoUri = profileInfo?.second,
                            letterColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .padding(end = Spacing.xs)
                                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
            )

            if (filteredContacts.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Person,
                    title = if (searchQuery.isBlank()) "No contacts yet" else "No matching contacts",
                    subtitle = if (searchQuery.isBlank()) "Tap + to add your first contact." else "Check the spelling or try a number.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // "Your info" card
                    val me = profileInfo
                    if (me != null && searchQuery.isBlank()) {
                        item(key = "your_info_card") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .padding(horizontal = 18.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                PhotoAvatar(
                                    name = me.first,
                                    size = 48.dp,
                                    background = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    photoUri = me.second,
                                    letterColor = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 22.sp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Your info", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(me.first, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }

                    if (favorites.isNotEmpty()) {
                        item(key = "favorites_header") {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text("Favorites", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        itemsIndexed(favorites, key = { _, c -> "fav_${c.id}_${c.primaryNumber}" }) { index, contact ->
                            GoogleContactRow(
                                contact = contact,
                                first = index == 0,
                                last = index == favorites.lastIndex,
                                onClick = { selectedContact = contact }
                            )
                        }
                    }

                    letterGroups.forEach { (letter, list) ->
                        stickyHeader(key = "header_$letter") {
                            SectionHeader(title = letter, horizontalPadding = Spacing.md)
                        }
                        itemsIndexed(list, key = { _, c -> "c_${letter}_${c.id}_${c.primaryNumber}" }) { index, contact ->
                            GoogleContactRow(
                                contact = contact,
                                first = index == 0,
                                last = index == list.lastIndex,
                                onClick = { selectedContact = contact }
                            )
                        }
                    }
                }
            }
        }

        // Add Contact FAB
        FloatingActionButton(
            onClick = {
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    type = ContactsContract.Contacts.CONTENT_TYPE
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {}
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(Spacing.xl)
                .testTag("add_contact_fab"),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "Add new contact",
                modifier = Modifier.size(30.dp)
            )
        }
    }

    // Contact detail page (Google Contacts): big avatar, name, quick actions, numbers
    selectedContact?.let { contact ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { selectedContact = null },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            androidx.activity.compose.BackHandler { selectedContact = null }
            val palette = listOf(
                Color(0xFF8A1A16), Color(0xFF00522C), Color(0xFF753403),
                Color(0xFF8E0C63), Color(0xFF5B2DA8), Color(0xFF004E5D)
            )
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.TopCenter
            ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .testTag("contact_detail_page")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selectedContact = null }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        try {
                            val editUri = ContactsContract.Contacts.getLookupUri(contact.id, contact.lookupKey)
                            context.startActivity(
                                Intent(Intent.ACTION_EDIT).apply {
                                    setDataAndType(editUri, ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        } catch (_: Exception) {}
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit contact",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PhotoAvatar(
                        name = contact.displayName,
                        size = 190.dp,
                        background = palette[kotlin.math.abs(contact.displayName.hashCode()) % palette.size],
                        letterColor = Color(0xFFFFF8F5),
                        fontSize = 96.sp,
                        photoUri = contact.photoUri
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Text(
                        text = contact.displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Quick actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailActionButton(Icons.Filled.Call, "Call", Modifier.weight(1f)) {
                        placeCall(contact.primaryNumber, contact.displayName)
                        selectedContact = null
                    }
                    DetailActionButton(Icons.Filled.Message, "Message", Modifier.weight(1f)) {
                        onStartSms(contact.primaryNumber, contact.displayName)
                        selectedContact = null
                    }
                    DetailActionButton(Icons.Filled.Phone, "WhatsApp", Modifier.weight(1f)) {
                        onWhatsAppCall(contact.primaryNumber, contact.displayName)
                        selectedContact = null
                    }
                    DetailActionButton(Icons.Outlined.Share, "Share", Modifier.weight(1f)) {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${contact.displayName}: ${contact.primaryNumber}")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Contact"))
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Numbers card
                val numbers = if (contact.allNumbers.size > 1) contact.allNumbers.distinct() else listOf(contact.primaryNumber)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    numbers.forEachIndexed { index, num ->
                        val shape = RoundedCornerShape(
                            topStart = if (index == 0) 28.dp else 4.dp,
                            topEnd = if (index == 0) 28.dp else 4.dp,
                            bottomStart = if (index == numbers.lastIndex) 28.dp else 4.dp,
                            bottomEnd = if (index == numbers.lastIndex) 28.dp else 4.dp
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable {
                                    placeCall(num, contact.displayName)
                                    selectedContact = null
                                }
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = num, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = if (index == 0) "Mobile \u2022 Default" else "Mobile",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.Message,
                                contentDescription = "Message $num",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clickable {
                                        onStartSms(num, contact.displayName)
                                        selectedContact = null
                                    }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Contact settings
                Text(
                    text = "Contact settings",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 26.dp, top = 8.dp, bottom = 10.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    DetailSettingRow(Icons.Outlined.ContentCopy, "Copy number", first = true, last = false) {
                        clipboardManager.setText(AnnotatedString(contact.primaryNumber))
                        android.widget.Toast.makeText(context, "Number copied", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    DetailSettingRow(Icons.Outlined.Share, "Share contact", first = false, last = true) {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${contact.displayName}: ${contact.primaryNumber}")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Contact"))
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
            }
        }

        callNumberTarget?.let { num ->
            SimSelectionDialog(
                phoneNumber = num,
                simCards = availableSims,
                onSimSelected = { sim ->
                    callNumberTarget = null
                    placeCall(num, selectedContact?.displayName)
                    TelecomHelper.makeCallWithSim(context, num, sim.phoneAccountHandle)
                },
                onDismiss = { callNumberTarget = null }
            )
        }
    }
}

@Composable
fun ContactItemRow(
    contact: ContactItem,
    onClick: () -> Unit,
    onCallClick: () -> Unit,
    onSmsClick: () -> Unit,
    onWhatsAppClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("contact_item_${contact.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ContactAvatar(nameOrNumber = contact.displayName, size = 44.dp)

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = contact.primaryNumber,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 8.dp)
            ) {
                // WhatsApp call filled green button
                Surface(
                    onClick = onWhatsAppClick,
                    modifier = Modifier.size(36.dp),
                    shape = CircleShape,
                    color = MaterialTheme.taliaColors.whatsapp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Phone,
                            contentDescription = "WhatsApp Call",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Normal call plain white icon
                IconButton(
                    onClick = onCallClick,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Call",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // SMS Message icon
                IconButton(
                    onClick = onSmsClick,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Message,
                        contentDescription = "Message",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}


/** One joined card row of the Google Contacts list: round avatar (photo when available) + name. */
@Composable
private fun GoogleContactRow(
    contact: ContactItem,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(
        topStart = if (first) 28.dp else 4.dp,
        topEnd = if (first) 28.dp else 4.dp,
        bottomStart = if (last) 28.dp else 4.dp,
        bottomEnd = if (last) 28.dp else 4.dp
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("contact_row_${contact.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        val palette = listOf(
            Color(0xFF8A1A16), Color(0xFF00522C), Color(0xFF753403),
            Color(0xFF8E0C63), Color(0xFF5B2DA8), Color(0xFF004E5D)
        )
        PhotoAvatar(
            name = contact.displayName,
            size = 46.dp,
            background = palette[kotlin.math.abs(contact.displayName.hashCode()) % palette.size],
            letterColor = Color(0xFFFFF8F5),
            fontSize = 24.sp,
            photoUri = contact.photoUri
        )
        Text(
            text = contact.displayName,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}


@Composable
private fun DetailActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(26.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun DetailSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(
        topStart = if (first) 28.dp else 4.dp,
        topEnd = if (first) 28.dp else 4.dp,
        bottomStart = if (last) 28.dp else 4.dp,
        bottomEnd = if (last) 28.dp else 4.dp
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
