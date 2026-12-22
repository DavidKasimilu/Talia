package com.talia.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.talia.app.ui.theme.Sizing
import com.talia.app.ui.theme.Spacing

/*
 * Phase 2 · shared building blocks.
 * Every list screen (Calls, Contacts, Messages, Files…) uses these so the app feels like one product.
 */

/**
 * Pill search bar, 56dp high.
 *
 * Replaces the old `Surface + OutlinedTextField` combo, which rendered ~76dp tall because the
 * outlined field has its own padding and min-height.
 *
 * @param onLeadingClick when non-null the leading icon is a button (e.g. opens a menu); when null
 *        it is a plain decorative icon.
 */
@Composable
fun TaliaSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector = Icons.Filled.Search,
    leadingContentDescription: String? = null,
    onLeadingClick: (() -> Unit)? = null,
    inputTestTag: String? = null,
    leadingTestTag: String? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(Sizing.searchBarHeight),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerHigh
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.xs)
        ) {
            if (onLeadingClick != null) {
                IconButton(
                    onClick = onLeadingClick,
                    modifier = Modifier
                        .size(Sizing.minTouch)
                        .then(if (leadingTestTag != null) Modifier.testTag(leadingTestTag) else Modifier)
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = leadingContentDescription,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(Sizing.iconMd)
                    )
                }
            } else {
                Box(modifier = Modifier.size(Sizing.minTouch), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(Sizing.iconMd)
                    )
                }
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier)
                )
            }

            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(Sizing.minTouch)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(Sizing.iconMd - 4.dp)
                    )
                }
            }
            trailing()
        }
    }
}

/** Horizontally scrolling single-select filter chips (All / Missed / …). */
@Composable
fun <T> TaliaFilterChips(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.screenEdge),
    chipTag: ((T) -> String)? = null
) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        items(options, key = { it.second }) { (value, label) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                modifier = Modifier
                    .height(40.dp)
                    .semantics { this.selected = isSelected }
                    .then(if (chipTag != null) Modifier.testTag(chipTag(value)) else Modifier),
                shape = MaterialTheme.shapes.large,
                color = if (isSelected) colors.secondaryContainer else Color.Transparent,
                border = if (isSelected) null else BorderStroke(1.dp, colors.outlineVariant)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * List section title ("Today", "A", "Favorites").
 * Opaque background so it can be used inside `stickyHeader { }` without content showing through.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.background,
    horizontalPadding: Dp = Spacing.lg + Spacing.xs
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = horizontalPadding, vertical = Spacing.sm)
    )
}

/** Friendly "nothing here" placeholder. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xl, vertical = Spacing.xxxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(Spacing.md))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(Spacing.xs))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
