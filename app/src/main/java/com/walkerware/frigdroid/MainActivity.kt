package com.walkerware.frigdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.walkerware.frigdroid.data.EventItem
import com.walkerware.frigdroid.data.FrigateClient
import com.walkerware.frigdroid.data.FrigateRepository
import com.walkerware.frigdroid.ui.EventsScreen
import com.walkerware.frigdroid.ui.EventDetailScreen
import com.walkerware.frigdroid.ui.FrigDroidTheme
import com.walkerware.frigdroid.ui.LiveCameraScreen
import com.walkerware.frigdroid.ui.LiveScreen
import com.walkerware.frigdroid.ui.SettingsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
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
    var selectedEvent by remember { mutableStateOf<EventItem?>(null) }

    LaunchedEffect(Unit) {
        if (FrigateClient.settingsRepo.current().username.isNotEmpty()) {
            launch { FrigateRepository.login() }
        }
    }

    val source = liveSource
    val event = selectedEvent
    when {
        source != null -> LiveCameraScreen(source = source, onBack = { liveSource = null })
        event != null -> EventDetailScreen(event = event, onBack = { selectedEvent = null })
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
                )
                1 -> EventsScreen(
                    onOpenEvent = { selectedEvent = it },
                    onOpenSettings = { tab = 2 },
                    modifier = Modifier.padding(padding),
                )
                else -> SettingsScreen(modifier = Modifier.padding(padding))
            }
        }
    }
}
