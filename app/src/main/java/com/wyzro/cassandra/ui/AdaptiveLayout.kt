package com.wyzro.cassandra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class WindowLayout {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

data class AdaptiveLayout(
    val width: Dp,
    val height: Dp,
    val window: WindowLayout,
    val pagePadding: Dp,
    val contentMaxWidth: Dp,
    val isLandscape: Boolean,
) {
    val isCompact: Boolean get() = window == WindowLayout.COMPACT
    val isMedium: Boolean get() = window == WindowLayout.MEDIUM
    val isExpanded: Boolean get() = window == WindowLayout.EXPANDED
}

@Composable
fun AdaptivePage(
    modifier: Modifier = Modifier,
    expandedMaxWidth: Dp = 720.dp,
    content: @Composable (AdaptiveLayout) -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val layout = when {
            maxWidth < 600.dp -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.COMPACT,
                pagePadding = if (maxWidth < 360.dp) 16.dp else 20.dp,
                contentMaxWidth = 680.dp,
                isLandscape = maxWidth > maxHeight,
            )
            maxWidth < 840.dp -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.MEDIUM,
                pagePadding = 24.dp,
                contentMaxWidth = 640.dp,
                isLandscape = maxWidth > maxHeight,
            )
            else -> AdaptiveLayout(
                width = maxWidth,
                height = maxHeight,
                window = WindowLayout.EXPANDED,
                pagePadding = 32.dp,
                contentMaxWidth = expandedMaxWidth,
                isLandscape = maxWidth > maxHeight,
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = layout.contentMaxWidth)
                    .fillMaxWidth(),
            ) {
                content(layout)
            }
        }
    }
}

/**
 * Height for a page top bar holding measured title text of
 * [textHeight]. The stock 64 dp bar clips a subtitle or a wrapped
 * title once the system font scale grows, so the bar grows with
 * the text instead of cropping it.
 */
internal fun pageTopBarHeight(textHeight: Dp): Dp =
    maxOf(64.dp, textHeight + 8.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageTopBar(
    title: String,
    subtitle: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    large: Boolean = false,
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    if (large) {
        LargeTopAppBar(
            title = { Text(title) },
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
        return
    }
    val density = LocalDensity.current
    val typography = MaterialTheme.typography
    // The title column is measured without a height limit inside
    // the bar, at the width left by the actual navigation icon and
    // actions, and the bar then grows to hold it. The estimate only
    // covers the first frame before that measurement lands, and
    // never shrinks below the last measured bar, so an in-place
    // title or subtitle change does not shrink then grow again.
    var textHeight by remember(title, subtitle) {
        mutableStateOf<Dp?>(null)
    }
    var lastBarHeight by remember { mutableStateOf<Dp?>(null) }
    val titleLine = typography.titleLarge.lineHeight.value
        .takeIf { it.isFinite() } ?: 28f
    val subtitleLine = typography.bodySmall.lineHeight.value
        .takeIf { it.isFinite() } ?: 16f
    val estimatedHeight = maxOf(
        pageTopBarHeight(
            ((titleLine + if (subtitle.isBlank()) 0f else subtitleLine) *
                density.fontScale).dp,
        ),
        lastBarHeight ?: 64.dp,
    )
    TopAppBar(
        title = {
            Box(modifier = Modifier.wrapContentHeight(unbounded = true)) {
                Column(
                    modifier = Modifier.onSizeChanged { size ->
                        val measured = with(density) { size.height.toDp() }
                        if (textHeight != measured) {
                            textHeight = measured
                            lastBarHeight = pageTopBarHeight(measured)
                        }
                    },
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        navigationIcon = navigationIcon,
        actions = actions,
        expandedHeight = textHeight?.let(::pageTopBarHeight)
            ?: estimatedHeight,
    )
}
