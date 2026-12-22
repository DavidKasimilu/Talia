package com.talia.app.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Message
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.talia.app.ui.viewmodel.TaliaTab

private data class BarItem(
    val tab: TaliaTab,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

private val BarItems = listOf(
    BarItem(TaliaTab.CALLS, "Calls", Icons.Filled.Call, "nav_calls"),
    BarItem(TaliaTab.CONTACTS, "Contacts", Icons.Filled.Contacts, "nav_contacts"),
    BarItem(TaliaTab.MESSAGES, "Messages", Icons.Filled.Message, "nav_messages"),
    BarItem(TaliaTab.BROWSER, "Browser", Icons.Filled.Public, "nav_browser")
)

/**
 * Phase 4 · the app's primary navigation.
 *
 * Four destinations only (Material guidance is 3 to 5). The keypad is NOT a destination: it is a
 * floating button on Calls, so "Calls" stays highlighted while the keypad is open.
 *
 * Screens that are children of a destination keep it highlighted:
 *   KEYPAD -> Calls. SETTINGS highlights nothing.
 */
@Composable
fun TaliaBottomBar(
    currentTab: TaliaTab,
    missedCalls: Int,
    unreadSms: Int,
    onSelect: (TaliaTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val selectedTab: TaliaTab? = when (currentTab) {
        TaliaTab.CALLS, TaliaTab.KEYPAD -> TaliaTab.CALLS
        TaliaTab.CONTACTS -> TaliaTab.CONTACTS
        TaliaTab.MESSAGES -> TaliaTab.MESSAGES
        TaliaTab.BROWSER -> TaliaTab.BROWSER
        else -> null
    }

    NavigationBar(
        modifier = modifier,
        containerColor = colors.surfaceContainer,
        tonalElevation = 0.dp,
        // The parent Scaffold already pads for the system navigation bar; don't pad twice.
        windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
    ) {
        BarItems.forEach { item ->
            val badge = when (item.tab) {
                TaliaTab.CALLS -> missedCalls
                TaliaTab.MESSAGES -> unreadSms
                else -> 0
            }
            NavigationBarItem(
                selected = selectedTab == item.tab,
                onClick = { onSelect(item.tab) },
                icon = {
                    BadgedBox(
                        badge = {
                            if (badge > 0) {
                                Badge(
                                    modifier = Modifier.semantics {
                                        contentDescription = "$badge new"
                                    }
                                ) {
                                    Text(if (badge > 99) "99+" else badge.toString())
                                }
                            }
                        }
                    ) {
                        // The label below names the destination, so the icon is decorative.
                        Icon(imageVector = item.icon, contentDescription = null)
                    }
                },
                label = { Text(item.label, style = MaterialTheme.typography.labelMedium) },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = colors.secondaryContainer,
                    selectedIconColor = colors.onSecondaryContainer,
                    selectedTextColor = colors.onSurface,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant
                ),
                modifier = Modifier.testTag(item.tag)
            )
        }
    }
}
