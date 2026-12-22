package com.talia.app.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.talia.app.ui.components.EmptyState
import com.talia.app.ui.components.SectionHeader
import com.talia.app.ui.components.TaliaFilterChips
import com.talia.app.ui.components.TaliaSearchBar
import com.talia.app.ui.theme.Sizing
import com.talia.app.ui.theme.Spacing
import com.talia.app.ui.theme.taliaColors
import com.talia.app.data.models.CallLogEntry
import com.talia.app.data.models.CallLogGroup
import com.talia.app.data.models.CallType
import com.talia.app.data.models.groupConsecutiveCalls
import com.talia.app.telecom.SimCardInfo
import com.talia.app.telecom.TelecomHelper
import com.talia.app.ui.components.SimSelectionDialog
import com.talia.app.ui.viewmodel.CallFilter

data class FavoriteContact(
    val id: String,
    val name: String,
    val number: String,
    val color: Color,
    val simLabel: String? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallsScreen(
    callLogs: List<CallLogEntry>,
    contacts: List<com.talia.app.data.models.ContactItem> = emptyList(),
    filter: CallFilter,
    onFilterChange: (CallFilter) -> Unit,
    onDeleteCall: (CallLogEntry) -> Unit,
    onClearAll: () -> Unit,
    onClearMissedCalls: () -> Unit = {},
    onMarkMissedSeen: () -> Unit = {},
    onStartSms: (String, String?) -> Unit,
    onOpenContacts: () -> Unit,
    onStartCall: (String, String?) -> Unit,
    onStartCallWithSim: (String, String?, SimCardInfo?) -> Unit = { num, name, _ -> onStartCall(num, name) },
    onWhatsAppCall: (String, String?) -> Unit = { _, _ -> },
    onSimulateIncomingCall: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCallForHistory by remember { mutableStateOf<CallLogEntry?>(null) }
    var expandedLogId by remember { mutableStateOf<Long?>(null) }
    var favoritesCollapsed by remember { mutableStateOf(false) }
    var callNumberTarget by remember { mutableStateOf<String?>(null) }
    var callNameTarget by remember { mutableStateOf<String?>(null) }
    var availableSims by remember { mutableStateOf<List<SimCardInfo>>(emptyList()) }
    var selectedCallIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showPhoneDrawer by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val isSelectionMode = selectedCallIds.isNotEmpty()

    BackHandler(enabled = isSelectionMode) {
        selectedCallIds = emptySet()
    }
    BackHandler(enabled = showPhoneDrawer) {
        showPhoneDrawer = false
    }

    LaunchedEffect(Unit) {
        availableSims = TelecomHelper.getAvailableSimCards(context)
    }

    val simCarrierMap = remember(availableSims) {
        availableSims.associate { it.subscriptionId to it.carrierName }
    }
    val defaultCarrierName = remember(availableSims) {
        availableSims.firstOrNull()?.carrierName
    }

    LaunchedEffect(Unit, callLogs.size) {
        onMarkMissedSeen()
    }

    fun placeCall(number: String, name: String? = null) {
        val clean = number.trim()
        if (clean.isBlank()) return
        if (TelecomHelper.isUssdCode(clean)) {
            val sims = TelecomHelper.getAvailableSimCards(context)
            if (sims.size > 1) {
                availableSims = sims
                callNumberTarget = clean
                callNameTarget = name
                return
            }
            onStartCallWithSim(clean, name, sims.firstOrNull())
            return
        }
        val sims = TelecomHelper.getAvailableSimCards(context)
        if (sims.size > 1 && callNumberTarget == null) {
            availableSims = sims
            callNumberTarget = clean
            callNameTarget = name
            return
        }
        onStartCallWithSim(clean, name, sims.firstOrNull())
    }

    // Favorites = the contacts you starred
    val defaultFavorites = remember(contacts) {
        val palette = listOf(
            Color(0xFFE65100), Color(0xFF2E7D32), Color(0xFF1B5E20),
            Color(0xFF00838F), Color(0xFFC2185B), Color(0xFF512DA8)
        )
        contacts.filter { it.isStarred && it.primaryNumber.isNotBlank() }
            .sortedBy { it.displayName.lowercase() }
            .mapIndexed { i, contact ->
                FavoriteContact("fav_${contact.id}", contact.displayName, contact.primaryNumber, palette[i % palette.size])
            }
    }

    // Contact History Screen (Screenshot 9)
    if (selectedCallForHistory != null) {
        ContactHistoryView(
            contactCall = selectedCallForHistory!!,
            allLogs = callLogs,
            availableSims = availableSims,
            onBack = { selectedCallForHistory = null },
            onCall = { num, name -> placeCall(num, name) },
            onMessage = { num, name -> onStartSms(num, name) },
            onDeleteHistory = { logs -> logs.forEach { onDeleteCall(it) } },
            modifier = modifier
        )
        return
    }

    // Filter call logs
    val filteredLogs = remember(callLogs, filter, searchQuery) {
        val uniqueLogs = callLogs.distinctBy { it.id.takeIf { id -> id != 0L } ?: "${it.number}_${it.date}" }
        val base = when (filter) {
            CallFilter.ALL -> uniqueLogs
            CallFilter.MISSED -> uniqueLogs.filter { it.type == CallType.MISSED || it.type == CallType.REJECTED }
            CallFilter.INCOMING -> uniqueLogs.filter { it.type == CallType.INCOMING }
            CallFilter.OUTGOING -> uniqueLogs.filter { it.type == CallType.OUTGOING }
        }
        if (searchQuery.isBlank()) base
        else {
            val q = searchQuery.trim().lowercase()
            base.filter { it.displayName.lowercase().contains(q) || it.number.contains(q) }
        }
    }

    // Group logs into consecutive 3-hour call bundles, then into Today, Yesterday, Older
    val groupedLogs = remember(filteredLogs) {
        val bundledGroups = groupConsecutiveCalls(filteredLogs, maxWindowMs = 3 * 60 * 60 * 1000L)
        val today = mutableListOf<CallLogGroup>()
        val yesterday = mutableListOf<CallLogGroup>()
        val older = mutableListOf<CallLogGroup>()
        for (group in bundledGroups) {
            when (com.talia.app.data.models.calendarDaysAgo(group.latestEntry.date)) {
                0 -> today.add(group)
                1 -> yesterday.add(group)
                else -> older.add(group)
            }
        }
        listOf(
            "Today" to today,
            "Yesterday" to yesterday,
            "Older" to older
        ).filter { it.second.isNotEmpty() }
    }

    val colors = MaterialTheme.colorScheme

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("calls_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Top bar: contextual selection bar, or the search bar
            if (isSelectionMode) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.screenEdge, vertical = Spacing.sm)
                        .height(Sizing.searchBarHeight),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = colors.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { selectedCallIds = emptySet() },
                                modifier = Modifier.size(Sizing.minTouch)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Cancel selection",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(Sizing.iconMd)
                                )
                            }
                            Text(
                                text = "${selectedCallIds.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val allIds = filteredLogs.map { it.id }.toSet()
                                    selectedCallIds = if (selectedCallIds.size == allIds.size) emptySet() else allIds
                                },
                                modifier = Modifier.size(Sizing.minTouch)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SelectAll,
                                    contentDescription = "Select all",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(Sizing.iconMd)
                                )
                            }
                            IconButton(
                                onClick = { showDeleteConfirmDialog = true },
                                modifier = Modifier.size(Sizing.minTouch)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete selected calls",
                                    tint = colors.error,
                                    modifier = Modifier.size(Sizing.iconMd)
                                )
                            }
                        }
                    }
                }
            } else {
                TaliaSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search calls",
                    leadingIcon = Icons.Filled.Menu,
                    leadingContentDescription = "Open menu",
                    onLeadingClick = { showPhoneDrawer = true },
                    modifier = Modifier.padding(horizontal = Spacing.screenEdge, vertical = Spacing.sm)
                )
            }

            // 2. Filter chips. NOTE: the old labels "Contacts" / "Non-spam" were mapped to the
            //    INCOMING / OUTGOING filters, so they promised something they did not do.
            TaliaFilterChips(
                options = listOf(
                    CallFilter.ALL to "All",
                    CallFilter.MISSED to "Missed",
                    CallFilter.INCOMING to "Incoming",
                    CallFilter.OUTGOING to "Outgoing"
                ),
                selected = filter,
                onSelect = onFilterChange,
                modifier = Modifier.padding(vertical = Spacing.xs)
            )

            Spacer(modifier = Modifier.height(Spacing.sm))

            // Main call log & favourites list
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
                // 3. Favourites
                if (searchQuery.isBlank() && defaultFavorites.isNotEmpty()) {
                    item(key = "favorites_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = Spacing.lg + Spacing.xs, end = Spacing.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .height(Sizing.minTouch)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { favoritesCollapsed = !favoritesCollapsed }
                            ) {
                                Text(
                                    text = "Favorites",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(Spacing.xs))
                                Icon(
                                    imageVector = if (favoritesCollapsed) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                                    contentDescription = if (favoritesCollapsed) "Expand favorites" else "Collapse favorites",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(Sizing.iconSm)
                                )
                            }

                            TextButton(onClick = onOpenContacts) {
                                Text(
                                    text = "View contacts",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.primary
                                )
                            }
                        }
                    }

                    if (!favoritesCollapsed) {
                        item(key = "favorites_row") {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = Spacing.screenEdge, vertical = Spacing.xs),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.lg)
                            ) {
                                items(defaultFavorites, key = { it.id }) { fav ->
                                    FavoriteContactItem(
                                        favorite = fav,
                                        onClick = { placeCall(fav.number, fav.name) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(Spacing.md))
                        }
                    }
                }

                // 4. Recents grouped by day, with sticky day headers
                if (groupedLogs.isEmpty()) {
                    item(key = "empty_recents") {
                        val isSearching = searchQuery.isNotBlank()
                        EmptyState(
                            icon = if (isSearching) Icons.Filled.Search else Icons.Filled.History,
                            title = if (isSearching) "No results for \"${searchQuery.trim()}\"" else "No calls to show",
                            subtitle = when {
                                isSearching -> "Check the spelling or try a different number."
                                filter != CallFilter.ALL -> "Try the All filter to see every call."
                                else -> "Calls you make and receive will appear here."
                            }
                        )
                    }
                } else {
                    groupedLogs.forEach { (sectionTitle, groups) ->
                        stickyHeader(key = "header_$sectionTitle") {
                            SectionHeader(title = sectionTitle)
                        }

                        itemsIndexed(
                            items = groups,
                            key = { _, group -> "call_grp_${group.latestEntry.id}_${group.latestEntry.number}" }
                        ) { index, group ->
                            val entry = group.latestEntry
                            val isExpanded = remember(expandedLogId, entry.id) { expandedLogId == entry.id }
                            val isSelected = remember(selectedCallIds, entry.id) { entry.id in selectedCallIds }

                            // Grouped-card look: big radius on the first/last card, small in between.
                            val outer = 24.dp
                            val inner = Spacing.xs
                            val cardShape = RoundedCornerShape(
                                topStart = if (index == 0) outer else inner,
                                topEnd = if (index == 0) outer else inner,
                                bottomStart = if (index == groups.lastIndex) outer else inner,
                                bottomEnd = if (index == groups.lastIndex) outer else inner
                            )
                            RecentsCallCard(
                                shape = cardShape,
                                entry = entry,
                                callCount = group.count,
                                isExpanded = isExpanded,
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                availableSims = availableSims,
                                simCarrierMap = simCarrierMap,
                                defaultCarrierName = defaultCarrierName,
                                onClick = {
                                    if (isSelectionMode) {
                                        selectedCallIds = if (isSelected) {
                                            selectedCallIds - entry.id
                                        } else {
                                            selectedCallIds + entry.id
                                        }
                                    } else {
                                        expandedLogId = if (isExpanded) null else entry.id
                                    }
                                },
                                onLongClick = {
                                    selectedCallIds = if (isSelected) {
                                        selectedCallIds - entry.id
                                    } else {
                                        selectedCallIds + entry.id
                                    }
                                },
                                onCallClick = { placeCall(entry.number, entry.displayName) },
                                onMessageClick = { onStartSms(entry.number, entry.displayName) },
                                onWhatsAppClick = { onWhatsAppCall(entry.number, entry.displayName) },
                                onHistoryClick = { selectedCallForHistory = entry },
                                onDeleteClick = {
                                    group.entries.forEach { onDeleteCall(it) }
                                }
                            )
                            Spacer(modifier = Modifier.height(Spacing.listGap))
                        }
                    }
                }
            }
        }

        // Phone drawer: Contacts, Settings, Clear call history, Help & feedback
        if (showPhoneDrawer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim.copy(alpha = 0.55f))
                    .clickable { showPhoneDrawer = false }
            )
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(300.dp)
                    .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp))
                    .background(colors.surfaceContainerLow)
                    .padding(horizontal = Spacing.md, vertical = Spacing.xl)
                    .testTag("phone_drawer")
            ) {
                Text(
                    text = "Phone",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = Spacing.lg, top = Spacing.md, bottom = Spacing.xl)
                )
                PhoneDrawerItem(Icons.Filled.Person, "Contacts") {
                    showPhoneDrawer = false
                    onOpenContacts()
                }
                PhoneDrawerItem(Icons.Filled.Settings, "Settings") {
                    showPhoneDrawer = false
                    onOpenSettings()
                }
                PhoneDrawerItem(Icons.Filled.History, "Clear call history") {
                    showPhoneDrawer = false
                    showClearHistoryDialog = true
                }
                PhoneDrawerItem(Icons.Filled.Help, "Help & feedback") {
                    showPhoneDrawer = false
                    try {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://support.google.com/phoneapp")
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Clear call history") },
            text = { Text("This will delete your entire call history.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearHistoryDialog = false
                    onClearAll()
                }) { Text("Clear", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) { Text("Cancel") }
            },
            containerColor = colors.surfaceContainerHigh
        )
    }

    // Delete multiple selected calls confirmation
    if (showDeleteConfirmDialog && selectedCallIds.isNotEmpty()) {
        val count = selectedCallIds.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("Delete call history") },
            text = { Text("Delete $count selected ${if (count > 1) "calls" else "call"} from call history?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = callLogs.filter { it.id in selectedCallIds }
                        toDelete.forEach { onDeleteCall(it) }
                        selectedCallIds = emptySet()
                        showDeleteConfirmDialog = false
                    }
                ) { Text("Delete", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) { Text("Cancel") }
            },
            containerColor = colors.surfaceContainerHigh
        )
    }

    // Dual-SIM Selector
    callNumberTarget?.let { num ->
        SimSelectionDialog(
            phoneNumber = num,
            simCards = availableSims,
            onSimSelected = { sim ->
                callNumberTarget = null
                onStartCallWithSim(num, callNameTarget, sim)
            },
            onDismiss = { callNumberTarget = null }
        )
    }
}

