package com.smartgallery.app.domain.categories

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaxonomyAssets @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { ignoreUnknownKeys = true }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    val families: Map<String, List<String>> by lazy {
        context.assets.open("taxonomy/families.json").use { json.decodeFromStream(it) }
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    val aliases: Map<String, List<String>> by lazy {
        context.assets.open("taxonomy/aliases.json").use { json.decodeFromStream(it) }
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    val keyLabels: Map<String, Map<String, String>> by lazy {
        context.assets.open("taxonomy/key_labels.json").use { json.decodeFromStream(it) }
    }
}
