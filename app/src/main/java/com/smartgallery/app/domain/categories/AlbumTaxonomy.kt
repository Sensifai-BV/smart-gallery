package com.smartgallery.app.domain.categories

object AlbumTaxonomy {
    const val PEOPLE = "people"
    const val ANIMALS = "animals"
    const val VEHICLES = "vehicles"
    const val FOOD = "food"
    const val NATURE = "nature"
    const val TRAVEL = "travel"
    const val DOCUMENTS = "documents"
    const val SCREENSHOTS = "screenshots"
    const val WALLPAPERS = "wallpapers"
    const val MEMES = "memes"
    const val VIDEOS = "videos"
    const val PORTRAITS = "portraits"
    const val LANDSCAPES = "landscapes"
    const val CHATS = "chats"
    const val CLASSROOM = "classroom"
    const val FASHION = "fashion"

    val ALL_ALBUMS = listOf(
        PEOPLE, ANIMALS, VEHICLES, FOOD, NATURE, TRAVEL, DOCUMENTS, SCREENSHOTS,
        WALLPAPERS, MEMES, VIDEOS, PORTRAITS, LANDSCAPES, CHATS, CLASSROOM,
        FASHION
    )
}