/**
 * Favorite Contact Avatar with bottom-right phone badge (Screenshot 3)
 */
@Composable
private fun FavoriteContactItem(
    favorite: FavoriteContact,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(72.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.xs)
    ) {
        Box(
            modifier = Modifier.size(Sizing.avatarLg),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.size(Sizing.avatarLg),
                shape = CircleShape,
                color = favorite.color
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = favorite.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White // content on a coloured avatar, intentionally constant
                    )
                }
            }

            // Small "call" badge at bottom-right
            Surface(
                modifier = Modifier
                    .size(22.dp)
                    .align(Alignment.BottomEnd),
                shape = CircleShape,
                color = colors.surfaceContainerHighest
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(Spacing.xs + 2.dp))

        Text(
            text = favorite.name,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Recents call row (Phase 1 redesign).
 *
 * - One primary trailing action (Call). WhatsApp, Message, History and Delete live in the
 *   inline expansion, so every row is calm and scannable.
 * - Every colour / text style / shape comes from the theme (no hard-coded values).
 * - Missed calls are flagged by the name + icon colour, not by an extra coloured line.
 * - SIM chip only appears when the phone really has more than one SIM.
 * - All tap targets are >= 48dp and have content descriptions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentsCallCard(
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    entry: CallLogEntry,
    callCount: Int = 1,
    isExpanded: Boolean,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    availableSims: List<SimCardInfo>,
    simCarrierMap: Map<Int, String> = emptyMap(),
    defaultCarrierName: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCallClick: () -> Unit,
    onMessageClick: () -> Unit,
    onWhatsAppClick: () -> Unit = {},
    onHistoryClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val avatarColor = remember(entry.displayName) {
        com.talia.app.ui.components.CallUi.avatarColor(entry.displayName)
    }

    val titleText = remember(entry.displayName, callCount) {
        if (callCount > 1) "${entry.displayName} ($callCount)" else entry.displayName
    }

    val isMissed = entry.type == CallType.MISSED || entry.type == CallType.REJECTED
    val missedColor = MaterialTheme.taliaColors.missed

    // Only show the SIM when it helps the user tell SIMs apart.
    val hasMultipleSims = availableSims.size > 1 || simCarrierMap.size > 1
    val simName = remember(entry.simSlot, entry.simName, simCarrierMap, defaultCarrierName, hasMultipleSims) {
        if (!hasMultipleSims) null
        else entry.simName?.takeIf { it.isNotBlank() }
            ?: simCarrierMap[entry.simSlot]
            ?: defaultCarrierName
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screenEdge)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("call_item_${entry.id}"),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) colors.secondaryContainer else colors.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelectionMode) {
                        Icon(
                            imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                            contentDescription = if (isSelected) "Selected" else "Not selected",
                            tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.size(Sizing.iconMd)
                        )
                    }

                    com.talia.app.ui.components.PhotoAvatar(
                        name = entry.displayName,
                        size = Sizing.avatarMd,
                        background = avatarColor,
                        letterColor = Color(0xFFFFF8F5),
                        fontSize = MaterialTheme.typography.titleLarge.fontSize
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isMissed) missedColor else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                        ) {
                            Icon(
                                imageVector = when (entry.type) {
                                    CallType.OUTGOING -> Icons.Filled.CallMade
                                    CallType.MISSED, CallType.REJECTED -> Icons.Filled.CallMissed
                                    else -> Icons.Filled.CallReceived
                                },
                                contentDescription = when (entry.type) {
                                    CallType.OUTGOING -> "Outgoing call"
                                    CallType.MISSED -> "Missed call"
                                    CallType.REJECTED -> "Rejected call"
                                    else -> "Incoming call"
                                },
                                tint = if (isMissed) missedColor else colors.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Mobile • ${entry.formattedTimeOfDay}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (simName != null) {
                                com.talia.app.ui.components.SimChip(label = simName)
                            }
                        }
                    }
                }

                // The one primary action.
                IconButton(
                    onClick = onCallClick,
                    modifier = Modifier.size(Sizing.minTouch)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Call,
                        contentDescription = "Call ${entry.displayName}",
                        tint = colors.primary,
                        modifier = Modifier.size(Sizing.iconMd)
                    )
                }
            }

            // Inline expansion: secondary actions
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm, end = Spacing.md, bottom = Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    Text(
                        text = entry.formattedTimeOfDay,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                    Text(
                        text = "See more in History",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 2.dp, bottom = Spacing.sm)
                    )

                    CallActionRow(
                        icon = Icons.Filled.Phone,
                        label = "WhatsApp call",
                        iconTint = MaterialTheme.taliaColors.whatsapp,
                        onClick = onWhatsAppClick
                    )
                    CallActionRow(
                        icon = Icons.Filled.Message,
                        label = "Message",
                        onClick = onMessageClick
                    )
                    CallActionRow(
                        icon = Icons.Filled.History,
                        label = "History",
                        onClick = onHistoryClick
                    )
                    CallActionRow(
                        icon = Icons.Filled.Delete,
                        label = "Delete from history",
                        iconTint = colors.error,
                        labelColor = colors.error,
                        container = colors.errorContainer.copy(alpha = 0.35f),
                        onClick = onDeleteClick
                    )
                }
            }
        }
    }
}

