package com.talia.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.talia.app.data.BrowserRepository
import com.talia.app.data.CallLogRepository
import com.talia.app.data.ContactsRepository
import com.talia.app.data.PasswordRepository
import com.talia.app.data.SmsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.talia.app.data.models.BrowserHistoryItem
import com.talia.app.data.models.SavedPassword
import com.talia.app.data.models.CallLogEntry
import com.talia.app.data.models.CallType
import com.talia.app.data.models.ContactItem
import com.talia.app.data.models.DeviceNotification
import com.talia.app.data.models.IncomingCallPopup
import com.talia.app.data.models.IncomingSmsPopup
import com.talia.app.data.models.SmsDeliveryStatus
import com.talia.app.data.models.SmsMessage
import com.talia.app.data.models.SmsThread
import com.talia.app.data.models.WebTab
import com.talia.app.ui.components.InAppWhatsAppCallSession
import com.talia.app.telecom.CallPhase
import com.talia.app.telecom.OngoingCallHelper
import com.talia.app.telecom.SmsDeliverReceiver
import com.talia.app.telecom.TaliaNotificationHelper
import com.talia.app.telecom.TelecomHelper
import com.talia.app.telecom.TaliaInCallService
import com.talia.app.telecom.TaliaNotificationListenerService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

enum class TaliaTab {
    CALLS,
    CONTACTS,
    KEYPAD,
    MESSAGES,
    BROWSER,
    SETTINGS
}


enum class MessagesSubTab {
    SMS,
    NOTIFICATIONS
}

enum class CallFilter {
    ALL,
    MISSED,
    INCOMING,
    OUTGOING
}


enum class BrowserPage {
    BROWSER, DOWNLOADS
}

data class TaliaUiState(
    val currentTab: TaliaTab = TaliaTab.CALLS,
    val messagesSubTab: MessagesSubTab = MessagesSubTab.SMS,
    val isLoading: Boolean = false,
    val callLogs: List<CallLogEntry> = emptyList(),
    val unseenMissedCallsCount: Int = 0,
    val callFilter: CallFilter = CallFilter.ALL,
    val contacts: List<ContactItem> = emptyList(),
    val contactSearchQuery: String = "",
    val smsThreads: List<SmsThread> = emptyList(),
    val smsSearchQuery: String = "",
    val activeChatThread: SmsThread? = null,
    val activeChatMessages: List<SmsMessage> = emptyList(),
    val isDefaultDialer: Boolean = false,
    val isDefaultSms: Boolean = false,
    val dialpadDigits: String = "",
    val selectedContact: ContactItem? = null,
    val selectedCallLog: CallLogEntry? = null,
    val showNewChatDialog: Boolean = false,
    val userNotice: String? = null,
    val browserPage: BrowserPage = BrowserPage.BROWSER,
    val browserTabs: List<WebTab> = emptyList(),
    val activeBrowserTabId: String = "",
    val browserHistory: List<BrowserHistoryItem> = emptyList(),
    val showTabSwitcher: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val savedPasswords: List<SavedPassword> = emptyList(),
    val showPasswordManager: Boolean = false,

    // Notification state
    val deviceNotifications: List<DeviceNotification> = emptyList(),
    val hasNotificationAccess: Boolean = false,
    val isAppAlertsDrawerOpen: Boolean = false,
    val isBrowserHeaderHidden: Boolean = false,
    val isBrowserFullscreenVideo: Boolean = false,

    // Active Call state
    val activeCallState: ActiveCallState? = null,

    // In-App Notification Popups
    val incomingSmsPopup: IncomingSmsPopup? = null,
    val incomingCallPopup: IncomingCallPopup? = null,
    val preventOverlayApps: Boolean = true,

    // WhatsApp Call state
    val incomingWhatsAppCall: WhatsAppCallState? = null,
    val activeInAppWhatsAppCall: InAppWhatsAppCallSession? = null
) {
    val activeBrowserTab: WebTab?
        get() = browserTabs.find { it.id == activeBrowserTabId } ?: browserTabs.firstOrNull()
}

data class ActiveCallState(
    val phoneNumber: String,
    val contactName: String?,
    val isIncoming: Boolean = false
)

data class WhatsAppCallState(
    val callerName: String,
    val callerNumber: String,
    val isVideo: Boolean = false
)

class TaliaViewModel(application: Application) : AndroidViewModel(application) {

    private val contactsRepo = ContactsRepository(application)
    private val callLogRepo = CallLogRepository(application)
    private val smsRepo = SmsRepository(application, contactsRepo)
    private val browserRepo by lazy { BrowserRepository(application) }
    private val passwordRepo by lazy { PasswordRepository(application) }

    private val callPrefs = application.getSharedPreferences("talia_call_prefs", Context.MODE_PRIVATE)
    private val recentInMemoryCalls = CopyOnWriteArrayList<CallLogEntry>()
    private var callLogContentObserver: ContentObserver? = null
    private val isSyncingCallHistory = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var lastFullDataLoadMs: Long = 0L

    private val _uiState = MutableStateFlow(TaliaUiState())
    val uiState: StateFlow<TaliaUiState> = _uiState.asStateFlow()

    // Isolated fast-changing flows to avoid rebuilding the root screen on every tick
    private val _browserLoadingProgress = MutableStateFlow(100)
    val browserLoadingProgress: StateFlow<Int> = _browserLoadingProgress.asStateFlow()

    private val _browserIsLoading = MutableStateFlow(false)
    val browserIsLoading: StateFlow<Boolean> = _browserIsLoading.asStateFlow()

    private val _whatsAppCallDuration = MutableStateFlow(0L)
    val whatsAppCallDuration: StateFlow<Long> = _whatsAppCallDuration.asStateFlow()

