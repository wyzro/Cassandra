package com.wyzro.cassandra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Suppress("UNUSED_PARAMETER")
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

@Composable
fun SkeletonList(rows: Int = 4, modifier: Modifier = Modifier, reduceMotion: Boolean = false) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(Modifier.size(width = 92.dp, height = 56.dp), reduceMotion)
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f).height(56.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    SkeletonBlock(Modifier.fillMaxWidth(0.85f).height(16.dp), reduceMotion)
                    SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(13.dp), reduceMotion)
                }
            }
        }
    }
}
