package com.kzeng.zplus.ui.page.settings.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ContactSupport
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.kzeng.zplus.R
import com.kzeng.zplus.BuildConfig
import com.kzeng.zplus.ui.component.BackButton
import com.kzeng.zplus.ui.component.PreferenceItemLarge
import com.kzeng.zplus.ui.component.PreferenceSwitchWithDivider
import com.kzeng.zplus.util.manager.SettingsManager

private const val repoUrl = "https://github.com/kzeng/zplus"
private const val issueUrl = "$repoUrl/issues"
private const val authorGithubUrl = "https://github.com/kzeng"
private const val authorEmail = "zengkai001@gmail.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutPage(
    onNavigateBack: () -> Unit,
    onNavigateToUpdate: () -> Unit = {}
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        rememberTopAppBarState(),
        canScroll = { true }
    )
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    
    val unknownVersion = stringResource(R.string.unknown_version)
    val versionString = stringResource(R.string.version)
    val packageNameString = stringResource(R.string.package_name)
    val buildTypeString = stringResource(R.string.build_type)
    val debugBuildString = stringResource(R.string.debug_build)
    val releaseBuildString = stringResource(R.string.release_build)
    val projectAttribution = stringResource(R.string.project_attribution)
    
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (e: Exception) {
            unknownVersion
        }
    }
    
    val versionCode = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
        } catch (e: Exception) {
            0L
        }
    }
    
    val buildType = remember { if (BuildConfig.DEBUG) debugBuildString else releaseBuildString }
    
    val info = remember(versionName, versionCode, buildType, projectAttribution) {
        buildString {
            appendLine("Zplus")
            appendLine(projectAttribution)
            appendLine("Author: $authorGithubUrl")
            appendLine("Email: $authorEmail")
            appendLine("$versionString: $versionName ($versionCode)")
            appendLine("$packageNameString: ${context.packageName}")
            appendLine("$buildTypeString: $buildType")
        }
    }

    fun openUrl(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (e: Exception) {
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(text = stringResource(R.string.about)) },
                navigationIcon = { BackButton { onNavigateBack() } },
                scrollBehavior = scrollBehavior
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier.padding(paddingValues)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(R.drawable.zplus_logo),
                        contentDescription = stringResource(R.string.about_logo_description),
                        modifier = Modifier.size(240.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text(
                        text = "Zplus",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            item {
                PreferenceItemLarge(
                    title = stringResource(R.string.about_author_github),
                    description = authorGithubUrl,
                    icon = Icons.Outlined.Person
                ) { openUrl(authorGithubUrl) }
            }
            item {
                PreferenceItemLarge(
                    title = stringResource(R.string.about_author_email),
                    description = authorEmail,
                    icon = Icons.Outlined.Email
                ) { openUrl("mailto:$authorEmail") }
            }
            item {
                PreferenceItemLarge(
                    title = stringResource(R.string.project_homepage),
                    description = stringResource(R.string.project_homepage_desc),
                    icon = Icons.Outlined.Description
                ) { openUrl(repoUrl) }
            }
            
            item {
                PreferenceItemLarge(
                    title = stringResource(R.string.issue_feedback),
                    description = stringResource(R.string.issue_feedback_desc),
                    icon = Icons.AutoMirrored.Outlined.ContactSupport
                ) { openUrl(issueUrl) }
            }
            
            item {
                var autoUpdate by remember { mutableStateOf(SettingsManager.getAutoUpdate(context)) }
                PreferenceSwitchWithDivider(
                    title = stringResource(R.string.auto_check_update),
                    description = stringResource(R.string.check_for_updates_desc),
                    icon = if (autoUpdate) Icons.Outlined.Update else Icons.Outlined.UpdateDisabled,
                    isChecked = autoUpdate,
                    titleStyle = MaterialTheme.typography.titleLarge,
                    onChecked = {
                        autoUpdate = !autoUpdate
                        SettingsManager.setAutoUpdate(context, autoUpdate)
                    },
                    onClick = { onNavigateToUpdate() }
                )
            }
            
            item {
                PreferenceItemLarge(
                    title = stringResource(R.string.version),
                    description = versionName,
                    icon = Icons.Outlined.Info
                ) {
                    clipboard.setText(AnnotatedString(info))
                }
            }
        }
    }
}
