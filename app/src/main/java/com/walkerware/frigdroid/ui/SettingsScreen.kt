package com.walkerware.frigdroid.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.walkerware.frigdroid.R
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrigateRepository
import com.walkerware.frigdroid.SuiteGrants
import com.walkerware.frigdroid.data.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onOpenGallery: () -> Unit = {}) {
    val initial = FrigateClient.settingsRepo.current()
    var url by remember { mutableStateOf(initial.url) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var lanHost by remember { mutableStateOf(FrigateClient.settingsRepo.lanHost) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val loggedIn by FrigateRepository.loggedIn.collectAsState()
    val customCameras by FrigateClient.settingsRepo.customCameras.collectAsState()
    val streams by FrigateRepository.streams.collectAsState()
    val sourceOrder by FrigateClient.settingsRepo.sourceOrder.collectAsState()
    val hiddenLive by FrigateClient.settingsRepo.hiddenLiveSources.collectAsState()
    var liveColumns by remember { mutableStateOf(FrigateClient.settingsRepo.liveColumns) }
    val keepScreenOn by FrigateClient.settingsRepo.keepScreenOn.collectAsState()
    var defaultMuted by remember { mutableStateOf(FrigateClient.settingsRepo.defaultMuted) }
    var hideLabels by remember { mutableStateOf(FrigateClient.settingsRepo.hideLiveLabels) }
    var customName by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val lines = customCameras.sortedBy { it.name.lowercase() }
                            .joinToString("\n") { "# ${it.name}\n${it.url}" }
                        context.contentResolver.openOutputStream(uri)?.use { it.write((lines + "\n").toByteArray()) }
                        true
                    }.getOrDefault(false)
                }
                Toast.makeText(context, if (ok) "Exported" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val count = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readLines() }
                            ?.let { FrigateClient.settingsRepo.importRtspLines(it) } ?: 0
                    }.getOrDefault(0)
                }
                Toast.makeText(
                    context,
                    if (count > 0) "Imported $count camera(s)" else "No new cameras found",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.tab_settings), style = MaterialTheme.typography.headlineMedium)
        OutlinedButton(
            onClick = {
                when {
                    !SuiteGrants.isInstalled(context) ->
                        Toast.makeText(context, "Install Shizuku first", Toast.LENGTH_LONG).show()
                    !SuiteGrants.isRunning() ->
                        Toast.makeText(context, "Shizuku server not running — open Shizuku to start it", Toast.LENGTH_LONG).show()
                    else -> {
                        val started = SuiteGrants.grantAll(context)
                        Toast.makeText(
                            context,
                            if (started) "Granting all Walker permissions…" else "Shizuku grant failed",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Grant all permissions (suite)") }
        UpdateCard()
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(R.string.settings_server_url)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text(stringResource(R.string.settings_username)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.settings_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = lanHost,
            onValueChange = { lanHost = it },
            label = { Text(stringResource(R.string.settings_lan_host)) },
            supportingText = { Text(stringResource(R.string.settings_lan_host_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.settings_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
                if (busy) return@Button
                busy = true
                status = null
                FrigateClient.settingsRepo.save(url, username, password)
                FrigateClient.settingsRepo.lanHost = lanHost
                scope.launch {
                    val ok = FrigateRepository.login()
                    busy = false
                    status = if (ok) null else "Login failed — check the URL and credentials"
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_save_connect))
        }
        status?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = onOpenGallery,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_gallery))
        }
        Text(
            stringResource(R.string.settings_gallery_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.settings_custom_cameras),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            stringResource(R.string.settings_custom_cameras_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        customCameras.forEach { cam ->
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cam.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        cam.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Switch(
                    checked = cam.name !in hiddenLive,
                    onCheckedChange = { shown ->
                        FrigateClient.settingsRepo.setLiveSourceHidden(cam.name, !shown)
                    },
                )
                androidx.compose.material3.TextButton(onClick = {
                    FrigateClient.settingsRepo.removeCustomCamera(cam.name)
                }) {
                    Text(stringResource(R.string.action_remove))
                }
            }
        }
        OutlinedTextField(
            value = customName,
            onValueChange = { customName = it },
            label = { Text(stringResource(R.string.settings_custom_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = customUrl,
            onValueChange = { customUrl = it },
            label = { Text(stringResource(R.string.settings_custom_url)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                FrigateClient.settingsRepo.addCustomCamera(customName, customUrl)
                customName = ""
                customUrl = ""
            },
            enabled = customName.isNotBlank() && customUrl.startsWith("rtsp://"),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_add_camera))
        }
        OutlinedButton(
            onClick = { importLauncher.launch(arrayOf("text/plain", "*/*")) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_import_rtsp))
        }
        OutlinedButton(
            onClick = { exportLauncher.launch("frigdroid-rtsp-feeds.txt") },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_export_rtsp))
        }
        Text(
            stringResource(R.string.settings_live_columns),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = liveColumns == 1,
                onClick = {
                    liveColumns = 1
                    FrigateClient.settingsRepo.liveColumns = 1
                },
                label = { Text(stringResource(R.string.live_grid_1col)) },
            )
            FilterChip(
                selected = liveColumns == 2,
                onClick = {
                    liveColumns = 2
                    FrigateClient.settingsRepo.liveColumns = 2
                },
                label = { Text(stringResource(R.string.live_grid_2col)) },
            )
        }
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_keep_screen_on), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = keepScreenOn,
                onCheckedChange = { FrigateClient.settingsRepo.setKeepScreenOn(it) },
            )
        }
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_default_muted), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = defaultMuted,
                onCheckedChange = {
                    defaultMuted = it
                    FrigateClient.settingsRepo.defaultMuted = it
                },
            )
        }
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_hide_labels), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
                checked = hideLabels,
                onCheckedChange = {
                    hideLabels = it
                    FrigateClient.settingsRepo.hideLiveLabels = it
                },
            )
        }
        Text(
            stringResource(R.string.settings_visible_cameras),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            stringResource(R.string.settings_visible_cameras_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val orderedStreams = FrigateClient.settingsRepo.orderedNames(streams, sourceOrder)
        orderedStreams.forEach { stream ->
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(stream, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.IconButton(
                    onClick = { FrigateClient.settingsRepo.moveSource(stream, true, orderedStreams) },
                ) {
                    Text("↑", style = MaterialTheme.typography.titleLarge)
                }
                androidx.compose.material3.IconButton(
                    onClick = { FrigateClient.settingsRepo.moveSource(stream, false, orderedStreams) },
                ) {
                    Text("↓", style = MaterialTheme.typography.titleLarge)
                }
                Switch(
                    checked = stream !in hiddenLive,
                    onCheckedChange = { shown ->
                        FrigateClient.settingsRepo.setLiveSourceHidden(stream, !shown)
                    },
                )
            }
        }
        if (loggedIn) {
            Text(stringResource(R.string.settings_connected), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(
                onClick = {
                    scope.launch {
                        FrigateRepository.logout()
                        status = null
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_logout))
            }
        }

        Spacer(Modifier.height(20.dp))
        val frigVersion = remember(context) { UpdateChecker.installedVersion(context) }
        val frigTagline = remember {
            val synonyms = listOf("awesome", "brilliant", "fantastic", "superb", "ace", "neat", "sweet", "stellar", "classy", "wonderful")
            "FrigDroid is really ${synonyms.random()}"
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text("FrigDroid v$frigVersion", style = MaterialTheme.typography.headlineMedium)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(frigTagline, style = MaterialTheme.typography.bodyMedium)
        }
        val infiniteTransition = rememberInfiniteTransition(label = "frig_about_rotation")
        val rotationDegrees by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 30000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "frig_about_cookie_rotation",
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(180.dp)
                    .graphicsLayer { rotationZ = rotationDegrees }
                    .clip(MaterialShapes.Cookie12Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                Image(
                    painter = androidx.compose.ui.res.painterResource(id = R.drawable.about_walker),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(180.dp)
                        .graphicsLayer { rotationZ = -rotationDegrees },
                )
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text("Developed by John Walker", style = MaterialTheme.typography.titleMedium)
        }
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/johnwalk61/walker-climate/releases")))
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Walker Climate")
            }
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/johnwalk61/walker-capsule/releases")))
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("Walker Capsule")
            }
        }
    }
}
