package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.LyricsMode
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.OptionTextField

/**
 * Music metadata for audio downloads: lyrics mode plus the title,
 * artist, album, and cover art written into the finished file.
 * Blank fields keep the values from the source; the probed title and
 * uploader show as placeholders so the override stays visible.
 */
@Composable
internal fun MusicOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata? = null,
) {
    val lyricsLabels = mapOf(
        LyricsMode.OFF to stringResource(R.string.music_lyrics_off),
        LyricsMode.EMBED to stringResource(R.string.music_lyrics_embed),
        LyricsMode.SIDECAR to stringResource(R.string.music_lyrics_sidecar),
        LyricsMode.BOTH to stringResource(R.string.music_lyrics_both),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.music_section),
            style = MaterialTheme.typography.titleMedium,
        )
        DropdownField(
            label = stringResource(R.string.music_lyrics),
            info = FeatureInfo(
                title = stringResource(R.string.info_lyrics_title),
                body = stringResource(R.string.info_lyrics_body),
            ),
            value = options.lyricsMode,
            options = LyricsMode.entries,
            optionLabel = { lyricsLabels.getValue(it) },
            onValueChange = { onOptionsChange(options.copy(lyricsMode = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.music_title),
            value = options.metadataTitle,
            onValueChange = { onOptionsChange(options.copy(metadataTitle = it)) },
            autoCorrectEnabled = true,
            placeholder = metadata?.title.orEmpty(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = stringResource(R.string.music_artist),
                value = options.metadataArtist,
                onValueChange = {
                    onOptionsChange(options.copy(metadataArtist = it))
                },
                placeholder = metadata?.uploader.orEmpty(),
                autoCorrectEnabled = true,
                modifier = Modifier.weight(1f),
            )
            OptionTextField(
                label = stringResource(R.string.music_album),
                value = options.metadataAlbum,
                onValueChange = {
                    onOptionsChange(options.copy(metadataAlbum = it))
                },
                autoCorrectEnabled = true,
                modifier = Modifier.weight(1f),
            )
        }
        val coverInvalid = options.coverArtUrl.isNotBlank() &&
            !Urls.isValidCoverArtUrl(options.coverArtUrl)
        OptionTextField(
            label = stringResource(R.string.music_cover_url),
            value = options.coverArtUrl,
            onValueChange = { onOptionsChange(options.copy(coverArtUrl = it)) },
            placeholder = "https://",
            supportingText = if (coverInvalid) {
                stringResource(R.string.music_cover_url_invalid)
            } else {
                ""
            },
            isError = coverInvalid,
            keyboardType = KeyboardType.Uri,
        )
    }
}