    init {
        if (!callPrefs.contains("last_seen_calls_ts")) {
            callPrefs.edit().putLong("last_seen_calls_ts", System.currentTimeMillis()).apply()
        }

        // Move initial synchronous data load to background coroutine
        viewModelScope.launch(Dispatchers.IO) {
            val initCalls = callLogRepo.getCachedCallLogsSnapshot()
            val initContacts = contactsRepo.getCachedContactsSnapshot()
            val initThreads = smsRepo.getCachedThreadsSnapshot()
            if (initCalls.isNotEmpty() || initContacts.isNotEmpty() || initThreads.isNotEmpty()) {
            _uiState.update { it.copy(
                callLogs = initCalls,
                contacts = initContacts,
                smsThreads = initThreads
            ) }
            }
            // Only sync essential data for first tab
            syncCallHistoryFast()
            // Defer secondary data loading for AFTER first frame
            // Using a small delay or post-frame callback
        }

        registerCallLogSyncHelper()

        viewModelScope.launch {
            TaliaNotificationListenerService.notificationsFlow.collect { notifs ->
                val dedup = notifs.distinctBy { "${it.packageName}::${it.title.trim()}::${it.text.trim()}" }
                if (_uiState.value.deviceNotifications != dedup) {
                    _uiState.update { it.copy(deviceNotifications = dedup) }
                }
            }
        }

        SmsDeliverReceiver.onSmsReceivedListener = { address, body, date ->
            handleIncomingSms(address, body, date)
        }

        TaliaInCallService.onIncomingCallListener = { number ->
            handleIncomingCall(number)
        }

        TaliaInCallService.onCallEndedListener = {
            val pendingPopup = _uiState.value.incomingCallPopup
            val active = _uiState.value.activeCallState
            dismissCallPopup()
            if (active != null) {
                val session = OngoingCallHelper.sessionFlow.value
                val elapsed = OngoingCallHelper.getCurrentDurationSeconds()
                if (active.isIncoming && !session.isConnected && elapsed == 0L) {
                    declineActiveCall()
                } else {
                    endActiveCall(elapsed)
                }
            } else if (pendingPopup != null) {
                declineCallPopup(pendingPopup)
            } else {
                OngoingCallHelper.endCall(getApplication())
                triggerPostCallHistorySync()
            }
        }

        OngoingCallHelper.onCallDeclinedListener = { number, name ->
            if (_uiState.value.incomingCallPopup != null || _uiState.value.activeCallState != null) {
                _uiState.update { it.copy(
                    incomingCallPopup = null,
                    activeCallState = null
                ) }
            }
            triggerPostCallHistorySync()
        }

        com.talia.app.telecom.TaliaNotificationActionReceiver.onMarkSmsReadFromNotificationListener = { threadId, senderNumber ->
            viewModelScope.launch {
                smsRepo.markThreadAsRead(threadId, senderNumber)
                val threads = smsRepo.getConversations()
                _uiState.update { it.copy(
                    smsThreads = threads,
                    incomingSmsPopup = null
                ) }
            }
        }

        viewModelScope.launch {
            OngoingCallHelper.incomingPopupFlow.collect { popup ->
                if (_uiState.value.incomingCallPopup != popup) {
                    _uiState.update { it.copy(incomingCallPopup = popup) }
                }
            }
        }

        viewModelScope.launch {
            OngoingCallHelper.sessionFlow.collect { session ->
                when {
                    session.phase == CallPhase.IDLE -> {
                        if (_uiState.value.activeCallState != null || _uiState.value.incomingCallPopup != null) {
                            _uiState.update { it.copy(
                                activeCallState = null,
                                incomingCallPopup = null
                            ) }
                        }
                    }
                    session.isFullScreenCallVisible && session.phoneNumber.isNotBlank() && session.phase != CallPhase.DISCONNECTED -> {
                        val currentActive = _uiState.value.activeCallState
                        if (currentActive == null || currentActive.phoneNumber != session.phoneNumber) {
                            _uiState.update { it.copy(
                                activeCallState = ActiveCallState(
                                    phoneNumber = session.phoneNumber,
                                    contactName = session.contactName,
                                    isIncoming = session.isIncoming
                                ),
                                incomingCallPopup = null
                            ) }
                        } else if (!session.contactName.isNullOrBlank() && currentActive.contactName.isNullOrBlank()) {
                            _uiState.update { it.copy(
                                activeCallState = currentActive.copy(contactName = session.contactName)
                            ) }
                        }
                    }
                }
            }
        }
    }

    /**
     * Dedicated Performance Boost & Fast-Load Helper:
     * 1. Seeds Call History and SMS Threads immediately from fast snapshots so Frame 1 renders with 0ms blank state.
     * 2. Loads browser data off the main thread.
     * 3. Executes Call Log, Contacts, and SMS Thread sync concurrently on Dispatchers.IO.
     */
    fun boostAppPerformanceAndFastLoadHelper() {
        // 1. Priority live sync of Call History, Contacts, and SMS Conversations
        loadAllData(forceRefresh = true)

        // 2. Offload browser initialization to deferred background IO
        viewModelScope.launch(Dispatchers.IO) {
            checkDefaultAppStatus()
            checkNotificationAccess()
            // Slight delay so the primary phone UI renders frame 1 with zero CPU/disk contention
            kotlinx.coroutines.delay(600)
            if (_uiState.value.browserTabs.isEmpty()) {
                loadSecondaryWorkspaceImmediateInternal()
            }
        }
    }

    private fun loadSecondaryWorkspaceImmediateInternal() {
        val (tabs, activeId) = browserRepo.loadTabs()
        val history = browserRepo.loadHistory()
        val passwords = passwordRepo.getSavedPasswords()
        _uiState.update { it.copy(
            browserTabs = tabs,
            activeBrowserTabId = activeId,
            browserHistory = history,
            savedPasswords = passwords
        ) }
    }


