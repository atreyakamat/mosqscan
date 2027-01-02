package com.vectora.ai.ui.components

import androidx.annotation.DrawableRes
import com.vectora.ai.R

/** Reference notes for the three vector genera the app targets. */
data class Species(
    val genus: String,
    val scientificName: String,
    @DrawableRes val image: Int,
    val tagline: String,
    val adult: String,
    val larva: String,
    val breeding: String,
    val diseases: String
)

val SpeciesGuide = listOf(
    Species(
        genus = "Aedes",
        scientificName = "Aedes aegypti",
        image = R.drawable.specimen_aedes,
        tagline = "Day biter, black and white markings",
        adult = "Dark body with white bands on the legs and a lyre-shaped mark on the thorax.",
        larva = "Short, stout siphon with one hair tuft. Hangs at an angle from the surface.",
        breeding = "Small clean water containers: tyres, pots, coolers, tanks.",
        diseases = "Dengue, chikungunya, Zika"
    ),
    Species(
        genus = "Anopheles",
        scientificName = "Anopheles stephensi",
        image = R.drawable.specimen_anopheles,
        tagline = "Rests tilted, urban malaria vector",
        adult = "Spotted wings, long palps. Rests with the abdomen pointing up at an angle.",
        larva = "No siphon. Lies flat, parallel to the water surface.",
        breeding = "Overhead tanks, wells, construction-site water.",
        diseases = "Malaria"
    ),
    Species(
        genus = "Culex",
        scientificName = "Culex quinquefasciatus",
        image = R.drawable.specimen_culex,
        tagline = "Night biter, plain brown",
        adult = "Brown body with pale bands on the abdomen and unmarked legs. Rests level.",
        larva = "Long, slender siphon with several hair tufts. Hangs head down.",
        breeding = "Stagnant, polluted water: drains, septic tanks, ditches.",
        diseases = "Lymphatic filariasis, West Nile, Japanese encephalitis (related Culex species)"
    )
)

fun speciesFor(genus: String?): Species? =
    SpeciesGuide.firstOrNull { it.genus.equals(genus, ignoreCase = true) }

const val SPECIMEN_CREDIT =
    "Specimen photos: Pise et al., Mendeley Data 10.17632/88s6fvgg2p.4, CC BY 4.0 (cropped and sharpened)."
