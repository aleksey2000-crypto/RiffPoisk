package com.kinorif.app.data

data class Episode(
    val season: Int,
    val number: Int,
    val title: String,
    val streamUrl: String,
    val sourceData: String = ""
)

data class Movie(
    val id: String,
    val title: String,
    val year: String,
    val rating: String,
    val genre: String,
    val description: String,
    val posterUrl: String,
    val pageUrl: String = "",
    val streamUrl: String = "",
    val isSeries: Boolean = false,
    val seasonsCount: Int = 1,
    val episodesCount: Int = 1,
    val episodes: List<Episode> = emptyList()
)

data class DownloadedItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val posterUrl: String,
    val localPath: String,
    val isSeries: Boolean,
    val sizeMb: Long
)
