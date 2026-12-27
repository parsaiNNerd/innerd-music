package io.github.parsainnerd.musicplayer.ui

import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.parsainnerd.musicplayer.R
import io.github.parsainnerd.musicplayer.SongDetails
import io.github.parsainnerd.musicplayer.core.Song
import io.github.parsainnerd.musicplayer.readDetails
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DetailsDialog(song: Song, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val details by produceState<SongDetails?>(null, song) {
        value = withContext(Dispatchers.IO) { readDetails(context.applicationContext, song) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
        title = { Text(stringResource(R.string.details)) },
        text = {
            val read = details
            if (read == null) CircularProgressIndicator() else Values(song, read)
        },
    )
}

@Composable
private fun Values(song: Song, read: SongDetails) {
    val context = LocalContext.current
    val unknown = stringResource(R.string.unknown_value)
    val internal = stringResource(R.string.internal_storage)
    // Paths on other volumes start with the volume id.
    val onCard = Regex("^[0-9A-F]{4}-[0-9A-F]{4}(/.*)?$").matches(song.folderPath)
    val path = if (song.id < 0) {
        null
    } else {
        listOf(if (onCard) "" else internal, song.folderPath, song.fileName)
        .filter { it.isNotEmpty() }.joinToString("/")
    }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Field(R.string.sort_title, song.title)
        Field(R.string.sort_artist, song.artist.ifBlank { unknown })
        Field(R.string.album, song.album.ifBlank { unknown })
        Field(R.string.sort_duration, if (song.durationMs > 0) formatDuration(song.durationMs) else unknown)
        Field(R.string.format, read.format ?: unknown)
        Field(R.string.bitrate, read.bitrate?.let { stringResource(R.string.kbps, it / 1000) } ?: unknown)
        Field(R.string.sample_rate, read.sampleRate?.let { stringResource(R.string.hertz, it) } ?: unknown)
        Field(R.string.file_size, read.size?.let { Formatter.formatShortFileSize(context, it) } ?: unknown)
        Field(R.string.path, path ?: unknown)
        Field(R.string.sort_date, if (song.dateAdded > 0) formatDate(song.dateAdded) else unknown)
    }
}

/** Persian readers get the Persian calendar. */
private fun formatDate(seconds: Long): String {
    val locale = Locale.getDefault()
    val shown = if (locale.language == "fa") ULocale("fa_IR@calendar=persian") else ULocale.forLocale(locale)
    return SimpleDateFormat("d MMMM y", shown).format(Date(seconds * 1000))
}

@Composable
private fun Field(label: Int, value: String) {
    Column {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        Text(value, fontSize = 15.sp)
    }
}
