package com.smartgallery.app.domain.categories

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class TaxonomyAssets {
    private val context: Context?

    @Inject
    constructor(@ApplicationContext context: Context) {
        this.context = context
    }

    constructor() {
        this.context = null
    }

    private val json = Json { ignoreUnknownKeys = true }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val families: Map<String, List<String>> by lazy {
        context?.assets?.open("taxonomy/families.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val aliases: Map<String, List<String>> by lazy {
        context?.assets?.open("taxonomy/aliases.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val keyLabels: Map<String, Map<String, String>> by lazy {
        context?.assets?.open("taxonomy/key_labels.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val albumPrompts: Map<String, List<String>> by lazy {
        context?.assets?.open("taxonomy/album_prompts.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val albumTags: Map<String, List<String>> by lazy {
        context?.assets?.open("taxonomy/album_tags.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    open val objectPhrases: Map<String, List<String>> by lazy {
        context?.assets?.open("taxonomy/object_phrases.json")?.use { json.decodeFromStream(it) } ?: emptyMap()
    }
}
