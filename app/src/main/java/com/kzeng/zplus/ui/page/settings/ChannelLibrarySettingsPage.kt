package com.kzeng.zplus.ui.page.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kzeng.zplus.R
import com.kzeng.zplus.ui.component.BackButton
import com.kzeng.zplus.ui.component.SearchBar
import com.kzeng.zplus.util.manager.ChannelLibraryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private const val DEFAULT_PLAYLIST_SOURCE = "https://iptv-org.github.io/iptv/index.m3u"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelLibrarySettingsPage(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ChannelLibraryManager.state.collectAsState()
    var sourceInput by remember(state.source) {
        mutableStateOf(state.source.ifBlank { DEFAULT_PLAYLIST_SOURCE })
    }
    var isBackingUpFavorites by remember { mutableStateOf(false) }
    var showImportWarning by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { ChannelLibraryManager.load(context) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Some document providers grant a temporary read permission only.
            }
            sourceInput = it.toString()
            scope.launch { ChannelLibraryManager.sync(context, sourceInput) }
        }
    }

    val favoritesExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) {
            isBackingUpFavorites = false
        } else {
            scope.launch {
                val result = runCatching {
                    val content = withContext(Dispatchers.IO) {
                        ChannelLibraryManager.exportFavoritesJson(context)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(content.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open selected file")
                    }
                }
                isBackingUpFavorites = false
                Toast.makeText(
                    context,
                    if (result.isSuccess) R.string.favorites_exported else R.string.favorites_backup_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val favoritesImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            isBackingUpFavorites = false
        } else {
            scope.launch {
                val result = runCatching {
                    val content = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: error("Cannot open selected file")
                    }
                    ChannelLibraryManager.importFavoritesJson(context, content)
                }
                isBackingUpFavorites = false
                val message = result.fold(
                    onSuccess = { context.getString(R.string.favorites_imported, it) },
                    onFailure = { context.getString(R.string.favorites_backup_failed) }
                )
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    if (showImportWarning) {
        AlertDialog(
            onDismissRequest = { showImportWarning = false },
            title = { Text(stringResource(R.string.import_favorites)) },
            text = { Text(stringResource(R.string.favorites_import_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    showImportWarning = false
                    isBackingUpFavorites = true
                    favoritesImportPicker.launch(arrayOf("application/json", "text/json", "*/*"))
                }) { Text(stringResource(R.string.import_favorites)) }
            },
            dismissButton = {
                TextButton(onClick = { showImportWarning = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.channel_library_settings)) },
                navigationIcon = { BackButton(onNavigateBack) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SearchBar(
                text = sourceInput,
                placeholderText = stringResource(R.string.playlist_source),
                onValueChange = { sourceInput = it },
                leadingIcon = Icons.Outlined.Link,
                autoFocus = false,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { scope.launch { ChannelLibraryManager.sync(context, sourceInput) } }, enabled = !state.loading) {
                    if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else androidx.compose.material3.Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Text(stringResource(R.string.sync_playlist), Modifier.padding(start = 8.dp))
                }
                TextButton(onClick = { filePicker.launch(arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "*/*")) }) {
                    androidx.compose.material3.Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                    Text(stringResource(R.string.import_m3u), Modifier.padding(start = 6.dp))
                }
            }
            Text(
                text = stringResource(R.string.favorites_backup_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !isBackingUpFavorites,
                    onClick = {
                        isBackingUpFavorites = true
                        favoritesExportPicker.launch("zplus-favorites.json")
                    }
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_favorites), maxLines = 1)
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = !isBackingUpFavorites,
                    onClick = { showImportWarning = true }
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.import_favorites), maxLines = 1)
                }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.lastSync > 0) {
                Text(
                    text = stringResource(
                        R.string.playlist_sync_status,
                        state.channels.count { it.available },
                        DateFormat.getDateTimeInstance().format(Date(state.lastSync))
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
