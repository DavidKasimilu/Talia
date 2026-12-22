package com.talia.app.ui.theme

import androidx.compose.ui.unit.dp

/** 4-pt spacing scale. Use these instead of ad-hoc `.padding(13.dp)` values. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp      // standard screen edge padding
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp

    /** Horizontal padding every full-width screen/list uses. */
    val screenEdge = lg
    /** Gap between stacked list cards. */
    val listGap = 2.dp
}

/** Component sizes. */
object Sizing {
    /** Minimum touch target (Material + WCAG). Every tappable thing is at least this big. */
    val minTouch = 48.dp

    val iconSm = 18.dp
    val iconMd = 24.dp
    val iconLg = 32.dp

    val avatarSm = 40.dp
    val avatarMd = 46.dp
    val avatarLg = 56.dp
    val avatarXl = 96.dp

    val searchBarHeight = 56.dp
    val bottomBarHeight = 80.dp
    val chipHeight = 32.dp
}
