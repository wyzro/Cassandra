package com.wyzro.cassandra.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    val isExpanded: Boolean get() = window == WindowLayout.EXPANDED
}

@Composable
fun AdaptivePage(
    modifier: Modifier = Modifier,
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
                contentMaxWidth = 720.dp,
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
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
        return
    }
    TopAppBar(
        title = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = navigationIcon,
        actions = actions,
    )
}