/** A full-width, 48dp-high secondary action inside an expanded call row. */
@Composable
private fun CallActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(Sizing.minTouch),
        shape = MaterialTheme.shapes.small,
        color = container
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null, // the label next to it describes the action
                tint = iconTint,
                modifier = Modifier.size(Sizing.iconSm)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = labelColor
            )
        }
    }
}

/**
 * Contact History Screen (Screenshot 9)
 */
@Composable
fun ContactHistoryView(
    contactCall: CallLogEntry,
    allLogs: List<CallLogEntry>,
    availableSims: List<SimCardInfo>,
    onBack: () -> Unit,
    onCall: (String, String?) -> Unit,
    onMessage: (String, String?) -> Unit,
    onDeleteHistory: (List<CallLogEntry>) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val historyContext = LocalContext.current
    var showHistoryMenu by remember { mutableStateOf(false) }

    val contactLogs = remember(contactCall, allLogs) {
        val cleanTarget = contactCall.number.filter { it.isDigit() }
        allLogs.filter { log ->
            val clean = log.number.filter { it.isDigit() }
            clean == cleanTarget || (clean.length >= 7 && cleanTarget.endsWith(clean.takeLast(7)))
        }.sortedByDescending { it.date }
    }

    val groupedContactLogs = remember(contactLogs) {
        val today = mutableListOf<CallLogEntry>()
        val older = mutableListOf<CallLogEntry>()
        val now = System.currentTimeMillis()
        val oneDayMs = 24 * 60 * 60 * 1000L

        for (log in contactLogs) {
            if (com.talia.app.data.models.calendarDaysAgo(log.date) == 0) {
                today.add(log)
            } else {
                older.add(log)
            }
        }
        listOf(
            "Today" to today,
            "Older" to older
        ).filter { it.second.isNotEmpty() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("contact_history_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top App Bar (Screenshot 9)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    com.talia.app.ui.components.PhotoAvatar(
                        name = contactCall.displayName,
                        size = 52.dp,
                        background = com.talia.app.ui.components.CallUi.avatarColor(contactCall.displayName),
                        letterColor = Color(0xFFFFF8F5),
                        fontSize = 26.sp
                    )

                    Column {
                        Text(
                            text = contactCall.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Mobile \u2022 ${contactCall.number}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box {
                    IconButton(onClick = { showHistoryMenu = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = showHistoryMenu,
                        onDismissRequest = { showHistoryMenu = false },
                        shape = RoundedCornerShape(24.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy number", style = MaterialTheme.typography.bodyLarge) },
                            onClick = {
                                showHistoryMenu = false
                                try {
                                    val cm = historyContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Phone number", contactCall.number))
                                    android.widget.Toast.makeText(historyContext, "Number copied", android.widget.Toast.LENGTH_SHORT).show()
                                } catch (_: Exception) {}
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Edit number before call", style = MaterialTheme.typography.bodyLarge) },
                            onClick = {
                                showHistoryMenu = false
                                try {
                                    historyContext.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_DIAL,
                                            android.net.Uri.parse("tel:" + android.net.Uri.encode(contactCall.number))
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Exception) {}
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete history", style = MaterialTheme.typography.bodyLarge) },
                            onClick = {
                                showHistoryMenu = false
                                onDeleteHistory(contactLogs)
                                onBack()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Grouped History Call Items (Screenshot 9)
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 110.dp)
            ) {
                groupedContactLogs.forEach { (section, logs) ->
                    item(key = "hist_sec_$section") {
                        Text(
                            text = section,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 10.dp)
                        )
                    }

                    itemsIndexed(logs, key = { _, it -> "hist_log_${it.id}_${it.date}" }) { logIndex, log ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(
                                topStart = if (logIndex == 0) 24.dp else 4.dp,
                                topEnd = if (logIndex == 0) 24.dp else 4.dp,
                                bottomStart = if (logIndex == logs.lastIndex) 24.dp else 4.dp,
                                bottomEnd = if (logIndex == logs.lastIndex) 24.dp else 4.dp
                            ),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = when (log.type) {
                                            CallType.OUTGOING -> Icons.Filled.CallMade
                                            CallType.MISSED, CallType.REJECTED -> Icons.Filled.CallMissed
                                            else -> Icons.Filled.CallReceived
                                        },
                                        contentDescription = null,
                                        tint = if (log.type == CallType.MISSED || log.type == CallType.REJECTED) MaterialTheme.taliaColors.missed else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )

                                    Column {
                                        Text(
                                            text = when (log.type) {
                                                CallType.OUTGOING -> "Outgoing call"
                                                CallType.MISSED, CallType.REJECTED -> "Missed call"
                                                else -> "Incoming call"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = log.formattedTimeOfDay,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            val simName = remember(log.simSlot, log.simName, availableSims) {
                                                log.simName?.takeIf { it.isNotBlank() }
                                                    ?: availableSims.find { it.subscriptionId == log.simSlot }?.carrierName
                                                    ?: if (availableSims.size <= 1) availableSims.firstOrNull()?.carrierName else null
                                            }
                                            if (simName != null) {
                                                com.talia.app.ui.components.SimChip(
                                                    label = simName,
                                                    modifier = Modifier.padding(start = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Text(
                                    text = log.outcomeLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Bar in Contact History Screen (Screenshot 9)
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Call Pill Button (Green)
                Surface(
                    modifier = Modifier
                        .width(130.dp)
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable { onCall(contactCall.number, contactCall.displayName) },
                    shape = RoundedCornerShape(26.dp),
                    color = Color(0xFF5BB974)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Call,
                            contentDescription = "Call",
                            tint = Color(0xFF10281A),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Message Pill Button
                Surface(
                    modifier = Modifier
                        .width(130.dp)
                        .height(52.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable { onMessage(contactCall.number, contactCall.displayName) },
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Message,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Message",
                            fontWeight = FontWeight.Medium,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun PhoneDrawerItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null, // the label describes the action
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Sizing.iconMd)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
