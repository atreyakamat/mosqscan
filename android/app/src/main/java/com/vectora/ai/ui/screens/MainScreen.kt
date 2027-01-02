package com.vectora.ai.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vectora.ai.R
import com.vectora.ai.data.local.db.SubmissionDao
import com.vectora.ai.data.remote.ServerClientManager

private enum class Tab(val label: String, val icon: ImageVector) {
    Scan("Scan", Icons.Default.CenterFocusStrong),
    History("History", Icons.Default.History),
    Guide("Guide", Icons.Default.MenuBook)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    submissionDao: SubmissionDao,
    serverClientManager: ServerClientManager,
    onNavigateToAdultCapture: () -> Unit,
    onNavigateToLarvaeCapture: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onSelectSubmission: (String) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Scan) }

    Scaffold(
        topBar = {
            // History and Guide draw their own headings.
            if (tab == Tab.Scan) TopAppBar(
                title = { Text("Vectora AI", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it,
                        onClick = { tab = it },
                        icon = { Icon(it.icon, contentDescription = null) },
                        label = { Text(it.label) }
                    )
                }
            }
        }
    ) { padding ->
        val content = Modifier.padding(padding).consumeWindowInsets(padding)
        when (tab) {
            Tab.Scan -> ScanTab(serverClientManager, onNavigateToAdultCapture, onNavigateToLarvaeCapture, content)
            Tab.History -> Box(content) {
                HistoryScreen(submissionDao = submissionDao, onBack = null, onSelectSubmission = onSelectSubmission)
            }
            Tab.Guide -> GuideScreen(content)
        }
    }
}

@Composable
private fun ScanTab(
    serverClientManager: ServerClientManager,
    onAdult: () -> Unit,
    onLarvae: () -> Unit,
    modifier: Modifier
) {
    var online by remember { mutableStateOf<Boolean?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        online = null
        online = serverClientManager.checkHealth().isSuccess
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text("What did you find?", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Community mosquito surveillance", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        AssistChip(
            onClick = { attempt++ },
            label = {
                Text(
                    when (online) {
                        true -> "Server connected"
                        false -> "Server offline · tap to retry"
                        null -> "Checking server…"
                    }
                )
            },
            leadingIcon = {
                Icon(
                    if (online == false) Icons.Default.CloudOff else Icons.Default.CloudDone,
                    contentDescription = null,
                    tint = if (online == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(AssistChipDefaults.IconSize)
                )
            }
        )

        PhotoAction(
            image = R.drawable.specimen_anopheles,
            title = "Adult mosquito",
            subtitle = "Photograph a swatted mosquito to get its genus",
            icon = Icons.Default.PhotoCamera,
            onClick = onAdult
        )
        PhotoAction(
            image = null,
            title = "Larvae",
            subtitle = "Record 1–5 seconds of water. Research model",
            icon = Icons.Default.Videocam,
            onClick = onLarvae
        )
    }
}

@Composable
private fun PhotoAction(image: Int?, title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().height(200.dp)
    ) {
        Box(Modifier.fillMaxSize()) {
            if (image != null) {
                Image(
                    painter = painterResource(image),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // No openly licensed larva photo is bundled, so this card uses a water gradient.
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(Color(0xFF67E8F9), Color(0xFF0F766E)))
                    )
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6042F2E))
                )
            )
            Row(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.width(12.dp))
                FilledIconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
                    Icon(icon, contentDescription = title)
                }
            }
        }
    }
}
