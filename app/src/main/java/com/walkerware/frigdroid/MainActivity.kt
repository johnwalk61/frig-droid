package com.walkerware.frigdroid

import android.Manifest
import android.app.Activity
import android.view.WindowManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.walkerware.frigdroid.data.EventItem
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrigateRepository
import com.walkerware.frigdroid.ui.EventsScreen
import com.walkerware.frigdroid.ui.GalleryScreen
import com.walkerware.frigdroid.ui.EventDetailScreen
import com.walkerware.frigdroid.ui.FrigDroidTheme
import com.walkerware.frigdroid.ui.LiveCameraScreen
import com.walkerware.frigdroid.ui.LiveScreen
import com.walkerware.frigdroid.ui.QuadViewScreen
import com.walkerware.frigdroid.ui.RecordingsScreen
import com.walkerware.frigdroid.ui.SettingsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        SuiteGrants.ensureListener(this)
        SuiteGrants.onDone = {
            Toast.makeText(this, "All Walker permissions granted", Toast.LENGTH_SHORT).show()
        }
        setContent {
            FrigDroidTheme {
                Root()
            }
        }
    }
}

@Composable
private fun Root() {
    var tab by remember { mutableIntStateOf(if (FrigateClient.settingsRepo.current().username.isEmpty()) 2 else 0) }
    var liveSource by remember { mutableStateOf<com.walkerware.frigdroid.data.LiveSource?>(null) }
    var selectedEventIndex by remember { mutableIntStateOf(-1) }
    var eventList by remember { mutableStateOf<List<EventItem>>(emptyList()) }
    var showQuad by remember { mutableStateOf(false) }
    var recordingsCamera by remember { mutableStateOf<String?>(null) }
    var showGallery by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (FrigateClient.settingsRepo.current().username.isNotEmpty()) {
            launch { FrigateRepository.login() }
        }
    }

    // Android 17 (target SDK 37) blocks local-network access until granted.
    // Offer the Shizuku suite grant first; the system dialog is the fallback.
    val context = LocalContext.current
    var localNetworkGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 37 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
        )
    }
    var showLocalNetworkPrompt by remember { mutableStateOf(false) }
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        localNetworkGranted = granted
        if (granted) showLocalNetworkPrompt = false
    }
    LaunchedEffect(Unit) {
        if (!localNetworkGranted) showLocalNetworkPrompt = true
    }
    if (showLocalNetworkPrompt && !localNetworkGranted) {
        AlertDialog(
            onDismissRequest = { showLocalNetworkPrompt = false },
            title = { Text("Local network permission") },
            text = {
                Text("Android 17 blocks access to your Frigate server on the local network until this permission is granted. You can grant it for the whole Walker suite through Shizuku, or allow it manually.")
            },
            confirmButton = {
                TextButton(onClick = {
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
                            showLocalNetworkPrompt = false
                        }
                    }
                }) { Text("Grant via Shizuku") }
            },
            dismissButton = {
                TextButton(onClick = {
                    localNetworkLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                }) { Text("Allow manually") }
            },
        )
    }

    val keepScreenOn by FrigateClient.settingsRepo.keepScreenOn.collectAsState()
    val activity = LocalContext.current as? Activity
    LaunchedEffect(keepScreenOn) {
        val window = activity?.window ?: return@LaunchedEffect
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val source = liveSource
    val event = eventList.getOrNull(selectedEventIndex)
    when {
        recordingsCamera != null -> RecordingsScreen(
            camera = recordingsCamera!!,
            onBack = { recordingsCamera = null },
        )
        source != null -> LiveCameraScreen(
            source = source,
            onBack = { liveSource = null },
            onOpenRecordings = { recordingsCamera = it },
        )
        showGallery -> GalleryScreen(onBack = { showGallery = false })
        showQuad -> QuadViewScreen(
            onBack = { showQuad = false },
            onOpenCamera = {
                liveSource = it
                showQuad = false
            },
        )
        event != null -> EventDetailScreen(
            event = event,
            onBack = { selectedEventIndex = -1 },
            onPrev = if (selectedEventIndex > 0) ({ selectedEventIndex-- }) else null,
            onNext = if (selectedEventIndex in 0 until eventList.lastIndex) ({ selectedEventIndex++ }) else null,
        )
        else -> Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(painterResource(R.drawable.rounded_photo_camera_24), contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_live)) },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(painterResource(R.drawable.rounded_history_24), contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_events)) },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(painterResource(R.drawable.rounded_settings_24), contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_settings)) },
                    )
                }
            },
        ) { padding ->
            when (tab) {
                0 -> LiveScreen(
                    onOpenCamera = { liveSource = it },
                    onOpenSettings = { tab = 2 },
                    modifier = Modifier.padding(padding),
                    onOpenQuad = { showQuad = true },
                )
                1 -> EventsScreen(
                    onOpenEvent = { index, list ->
                        eventList = list
                        selectedEventIndex = index
                    },
                    onOpenSettings = { tab = 2 },
                    modifier = Modifier.padding(padding),
                )
                else -> SettingsScreen(modifier = Modifier.padding(padding), onOpenGallery = { showGallery = true })
            }
        }
    }
}
