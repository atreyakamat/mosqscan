package com.vectora.ai.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vectora.ai.ui.components.SPECIMEN_CREDIT
import com.vectora.ai.ui.components.Species
import com.vectora.ai.ui.components.SpeciesGuide

@Composable
fun GuideScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Species guide", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        items(SpeciesGuide, key = { it.genus }) { SpeciesCard(it) }
        item {
            Text(
                SPECIMEN_CREDIT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SpeciesCard(species: Species) {
    ElevatedCard(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Image(
            painter = painterResource(species.image),
            contentDescription = "${species.scientificName} specimen",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(220.dp)
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(species.scientificName, style = MaterialTheme.typography.titleLarge, fontStyle = FontStyle.Italic)
            Text(species.tagline, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            Fact("Adult", species.adult)
            Fact("Larva", species.larva)
            Fact("Breeds in", species.breeding)
            Fact("Spreads", species.diseases)
        }
    }
}

@Composable
private fun Fact(title: String, body: String) {
    Column {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}
