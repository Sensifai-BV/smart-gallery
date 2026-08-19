package com.smartgallery.app.domain.categories

object AlbumTaxonomy {
    const val VIDEOS = "videos"
    const val PEOPLE = "people"
    const val ANIMALS = "animals"
    const val SCREENSHOTS = "screenshots"
    const val CHATS = "chats"
    const val DOCUMENTS = "documents"
    const val RECEIPTS = "receipts"
    const val IDS = "ids"
    const val CLASSROOM = "classroom"
    const val WHITEBOARD = "whiteboard"
    const val MEMES = "memes"
    const val FUN = "fun"
    const val FASHION = "fashion"
    const val FOOD = "food"
    const val VEHICLES = "vehicles"
    const val NATURE = "nature"
    const val ARCHITECTURE = "architecture"
    const val PLACES = "places"
    const val OTHER = "other"

    val ALL_ALBUMS = listOf(
        VIDEOS, PEOPLE, ANIMALS, SCREENSHOTS, CHATS, DOCUMENTS, RECEIPTS, IDS,
        CLASSROOM, WHITEBOARD, MEMES, FUN, FASHION, FOOD, VEHICLES, NATURE,
        ARCHITECTURE, PLACES, OTHER
    )
}