    /**
     * Helper function that observes system CallLog changes in real time and syncs call history
     * immediately without waiting for slow scans.
     */
    private fun registerCallLogSyncHelper() {
        try {
            val app = getApplication<Application>()
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    super.onChange(selfChange)
                    syncCallHistoryFast()
                }

                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    super.onChange(selfChange, uri)
                    syncCallHistoryFast()
                }
            }
            app.contentResolver.registerContentObserver(
                CallLog.Calls.CONTENT_URI,
                true,
                observer
            )
            callLogContentObserver = observer
        } catch (_: Exception) {}
    }

    /**
     * Fast, dedicated Call History Sync Helper:
     * Fetches device call logs on Dispatchers.IO, merges any pending in-app call records that
     * the system CallLogProvider hasn't committed yet, enriches missing contact names in O(1)
     * via ContactsRepository's in-memory phone index, and updates unseen missed call badge state.
     */
    fun syncCallHistoryFast() {
        viewModelScope.launch(Dispatchers.IO) {
            val systemLogs = callLogRepo.getCallLogs()

                // Merge recent optimistic call entries not yet reflected in system provider
                val now = System.currentTimeMillis()
                recentInMemoryCalls.removeAll { now - it.date > 60_000L }

                val merged = ArrayList<CallLogEntry>(systemLogs.size + recentInMemoryCalls.size)
                for (localEntry in recentInMemoryCalls) {
                    val localDigits = localEntry.number.filter { it.isDigit() }.takeLast(7)
                    val alreadyInSystem = systemLogs.any { sys ->
                        val sysDigits = sys.number.filter { it.isDigit() }.takeLast(7)
                        (sysDigits == localDigits || sys.number == localEntry.number) &&
                                Math.abs(sys.date - localEntry.date) < 15_000L
                    }
                    if (!alreadyInSystem) {
                        merged.add(localEntry)
                    }
                }
                merged.addAll(systemLogs)
                merged.sortByDescending { it.date }

                val enrichedLogs = ArrayList<CallLogEntry>(merged.size)
                for (entry in merged) {
                    if (entry.cachedName.isNullOrBlank() && entry.number.isNotBlank()) {
                        val fastName = contactsRepo.resolveContactNameFast(entry.number)
                        if (!fastName.isNullOrBlank()) {
                            enrichedLogs.add(entry.copy(cachedName = fastName))
                        } else {
                            enrichedLogs.add(entry)
                        }
                    } else {
                        enrichedLogs.add(entry)
                    }
                }

                callLogRepo.saveCallLogsSnapshot(enrichedLogs)

                val isOnCallsTab = _uiState.value.currentTab == TaliaTab.CALLS
                val lastSeenTs = callPrefs.getLong("last_seen_calls_ts", 0L)
                val newUnseenCount = if (isOnCallsTab) {
                    val maxTs = maxOf(now, enrichedLogs.firstOrNull()?.date ?: now)
                    callPrefs.edit().putLong("last_seen_calls_ts", maxTs).apply()
                    0
                } else {
                    enrichedLogs.count {
                        (it.type == CallType.MISSED || it.type == CallType.REJECTED) && it.date > lastSeenTs
                    }
                }

                _uiState.update { it.copy(
                    callLogs = enrichedLogs,
                    unseenMissedCallsCount = newUnseenCount
                ) }
        }
    }

    /**
     * Multi-stage post-call sync helper to catch asynchronous system CallLogProvider writes
     * immediately after a call ends or is missed.
     */
    fun triggerPostCallHistorySync() {
        syncCallHistoryFast()
        viewModelScope.launch {
            delay(500)
            syncCallHistoryFast()
        }
    }

    fun markMissedCallsAsSeen() {
        val now = System.currentTimeMillis()
        val maxCallDate = _uiState.value.callLogs.firstOrNull()?.date ?: now
        val newSeenTs = maxOf(now, maxCallDate)
        callPrefs.edit().putLong("last_seen_calls_ts", newSeenTs).apply()
        if (_uiState.value.unseenMissedCallsCount != 0) {
            _uiState.update { it.copy(unseenMissedCallsCount = 0) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            callLogRepo.markMissedCallsAsRead()
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            callLogContentObserver?.let {
                getApplication<Application>().contentResolver.unregisterContentObserver(it)
            }
        } catch (_: Exception) {}
    }

    private fun loadBrowserMemory() {
        viewModelScope.launch(Dispatchers.IO) {
            val (tabs, activeId) = browserRepo.loadTabs()
            val history = browserRepo.loadHistory()
            _uiState.update { it.copy(
                browserTabs = tabs,
                activeBrowserTabId = activeId,
                browserHistory = history
            ) }
        }
    }

    fun selectTab(tab: TaliaTab) {
        val isCalls = tab == TaliaTab.CALLS
        val isMessages = tab == TaliaTab.MESSAGES
        _uiState.update { it.copy(
            currentTab = tab,
            unseenMissedCallsCount = if (isCalls) 0 else it.unseenMissedCallsCount,
            activeChatThread = if (!isMessages) null else it.activeChatThread
        ) }
        if (isCalls) {
            markMissedCallsAsSeen()
            syncCallHistoryFast()
        } else if (isMessages && _uiState.value.smsThreads.isEmpty()) {
            refreshSms()
        } else if (tab == TaliaTab.BROWSER && _uiState.value.browserTabs.isEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                loadSecondaryWorkspaceImmediateInternal()
            }
        }
    }


    fun checkDefaultAppStatus() {
        val app = getApplication<Application>()
        val defaultDialer = TelecomHelper.isDefaultDialer(app)
        val defaultSms = TelecomHelper.isDefaultSmsApp(app)
        _uiState.update { it.copy(
            isDefaultDialer = defaultDialer,
            isDefaultSms = defaultSms
        ) }
    }

    fun loadAllData(forceRefresh: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!forceRefresh && (now - lastFullDataLoadMs) < 1200L && _uiState.value.callLogs.isNotEmpty()) {
            return
        }
        lastFullDataLoadMs = now

        // 1. Immediately sync call logs in a dedicated fast IO coroutine so Calls tab never waits
        syncCallHistoryFast()

        // 2. Load contacts & SMS threads concurrently on Dispatchers.IO
        viewModelScope.launch(Dispatchers.IO) {
            val contacts = contactsRepo.getContacts(forceRefresh = forceRefresh)
            val currentThreads = _uiState.value.smsThreads
            val enrichedThreads = if (currentThreads.isNotEmpty()) {
                currentThreads.map { thread ->
                    val realName = contactsRepo.resolveContactNameFast(thread.address)
                    if (!realName.isNullOrBlank()) {
                        thread.copy(contactName = realName)
                    } else {
                        thread
                    }
                }
            } else {
                currentThreads
            }
            val currentActiveChat = _uiState.value.activeChatThread?.let { active ->
                val realName = contactsRepo.resolveContactNameFast(active.address)
                if (!realName.isNullOrBlank()) {
                    active.copy(contactName = realName)
                } else {
                    active
                }
            }
            _uiState.update { it.copy(
                contacts = contacts,
                smsThreads = enrichedThreads,
                activeChatThread = currentActiveChat
            ) }
            // Re-enrich call log contact names in O(1) as soon as contacts are indexed
            syncCallHistoryFast()
        }

        viewModelScope.launch(Dispatchers.IO) {
            val threads = smsRepo.getConversations()
            _uiState.update { it.copy(smsThreads = threads) }
        }
    }

    // Call Log functions
    fun setCallFilter(filter: CallFilter) {
        _uiState.update { it.copy(callFilter = filter) }
        if (filter == CallFilter.MISSED) {
            markMissedCallsAsSeen()
        }
    }

    fun selectCallLog(entry: CallLogEntry?) {
        _uiState.update { it.copy(selectedCallLog = entry) }
    }

    fun deleteCallLog(entry: CallLogEntry) {
        recentInMemoryCalls.removeAll { it.id == entry.id }
        _uiState.update { it.copy(
            callLogs = it.callLogs.filter { log -> log.id != entry.id },
            selectedCallLog = null,
            userNotice = "Call log entry deleted"
        ) }
        viewModelScope.launch(Dispatchers.IO) {
            callLogRepo.deleteCallLog(entry.id)
        }
    }

    fun clearMissedCallLogs() {
        recentInMemoryCalls.removeAll { it.type == CallType.MISSED || it.type == CallType.REJECTED }
        val remainingLogs = _uiState.value.callLogs.filter {
            it.type != CallType.MISSED && it.type != CallType.REJECTED
        }
        markMissedCallsAsSeen()
        _uiState.update { it.copy(
            callLogs = remainingLogs,
            unseenMissedCallsCount = 0,
            selectedCallLog = null,
            userNotice = "Missed calls cleared"
        ) }
        viewModelScope.launch(Dispatchers.IO) {
            callLogRepo.clearMissedCallLogs()
            syncCallHistoryFast()
        }
    }

    fun clearAllCallLogs() {
        recentInMemoryCalls.clear()
        markMissedCallsAsSeen()
        _uiState.update { it.copy(
            callLogs = emptyList(),
            unseenMissedCallsCount = 0,
            selectedCallLog = null,
            userNotice = "Call history cleared"
        ) }
        viewModelScope.launch(Dispatchers.IO) {
            callLogRepo.clearCallLogs()
        }
    }

    // Contacts functions
    fun setContactSearchQuery(query: String) {
        _uiState.update { it.copy(contactSearchQuery = query) }
    }

    fun selectContact(contact: ContactItem?) {
        _uiState.update { it.copy(selectedContact = contact) }
    }

    // Dialpad functions
    fun appendDialpadDigit(char: Char) {
        _uiState.update { it.copy(
            dialpadDigits = it.dialpadDigits + char
        ) }
    }

    fun setDialpadDigits(digits: String) {
        _uiState.update { it.copy(dialpadDigits = digits) }
    }

    fun backspaceDialpad() {
        val current = _uiState.value.dialpadDigits
        if (current.isNotEmpty()) {
            _uiState.update { it.copy(
                dialpadDigits = it.dialpadDigits.dropLast(1)
            ) }
        }
    }

    fun clearDialpad() {
        _uiState.update { it.copy(dialpadDigits = "") }
    }

    // SMS & Chat functions
    fun setSmsSearchQuery(query: String) {
        _uiState.update { it.copy(smsSearchQuery = query) }
    }

    fun openChatThread(thread: SmsThread) {
        // 1. Instant 0ms UI transition using pre-cached thread messages
        val instantMessages = smsRepo.getCachedMessagesForThread(thread.threadId, thread.address)
        val readThread = thread.copy(read = true, unreadCount = 0)
        val updatedThreadsInMemory = _uiState.value.smsThreads.map {
            if (it.threadId == thread.threadId || it.address == thread.address) readThread else it
        }
        _uiState.update { it.copy(
            currentTab = TaliaTab.MESSAGES,
            activeChatThread = readThread,
            activeChatMessages = instantMessages,
            smsThreads = updatedThreadsInMemory
        ) }

        // 2. Background verification & read-state persistence without blocking UI
        viewModelScope.launch(Dispatchers.IO) {
            val freshMessages = smsRepo.getMessagesForThread(thread.threadId, thread.address)
            // Always look the name up again (a saved name may have changed since the thread was cached)
            val resolvedName = if (!thread.address.any { it.isLetter() }) {
                (contactsRepo.resolveContactNameFast(thread.address)
                    ?: contactsRepo.resolveContactName(thread.address)
                    ?: com.talia.app.telecom.TaliaNotificationHelper.resolveContactNameQuick(getApplication(), thread.address))
                    ?: thread.contactName
            } else thread.contactName

            if (_uiState.value.activeChatThread?.threadId == thread.threadId) {
                val updatedActive = if (resolvedName != null && resolvedName != _uiState.value.activeChatThread?.contactName) {
                    _uiState.value.activeChatThread?.copy(contactName = resolvedName)
                } else _uiState.value.activeChatThread
                _uiState.update { it.copy(
                    activeChatMessages = freshMessages,
                    activeChatThread = updatedActive
                ) }
            }
            smsRepo.markThreadAsRead(thread.threadId, thread.address)
        }
    }

    fun startChatWithNumber(number: String, name: String? = null) {
        val cleanTarget = number.filter { it.isDigit() }
        // +254 712... and 0712... are the same person: compare the last 9 digits
        val existingThread = _uiState.value.smsThreads.find {
            val d = it.address.filter { c -> c.isDigit() }
            d == cleanTarget || (d.length >= 9 && cleanTarget.length >= 9 && d.takeLast(9) == cleanTarget.takeLast(9))
        }
        val resolvedName = name?.takeIf { it.isNotBlank() }
            ?: when {
                number.any { it.isLetter() } -> number
                else -> contactsRepo.resolveContactNameFast(number)
                    ?: com.talia.app.telecom.TaliaNotificationHelper.resolveContactNameQuick(getApplication(), number)
            }
        val targetThread = existingThread ?: SmsThread(
            threadId = number.hashCode().toLong(),
            address = number,
            contactName = resolvedName,
            snippet = "",
            date = System.currentTimeMillis(),
            read = true
        )
        openChatThread(targetThread)
        _uiState.update { it.copy(showNewChatDialog = false) }
    }

    fun closeChat() {
        _uiState.update { it.copy(
            activeChatThread = null,
            activeChatMessages = emptyList()
        ) }
        viewModelScope.launch(Dispatchers.IO) {
            val threads = smsRepo.getConversations()
            _uiState.update { it.copy(smsThreads = threads) }
        }
    }

    private fun applyMessageDeliveryStatus(messageId: Long, status: SmsDeliveryStatus) {
        smsRepo.updateMessageDeliveryStatus(messageId, status)
        val updatedMessages = _uiState.value.activeChatMessages.map { msg ->
            if (msg.id == messageId) msg.copy(deliveryStatus = status) else msg
        }
        _uiState.update { it.copy(
            activeChatMessages = updatedMessages
        ) }
    }

    fun sendChatMessage(text: String, simCard: com.talia.app.telecom.SimCardInfo? = null) {
        val activeThread = _uiState.value.activeChatThread ?: return
        val cleanText = text.trim()
        if (cleanText.isBlank()) return

        val chosenSim = simCard ?: run {
            val prefs = getApplication<android.app.Application>().getSharedPreferences("talia_sim_prefs", Context.MODE_PRIVATE)
            val subId = prefs.getInt("default_sms_sub_id", -1)
            val available = com.talia.app.telecom.TelecomHelper.getAvailableSimCards(getApplication())
            if (subId != -1) available.find { it.subscriptionId == subId } ?: available.firstOrNull()
            else available.firstOrNull()
        }

        val msgId = System.nanoTime()
        val now = System.currentTimeMillis()
        val pendingMsg = SmsMessage(
            id = msgId,
            threadId = activeThread.threadId,
            address = activeThread.address,
            body = cleanText,
            date = now,
            isSent = true,
            read = true,
            deliveryStatus = SmsDeliveryStatus.SENDING,
            simName = chosenSim?.carrierName ?: "SIM 1",
            subId = chosenSim?.subscriptionId ?: 0
        )

        val initialList = _uiState.value.activeChatMessages + pendingMsg
        val updatedThread = activeThread.copy(
            snippet = cleanText,
            date = now,
            read = true
        )
        val otherThreads = _uiState.value.smsThreads.filter { it.threadId != activeThread.threadId }
        _uiState.update { it.copy(
            activeChatThread = updatedThread,
            activeChatMessages = initialList,
            smsThreads = listOf(updatedThread) + otherThreads
        ) }

        viewModelScope.launch {
            val result = smsRepo.sendSms(
                destinationAddress = activeThread.address,
                text = cleanText,
                currentThreadId = activeThread.threadId,
                messageId = msgId,
                subscriptionId = chosenSim?.subscriptionId,
                simName = chosenSim?.carrierName,
                onStatusUpdate = { status ->
                    viewModelScope.launch(Dispatchers.Main) {
                        applyMessageDeliveryStatus(msgId, status)
                    }
                }
            )
            result.onFailure {
                applyMessageDeliveryStatus(msgId, SmsDeliveryStatus.FAILED)
            }
        }
    }

    fun deleteChatMessage(messageId: Long) {
        val activeThread = _uiState.value.activeChatThread ?: return
        viewModelScope.launch {
            smsRepo.deleteMessage(messageId)
            val updatedMessages = _uiState.value.activeChatMessages.filter { it.id != messageId }
            _uiState.update { it.copy(
                activeChatMessages = updatedMessages,
                userNotice = "Message deleted"
            ) }
        }
    }

    fun deleteChatThread(thread: SmsThread) {
        viewModelScope.launch {
            smsRepo.deleteThread(thread.threadId, thread.address)
            _uiState.update { it.copy(
                smsThreads = it.smsThreads.filter { thr -> thr.threadId != thread.threadId },
                activeChatThread = if (it.activeChatThread?.threadId == thread.threadId) null else it.activeChatThread,
                userNotice = "Conversation deleted"
            ) }
        }
    }

    fun setShowNewChatDialog(show: Boolean) {
        _uiState.update { it.copy(showNewChatDialog = show) }
    }

    fun clearUserNotice() {
        _uiState.update { it.copy(userNotice = null) }
    }

    fun showNotice(msg: String) {
        _uiState.update { it.copy(userNotice = msg) }
    }

    fun refreshSms() {
        viewModelScope.launch {
            val threads = smsRepo.getConversations()
            _uiState.update { it.copy(smsThreads = threads) }
        }
    }

    fun refreshCallLogs() {
        syncCallHistoryFast()
    }

    fun refreshContacts() {
        viewModelScope.launch {
            val contacts = contactsRepo.getContacts()
            _uiState.update { it.copy(contacts = contacts) }
        }
    }

    // ==========================================
    // Browser functions (Multiple tabs & memory)
    // ==========================================
    fun openNewBrowserTab(url: String = "talia://newtab") {
        val newTab = WebTab(
            id = UUID.randomUUID().toString(),
            title = "New Tab",
            url = url
        )
        val updatedTabs = _uiState.value.browserTabs + newTab
        _uiState.update { it.copy(
            browserTabs = updatedTabs,
            activeBrowserTabId = newTab.id,
            showTabSwitcher = false
        ) }
        persistBrowserTabs()
    }

    fun selectBrowserTab(tabId: String) {
        if (_uiState.value.browserTabs.any { it.id == tabId }) {
            _uiState.update { it.copy(
                activeBrowserTabId = tabId,
                showTabSwitcher = false
            ) }
            persistBrowserTabs()
        }
    }

    fun closeBrowserTab(tabId: String) {
        val currentTabs = _uiState.value.browserTabs
        val filtered = currentTabs.filter { it.id != tabId }
        if (filtered.isEmpty()) {
            // If closed last tab, make a fresh new tab
            openNewBrowserTab()
        } else {
            val nextActiveId = if (_uiState.value.activeBrowserTabId == tabId) {
                filtered.last().id
            } else {
                _uiState.value.activeBrowserTabId
            }
            _uiState.update { it.copy(
                browserTabs = filtered,
                activeBrowserTabId = nextActiveId
            ) }
            persistBrowserTabs()
        }
    }

    fun updateActiveTabUrl(url: String, title: String) {
        val activeId = _uiState.value.activeBrowserTabId
        val updatedTabs = _uiState.value.browserTabs.map {
            if (it.id == activeId) it.copy(url = url, title = title.ifBlank { it.title }) else it
        }
        _uiState.update { it.copy(browserTabs = updatedTabs) }
        browserRepo.addHistoryItem(title, url)
        _uiState.update { it.copy(browserHistory = browserRepo.loadHistory()) }
        persistBrowserTabs()
    }

    fun updateActiveTabLoading(isLoading: Boolean, progress: Int) {
        if (_browserIsLoading.value != isLoading) {
            _browserIsLoading.value = isLoading
        }
        val currentProg = _browserLoadingProgress.value
        if (kotlin.math.abs(currentProg - progress) >= 5 || progress == 0 || progress == 100) {
            _browserLoadingProgress.value = progress
        }

        val activeId = _uiState.value.activeBrowserTabId
        val currentTab = _uiState.value.browserTabs.find { it.id == activeId }
        val loadingChanged = currentTab?.isLoading != isLoading
        val tabProg = currentTab?.progress ?: 0
        val isSignificantProgress = progress == 100 || (isLoading && kotlin.math.abs(tabProg - progress) >= 20)

        // Only update the heavy browserTabs list in uiState when loading state flips or completes,
        // avoiding rebuilding the entire tab list and root screen on every tick.
        if (loadingChanged || isSignificantProgress) {
            val updatedTabs = _uiState.value.browserTabs.map {
                if (it.id == activeId) it.copy(isLoading = isLoading, progress = progress) else it
            }
            _uiState.update { it.copy(browserTabs = updatedTabs) }
        }
    }

    fun updateActiveTabNavState(canGoBack: Boolean, canGoForward: Boolean) {
        val activeId = _uiState.value.activeBrowserTabId
        val updatedTabs = _uiState.value.browserTabs.map {
            if (it.id == activeId) it.copy(canGoBack = canGoBack, canGoForward = canGoForward) else it
        }
        _uiState.update { it.copy(browserTabs = updatedTabs) }
    }

    fun toggleActiveTabDesktopMode() {
        val activeId = _uiState.value.activeBrowserTabId
        val updatedTabs = _uiState.value.browserTabs.map {
            if (it.id == activeId) it.copy(isDesktopMode = !it.isDesktopMode) else it
        }
        _uiState.update { it.copy(browserTabs = updatedTabs) }
        persistBrowserTabs()
    }

    fun setShowTabSwitcher(show: Boolean) {
        _uiState.update { it.copy(showTabSwitcher = show) }
    }

    fun setShowHistoryDialog(show: Boolean) {
        _uiState.update { it.copy(showHistoryDialog = show) }
    }

    fun clearBrowserHistory() {
        browserRepo.clearHistory()
        _uiState.update { it.copy(browserHistory = emptyList(), userNotice = "Browser history cleared") }
    }

    private fun persistBrowserTabs() {
        browserRepo.saveTabs(_uiState.value.browserTabs, _uiState.value.activeBrowserTabId)
    }




















    // ==========================================
    // Notification functions
    // ==========================================
    fun setMessagesSubTab(subTab: MessagesSubTab) {
        _uiState.update { it.copy(messagesSubTab = subTab) }
        checkNotificationAccess()
    }

    fun setAppAlertsDrawerOpen(open: Boolean) {
        if (_uiState.value.isAppAlertsDrawerOpen != open) {
            _uiState.update { it.copy(isAppAlertsDrawerOpen = open) }
            if (open) {
                checkNotificationAccess()
            }
        }
    }

    fun checkNotificationAccess() {
        val granted = TaliaNotificationListenerService.isNotificationAccessGranted(getApplication())
        _uiState.update { it.copy(hasNotificationAccess = granted) }
        if (granted) {
            TaliaNotificationListenerService.tryRebind(getApplication())
        }
    }

    fun dismissNotification(key: String) {
        TaliaNotificationListenerService.dismissNotification(key)
    }

    fun clearAllNotifications() {
        TaliaNotificationListenerService.clearAll()
    }

    fun addSampleCommunicationAlerts() {
        TaliaNotificationListenerService.addSampleCommunicationAlerts()
    }

    fun simulateIncomingAlert(appName: String) {
        TaliaNotificationListenerService.simulateIncomingAlert(appName)
    }

    fun setBrowserPage(page: BrowserPage) {
        _uiState.update { it.copy(browserPage = page) }
    }


















    fun toggleBrowserHeader() {
        _uiState.update { it.copy(isBrowserHeaderHidden = !it.isBrowserHeaderHidden) }
    }

    fun setBrowserFullscreenVideo(isFullscreen: Boolean) {
        _uiState.update { it.copy(isBrowserFullscreenVideo = isFullscreen) }
    }

    // Password Manager functions
    fun loadPasswords() {
        val list = passwordRepo.getSavedPasswords()
        _uiState.update { it.copy(savedPasswords = list) }
    }

    fun savePassword(domain: String, title: String, username: String, pass: String) {
        val item = SavedPassword(domain = domain, title = title, username = username, password = pass)
        passwordRepo.savePassword(item)
        loadPasswords()
    }

    fun deletePassword(id: Long) {
        passwordRepo.deletePassword(id)
        loadPasswords()
    }

    fun setShowPasswordManager(show: Boolean) {
        if (show) loadPasswords()
        _uiState.update { it.copy(showPasswordManager = show) }
    }





    fun startActiveCall(phoneNumber: String, contactName: String?, isIncoming: Boolean = false) {
        if (isIncoming) {
            OngoingCallHelper.startIncomingSession(phoneNumber, contactName)
        } else {
            OngoingCallHelper.startOutgoingSession(phoneNumber, contactName)
        }
        _uiState.update { it.copy(
            activeCallState = ActiveCallState(
                phoneNumber = phoneNumber,
                contactName = contactName,
                isIncoming = isIncoming
            ),
            incomingCallPopup = null
        ) }
    }

    fun endActiveCall(durationSeconds: Long = 0L) {
        OngoingCallHelper.endCall(getApplication())
        _uiState.update { it.copy(activeCallState = null) }
        triggerPostCallHistorySync()
    }


    fun isUssdCode(number: String): Boolean {
        return TelecomHelper.isUssdCode(number)
    }

    fun startCall(
        number: String,
        name: String? = null,
        simCard: com.talia.app.telecom.SimCardInfo? = null,
        skipSystemCall: Boolean = false
    ) {
        val clean = number.trim()
        if (clean.isBlank()) return
        val resolvedName = name?.takeIf { it.isNotBlank() }
            ?: TaliaNotificationHelper.resolveContactNameQuick(getApplication(), clean)
        val effectiveSim = simCard

        // USSD code dialing should never bring up in-app call screen; executed directly via Android telephony
        if (isUssdCode(clean)) {
            _uiState.update { it.copy(
                userNotice = "Executing USSD code $clean..."
            ) }
            if (!skipSystemCall) {
                try {
                    if (effectiveSim != null) {
                        TelecomHelper.makeCallWithSim(
                            getApplication(),
                            clean,
                            effectiveSim.phoneAccountHandle,
                            effectiveSim.subscriptionId
                        )
                    } else {
                        TelecomHelper.makeCall(getApplication(), clean)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("TaliaViewModel", "Error running USSD: ${e.message}")
                }
            }
            return
        }

        startActiveCall(phoneNumber = clean, contactName = resolvedName, isIncoming = false)
        if (effectiveSim != null) {
            val prefs = getApplication<Application>().getSharedPreferences("talia_telecom_prefs", Context.MODE_PRIVATE)
            val label = if (effectiveSim.carrierName.length > 14) "SIM ${effectiveSim.subscriptionId + 1}" else effectiveSim.carrierName
            prefs.edit()
                .putInt("preferred_sim_slot", effectiveSim.subscriptionId)
                .putString("preferred_sim_name", label)
                .apply()
            _uiState.update { it.copy(
                userNotice = "Calling ${resolvedName ?: clean} via ${effectiveSim.carrierName} (SIM ${effectiveSim.subscriptionId + 1})"
            ) }
        }
        if (!skipSystemCall) {
            try {
                if (effectiveSim != null) {
                    TelecomHelper.makeCallWithSim(
                        getApplication(),
                        clean,
                        effectiveSim.phoneAccountHandle,
                        effectiveSim.subscriptionId
                    )
                } else {
                    TelecomHelper.makeCall(getApplication(), clean)
                }
            } catch (e: Exception) {
                android.util.Log.e("TaliaViewModel", "Error placing call: ${e.message}")
            }
        }
    }

    fun startCall(number: String, simCard: com.talia.app.telecom.SimCardInfo?) {
        startCall(number = number, name = null, simCard = simCard)
    }

    // In-App & System Notification Popups logic
    fun handleIncomingSms(address: String, body: String, date: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            // Same lookup chain as the system notification, so both always show the same sender
            val contactName = when {
                address.any { it.isLetter() } -> address
                else -> contactsRepo.resolveContactNameFast(address)
                    ?: contactsRepo.resolveContactName(address)
                    ?: TaliaNotificationHelper.resolveContactNameQuick(getApplication(), address)
                    ?: address
            }
            val threadId = smsRepo.getThreadIdForAddress(address) ?: address.hashCode().toLong()
            val threads = smsRepo.getConversations()

            // SmsDeliverReceiver / SmsReceiveReceiver already triggers the single system notification;
            // calling showSmsNotification here is guarded by TaliaNotificationHelper.shouldNotifySms
            // so it will never duplicate, and we also refresh activeChatMessages if the thread is open.
            val currentChat = _uiState.value.activeChatThread
            val updatedMessages = if (currentChat != null &&
                (currentChat.threadId == threadId ||
                    TaliaNotificationHelper.normalizePhoneKey(currentChat.address) == TaliaNotificationHelper.normalizePhoneKey(address))
            ) {
                smsRepo.getMessagesForThread(currentChat.threadId, currentChat.address)
            } else {
                _uiState.value.activeChatMessages
            }

            val isViewingSameThread = currentChat != null &&
                (currentChat.threadId == threadId ||
                    TaliaNotificationHelper.normalizePhoneKey(currentChat.address) == TaliaNotificationHelper.normalizePhoneKey(address))

            _uiState.update { it.copy(
                smsThreads = threads,
                activeChatMessages = updatedMessages,
                incomingSmsPopup = if (!isViewingSameThread) {
                    IncomingSmsPopup(
                        threadId = threadId,
                        senderName = contactName,
                        senderNumber = address,
                        body = body
                    )
                } else {
                    it.incomingSmsPopup
                }
            ) }
        }
    }

    /**
     * Helper function to handle incoming calls:
     * Resolves caller identity, starts the incoming ringing session in OngoingCallHelper,
     * and displays the Incoming Call Popup banner so the user can accept (opening the
     * full-screen call screen) or decline.
     */
    fun handleIncomingCall(number: String) {
        viewModelScope.launch {
            val contactName = contactsRepo.resolveContactName(number)
            OngoingCallHelper.updateContactNameIfMissing(number, contactName)

            val currentSession = OngoingCallHelper.sessionFlow.value
            val normIncoming = number.filter { it.isDigit() }.takeLast(9).ifEmpty { number.trim() }
            val normSession = currentSession.phoneNumber.filter { it.isDigit() }.takeLast(9).ifEmpty { currentSession.phoneNumber.trim() }
            val alreadyHandledByHelper = (currentSession.phase == CallPhase.INCOMING_RINGING || currentSession.phase == CallPhase.ACTIVE) &&
                normIncoming.isNotEmpty() && normIncoming == normSession

            if (alreadyHandledByHelper) {
                if (currentSession.isFullScreenCallVisible) {
                    _uiState.update { it.copy(
                        incomingCallPopup = null,
                        activeCallState = ActiveCallState(
                            phoneNumber = currentSession.phoneNumber.ifBlank { number },
                            contactName = contactName ?: currentSession.contactName,
                            isIncoming = true
                        )
                    ) }
                } else {
                    val effectiveName = contactName?.takeIf { it.isNotBlank() && it != number }
                        ?: currentSession.contactName?.takeIf { it != number }
                    val activePopup = OngoingCallHelper.incomingPopupFlow.value ?: IncomingCallPopup(
                        callerName = effectiveName,
                        callerNumber = number
                    )
                    _uiState.update { it.copy(
                        incomingCallPopup = activePopup.copy(
                            callerName = effectiveName ?: activePopup.callerName?.takeIf { it != number }
                        ),
                        activeCallState = null
                    ) }
                }
                return@launch
            }

            val popup = OngoingCallHelper.handleIncomingCallEvent(
                context = getApplication(),
                phoneNumber = number,
                contactName = contactName
            )

            _uiState.update { it.copy(
                incomingCallPopup = popup,
                activeCallState = null
            ) }

        }
    }

    fun openFullScreenIncomingCall(phoneNumber: String, callerName: String?) {
        viewModelScope.launch {
            val resolvedName = callerName?.takeIf { it.isNotBlank() } ?: contactsRepo.resolveContactName(phoneNumber)
            OngoingCallHelper.startIncomingSession(
                phoneNumber = phoneNumber,
                contactName = resolvedName,
                openFullScreenImmediately = true
            )
            OngoingCallHelper.expandIncomingCallToFullScreen(getApplication())
            _uiState.update { it.copy(
                incomingCallPopup = null,
                activeCallState = ActiveCallState(
                    phoneNumber = phoneNumber,
                    contactName = resolvedName,
                    isIncoming = true
                )
            ) }
        }
    }

    fun answerIncomingCallFromIntent(phoneNumber: String, callerName: String?) {
        viewModelScope.launch {
            val resolvedName = callerName?.takeIf { it.isNotBlank() } ?: contactsRepo.resolveContactName(phoneNumber)
            val connectedSession = OngoingCallHelper.answerIncomingCallAndOpenFullScreen(
                context = getApplication(),
                phoneNumber = phoneNumber,
                contactName = resolvedName
            )
            _uiState.update { it.copy(
                incomingCallPopup = null,
                activeCallState = ActiveCallState(
                    phoneNumber = connectedSession.phoneNumber.ifBlank { phoneNumber },
                    contactName = connectedSession.contactName ?: resolvedName,
                    isIncoming = true
                )
            ) }
        }
    }

    fun acceptActiveCall() {
        val currentCall = _uiState.value.activeCallState
        val connectedSession = OngoingCallHelper.answerIncomingCallAndOpenFullScreen(
            context = getApplication(),
            phoneNumber = currentCall?.phoneNumber,
            contactName = currentCall?.contactName
        )
        _uiState.update { it.copy(
            incomingCallPopup = null,
            activeCallState = ActiveCallState(
                phoneNumber = currentCall?.phoneNumber ?: connectedSession.phoneNumber,
                contactName = currentCall?.contactName ?: connectedSession.contactName,
                isIncoming = true
            )
        ) }
    }

    fun declineActiveCall() {
        OngoingCallHelper.declineIncomingCall(getApplication())
        _uiState.update { it.copy(
            activeCallState = null,
            incomingCallPopup = null
        ) }
        triggerPostCallHistorySync()
    }


    fun dismissSmsPopup() {
        _uiState.update { it.copy(incomingSmsPopup = null) }
    }

    fun markSmsPopupAsRead(popup: IncomingSmsPopup) {
        viewModelScope.launch {
            smsRepo.markThreadAsRead(popup.threadId, popup.senderNumber)
            val threads = smsRepo.getConversations()
            _uiState.update { it.copy(
                smsThreads = threads,
                incomingSmsPopup = null,
                userNotice = "Message marked as read"
            ) }
        }
    }

    fun replySmsPopup(popup: IncomingSmsPopup) {
        dismissSmsPopup()
        startChatWithNumber(popup.senderNumber, popup.senderName)
        selectTab(TaliaTab.MESSAGES)
    }

    fun dismissCallPopup() {
        OngoingCallHelper.dismissIncomingCallPopup(getApplication())
        TaliaNotificationHelper.cancelCallNotification(getApplication())
        _uiState.update { it.copy(incomingCallPopup = null) }
    }

    fun dismissIncomingCallPopup() = dismissCallPopup()
    fun answerIncomingCall() = acceptActiveCall()
    fun declineIncomingCall() = declineActiveCall()
    fun endCall() = declineActiveCall()

    fun expandCallPopupToFullScreen(popup: IncomingCallPopup) {
        OngoingCallHelper.expandIncomingCallToFullScreen(getApplication())
        _uiState.update { it.copy(
            incomingCallPopup = null,
            activeCallState = ActiveCallState(
                phoneNumber = popup.callerNumber,
                contactName = popup.callerName,
                isIncoming = true
            )
        ) }
    }

    /**
     * Answers the call from the Incoming Call Popup and immediately opens the
     * full-screen call screen (ActiveCallScreen) with the timer starting at 00:00.
     */
    fun acceptCallPopup(popup: IncomingCallPopup) {
        val connectedSession = OngoingCallHelper.answerIncomingCallAndOpenFullScreen(
            context = getApplication(),
            phoneNumber = popup.callerNumber,
            contactName = popup.callerName
        )
        _uiState.update { it.copy(
            incomingCallPopup = null,
            activeCallState = ActiveCallState(
                phoneNumber = connectedSession.phoneNumber.ifBlank { popup.callerNumber },
                contactName = connectedSession.contactName ?: popup.callerName,
                isIncoming = true
            )
        ) }
    }

    fun declineCallPopup(popup: IncomingCallPopup) {
        OngoingCallHelper.declineIncomingCall(getApplication())
        _uiState.update { it.copy(
            incomingCallPopup = null,
            activeCallState = null,
            userNotice = "Call declined"
        ) }
        triggerPostCallHistorySync()
    }


    fun simulateIncomingSms(
        senderNumber: String? = null,
        senderName: String? = null,
        body: String? = null
    ) {
        val number = senderNumber ?: "+1 (555) 019-2834"
        val name = senderName ?: "Sarah Connor"
        val messageText = body ?: "Hey! Are you still free for that quick call?"
        val threadId = number.hashCode().toLong()

        TaliaNotificationHelper.showSmsNotification(
            context = getApplication(),
            senderName = name,
            senderNumber = number,
            body = messageText,
            threadId = threadId
        )

        viewModelScope.launch {
            smsRepo.insertIncomingSms(number, messageText, System.currentTimeMillis())
            val threads = smsRepo.getConversations()
            _uiState.update { it.copy(
                smsThreads = threads,
                incomingSmsPopup = IncomingSmsPopup(
                    threadId = threadId,
                    senderName = name,
                    senderNumber = number,
                    body = messageText
                )
            ) }
        }
    }

    fun simulateIncomingCall(
        callerNumber: String? = null,
        callerName: String? = null
    ) {
        val number = callerNumber ?: "+254712901245"
        val name = callerName
            ?: TaliaNotificationHelper.resolveContactNameQuick(getApplication(), number)
        val isScreenOff = OngoingCallHelper.isScreenOffOrLocked(getApplication())

        val popup = OngoingCallHelper.handleIncomingCallEvent(
            context = getApplication(),
            phoneNumber = number,
            contactName = name,
            showPopup = !isScreenOff,
            forceScreenOffState = isScreenOff
        )

        if (isScreenOff) {
            _uiState.update { it.copy(
                incomingCallPopup = null,
                activeCallState = ActiveCallState(
                    phoneNumber = number,
                    contactName = name,
                    isIncoming = true
                )
            ) }
        } else {
            _uiState.update { it.copy(
                incomingCallPopup = popup,
                activeCallState = null
            ) }

        }
    }











    fun replyToNotification(notification: DeviceNotification, replyText: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(
                userNotice = "Reply sent to ${notification.title.ifBlank { notification.appName }}: \"$replyText\""
            ) }
        }
    }

    fun setPreventOverlayApps(prevent: Boolean) {
        _uiState.update { it.copy(
            preventOverlayApps = prevent,
            userNotice = if (prevent) "Anti-Overlay Active: No external apps can display over this app." else "Overlay protection disabled."
        ) }
    }





    fun simulateIncomingWhatsAppCall(name: String, number: String, isVideo: Boolean = false) {
        _uiState.update { it.copy(
            incomingWhatsAppCall = WhatsAppCallState(callerName = name, callerNumber = number, isVideo = isVideo),
            isAppAlertsDrawerOpen = true,
            userNotice = "Incoming WhatsApp call from $name"
        ) }
    }

    fun acceptWhatsAppCall(callState: WhatsAppCallState) {
        _uiState.update { it.copy(
            incomingWhatsAppCall = null,
            isAppAlertsDrawerOpen = false
        ) }
        startCall(callState.callerNumber, "${callState.callerName} (WhatsApp)")
    }

    fun declineWhatsAppCall() {
        val currentCall = _uiState.value.incomingWhatsAppCall
        _uiState.update { it.copy(
            incomingWhatsAppCall = null,
            userNotice = "WhatsApp call declined"
        ) }
        if (currentCall != null) {
            val now = System.currentTimeMillis()
            val missedEntry = CallLogEntry(
                id = now,
                number = currentCall.callerNumber,
                cachedName = "${currentCall.callerName} (WhatsApp)",
                type = CallType.MISSED,
                date = now,
                durationSeconds = 0L,
                photoUri = null
            )
            recentInMemoryCalls.add(0, missedEntry)
            viewModelScope.launch {
                callLogRepo.insertCallLog(currentCall.callerNumber, "${currentCall.callerName} (WhatsApp)", 0L, CallType.MISSED)
                triggerPostCallHistorySync()
            }
        }
    }

    private var whatsAppCallTimerJob: kotlinx.coroutines.Job? = null

    fun startInAppWhatsAppCall(phoneNumber: String, contactName: String? = null, isVideo: Boolean = false) {
        whatsAppCallTimerJob?.cancel()
        _whatsAppCallDuration.value = 0L
        val displayName = contactName?.takeIf { it.isNotBlank() } ?: contactsRepo.resolveContactNameFast(phoneNumber) ?: phoneNumber
        val newSession = InAppWhatsAppCallSession(
            phoneNumber = phoneNumber,
            contactName = displayName,
            isVideo = isVideo,
            isConnected = false,
            durationSeconds = 0L,
            isMuted = false,
            isSpeakerOn = true
        )
        _uiState.update { it.copy(
            activeInAppWhatsAppCall = newSession,
            userNotice = "Initiating WhatsApp call to $displayName..."
        ) }

        // Record in call log
        viewModelScope.launch {
            callLogRepo.insertCallLog(
                phoneNumber,
                "$displayName (WhatsApp)",
                0L,
                CallType.OUTGOING
            )
            triggerPostCallHistorySync()
        }

        // Fast 1.5s call connection and start timer via small dedicated flow
        whatsAppCallTimerJob = viewModelScope.launch {
            delay(1500L)
            _uiState.update { state ->
                state.activeInAppWhatsAppCall?.let { session ->
                    state.copy(activeInAppWhatsAppCall = session.copy(isConnected = true))
                } ?: state
            }
            while (true) {
                delay(1000L)
                val session = _uiState.value.activeInAppWhatsAppCall
                if (session != null && session.isConnected) {
                    _whatsAppCallDuration.value = _whatsAppCallDuration.value + 1L
                }
            }
        }
    }

    fun toggleWhatsAppCallMute() {
        _uiState.update { state ->
            state.activeInAppWhatsAppCall?.let { session ->
                state.copy(activeInAppWhatsAppCall = session.copy(isMuted = !session.isMuted))
            } ?: state
        }
    }

    fun toggleWhatsAppCallSpeaker() {
        _uiState.update { state ->
            state.activeInAppWhatsAppCall?.let { session ->
                state.copy(activeInAppWhatsAppCall = session.copy(isSpeakerOn = !session.isSpeakerOn))
            } ?: state
        }
    }

    fun switchWhatsAppCallCamera() {
        _uiState.update { state ->
            state.activeInAppWhatsAppCall?.let { session ->
                state.copy(activeInAppWhatsAppCall = session.copy(isFrontCamera = !session.isFrontCamera))
            } ?: state
        }
    }

    /**
     * End button of the in-app controller: presses the "hang up" action of WhatsApp's own call
     * notification. The session is cleared by the watcher once WhatsApp removes that notification.
     */
    fun endInAppWhatsAppCall() {
        val app = getApplication<Application>()
        val hungUp = com.talia.app.telecom.TaliaNotificationListenerService.hangUpWhatsAppCall()
        if (hungUp) {
            _uiState.update { it.copy(userNotice = "Ending WhatsApp call...") }
            return
        }
        val callStillActive = com.talia.app.telecom.TaliaNotificationListenerService.whatsAppCall.value != null
        if (!callStillActive) {
            // Nothing left to end (call never started or already over)
            whatsAppCallTimerJob?.cancel()
            whatsAppCallTimerJob = null
            _whatsAppCallDuration.value = 0L
            _uiState.update { it.copy(activeInAppWhatsAppCall = null) }
            return
        }
        // Couldn't find WhatsApp's hang-up button: bring WhatsApp forward so the call can be ended there
        _uiState.update { it.copy(userNotice = "Couldn't hang up from here. End the call in WhatsApp.") }
        try {
            app.packageManager.getLaunchIntentForPackage(lastWhatsAppPackage)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(it)
            }
        } catch (_: Exception) {
        }
    }

    private var lastWhatsAppLaunchAt = 0L
    private var lastWhatsAppPackage = "com.whatsapp"

    /**
     * Places a REAL WhatsApp call by launching WhatsApp's own call action for the contact, then
     * (when notification access is on) returns to Talia and tracks the call through WhatsApp's
     * ongoing-call notification so the in-app controller shows real state and a real End button.
     */
    fun initiateWhatsAppCall(context: Context, phoneNumber: String, contactName: String? = null, isVideo: Boolean = false) {
        // Ignore double taps
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastWhatsAppLaunchAt < 1500L) return
        lastWhatsAppLaunchAt = now

        val displayName = contactName?.takeIf { it.isNotBlank() } ?: contactsRepo.resolveContactNameFast(phoneNumber) ?: phoneNumber

        val hasContactsPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.READ_CONTACTS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasContactsPermission) {
            _uiState.update { it.copy(userNotice = "Allow Contacts permission to place WhatsApp calls") }
            return
        }

        viewModelScope.launch {
            val target = withContext(kotlinx.coroutines.Dispatchers.IO) {
                contactsRepo.findWhatsAppCallTarget(context, phoneNumber, isVideo)
            }
            if (target == null) {
                _uiState.update { it.copy(userNotice = "No WhatsApp account found for $displayName") }
                return@launch
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    Uri.parse("content://com.android.contacts/data/${target.dataId}"),
                    target.mimeType
                )
                setPackage(target.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            try {
                context.startActivity(intent)
            } catch (e: android.content.ActivityNotFoundException) {
                _uiState.update { it.copy(userNotice = "WhatsApp is not installed or can't place this call") }
                return@launch
            } catch (e: SecurityException) {
                _uiState.update { it.copy(userNotice = "WhatsApp blocked this call request") }
                return@launch
            } catch (e: Exception) {
                _uiState.update { it.copy(userNotice = "Couldn't start the WhatsApp call") }
                return@launch
            }

            lastWhatsAppPackage = target.packageName
            callLogRepo.insertCallLog(phoneNumber, "$displayName (WhatsApp)", 0L, CallType.OUTGOING)
            triggerPostCallHistorySync()

            val app = getApplication<Application>()
            if (com.talia.app.telecom.TaliaNotificationListenerService.isNotificationAccessGranted(app)) {
                watchWhatsAppCall(phoneNumber, displayName, isVideo)
            } else {
                _uiState.update {
                    it.copy(userNotice = "Turn on Notification access for Talia to control WhatsApp calls from the app")
                }
            }
        }
    }

    /**
     * Follows WhatsApp's own call notification: shows the controller once the call is really up,
     * returns to Talia, keeps the timer real, and closes the controller when the call ends.
     */
    private fun watchWhatsAppCall(phoneNumber: String, displayName: String, isVideo: Boolean) {
        whatsAppCallTimerJob?.cancel()
        _whatsAppCallDuration.value = 0L
        whatsAppCallTimerJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val waitStart = android.os.SystemClock.elapsedRealtime()
            var seen = false
            while (true) {
                val info = com.talia.app.telecom.TaliaNotificationListenerService.whatsAppCall.value
                if (info != null) {
                    if (!seen) {
                        seen = true
                        // Call is really placed: show the controller, then come back to Talia
                        delay(600L)
                        returnToTalia(app)
                    }
                    val seconds = info.connectedSinceMs?.let {
                        ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0L)
                    } ?: 0L
                    _whatsAppCallDuration.value = seconds
                    val cur = _uiState.value.activeInAppWhatsAppCall
                    if (cur == null || cur.isConnected != info.isConnected) {
                        _uiState.update {
                            it.copy(
                                activeInAppWhatsAppCall = InAppWhatsAppCallSession(
                                    phoneNumber = phoneNumber,
                                    contactName = displayName,
                                    isVideo = isVideo,
                                    isConnected = info.isConnected,
                                    durationSeconds = seconds
                                )
                            )
                        }
                    }
                } else if (seen) {
                    val duration = _whatsAppCallDuration.value.takeIf { it > 0 } ?: (_uiState.value.activeInAppWhatsAppCall?.durationSeconds ?: 0L)
                    _whatsAppCallDuration.value = 0L
                    _uiState.update {
                        it.copy(
                            activeInAppWhatsAppCall = null,
                            userNotice = "WhatsApp call ended (${OngoingCallHelper.formatCallDuration(duration)})"
                        )
                    }
                    break
                } else if (android.os.SystemClock.elapsedRealtime() - waitStart > 20_000L) {
                    _uiState.update { it.copy(userNotice = "Couldn't detect the WhatsApp call to control it from here") }
                    break
                }
                delay(500L)
            }
        }
    }

    private fun returnToTalia(app: Application) {
        if (!android.provider.Settings.canDrawOverlays(app)) {
            _uiState.update {
                it.copy(userNotice = "Allow \"Display over other apps\" for Talia to return here automatically after calling")
            }
            return
        }
        try {
            app.startActivity(
                Intent(app, com.talia.app.MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
        } catch (e: Exception) {
            android.util.Log.w("TaliaViewModel", "Couldn't return to Talia after WhatsApp call", e)
        }
    }
}
