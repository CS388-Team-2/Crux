package com.climb.companion.ui.feed

// One card in the feed. Outdoor cards use photoUrl. Indoor cards use frames
data class FeedClimb(
    val uuid: String,
    val name: String,
    val grade: String,
    val angle: String,
    val areaName: String = "",
    val photoUrl: String = "",
    val angleDegrees: Int = 40,
    val frames: String = "",
    val outdoor: Boolean = false,
)
