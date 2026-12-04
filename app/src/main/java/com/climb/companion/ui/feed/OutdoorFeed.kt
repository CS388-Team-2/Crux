package com.climb.companion.ui.feed

import kotlin.math.sqrt
import kotlin.random.Random

// OpenBeta tag type 0 means the tag points at a climb, not an area
const val CLIMB_TAG = 0

// One tag on a photo: a climb or the area the photo was taken in
data class EntityTag(
    val type: Int,
    val targetId: String,
    val climbName: String,
    val areaName: String,
)

// One state (or other area) and how many photos OpenBeta has for it
data class OutdoorArea(
    val uuid: String,
    val name: String,
    val photoCount: Int,
)

// One photo, the cursor used to ask for the next page, and the tags on that photo
data class TaggedPhoto(
    val cursor: String,
    val mediaUrl: String,
    val tags: List<EntityTag>,
)

// One page of photos from OpenBeta
data class PhotoPage(
    val hasNextPage: Boolean,
    val photos: List<TaggedPhoto>,
)

// Rope grade (yds) and boulder grade (vscale) for one climb. Either can be missing
data class GradePair(
    val yds: String?,
    val vscale: String?,
)

// One outdoor climb ready to show as a feed card
data class OutdoorCard(
    val climbId: String,
    val name: String,
    val grade: String,
    val areaName: String,
    val photoUrl: String,
)

// The calls a feed session makes. OpenBetaClient is the real source
interface OutdoorSource {
    fun loadStates(): List<OutdoorArea>
    fun photos(areaUuid: String, after: String?): PhotoPage
    fun grades(climbIds: List<String>): Map<String, GradePair>
}

// The first tag that points at a climb. Area tags are skipped
fun firstClimbTag(tags: List<EntityTag>): EntityTag? =
    tags.firstOrNull { it.type == CLIMB_TAG && it.targetId.isNotBlank() }

// Prefers the rope grade, then the boulder grade
fun chooseGrade(yds: String?, vscale: String?): String {
    val rope = yds?.trim().orEmpty()
    if (rope.isNotEmpty()) return rope
    val boulder = vscale?.trim().orEmpty()
    if (boulder.isNotEmpty()) return boulder
    return "Ungraded"
}

// Turns a relative OpenBeta path into a full photo URL
fun mediaUrl(path: String): String {
    val trimmed = path.trim()
    if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) return trimmed
    val suffix = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    return "https://media.openbeta.io$suffix"
}

// The cursor for the next page, or null when this page is the last
fun nextCursor(cursors: List<String>, hasNextPage: Boolean): String? {
    if (!hasNextPage) return null
    return cursors.lastOrNull()?.takeIf { it.isNotBlank() }
}

// Picks a state at random. A state with more photos is more likely, but the
// square root keeps a huge state from winning almost every roll
fun pickState(states: List<OutdoorArea>, roll: Double): OutdoorArea? {
    val usable = states.filter { it.photoCount > 0 }
    if (usable.isEmpty()) return null
    val weights = usable.map { sqrt(it.photoCount.toDouble()) }
    val total = weights.sum()
    if (total <= 0.0) return null
    // Walk the weights until the roll falls inside one state's share
    var left = roll.coerceIn(0.0, 1.0) * total
    for (index in usable.indices) {
        left -= weights[index]
        if (left < 0.0) return usable[index]
    }
    return usable.last()
}

// Walks states and photo pages until it has a handful of new climb cards
class OutdoorFeedSession(
    private val source: OutdoorSource,
    private val random: Random = Random.Default,
    private val handful: Int = 6,
    private val maxPages: Int = 8,
) {
    private var states: List<OutdoorArea> = emptyList()
    private var statesLoaded = false
    private val cursors = mutableMapOf<String, String?>()
    private val exhausted = mutableSetOf<String>()
    private val seenPhotos = mutableSetOf<String>()
    private val seenClimbs = mutableSetOf<String>()

    // True until every state with photos has been paged through
    fun hasMore(): Boolean = !statesLoaded || exhausted.size < states.size

    // Collects up to a handful of cards, and stops after maxPages of photos
    fun nextBatch(): List<OutdoorCard> {
        ensureStates()
        val collected = mutableListOf<OutdoorCard>()
        var pages = 0
        while (collected.size < handful && pages < maxPages && hasMore()) {
            val page = try {
                fetchOnePage()
            } catch (e: java.util.concurrent.CancellationException) {
                // A cancelled load has to keep cancelling
                throw e
            } catch (e: Exception) {
                // Any other error returns the cards already collected, if there are some
                if (collected.isEmpty()) throw e
                return collected
            }
            pages++
            if (page == null) break
            collected.addAll(page)
        }
        return collected
    }

    // Loads the state list once per session
    private fun ensureStates() {
        if (statesLoaded) return
        states = source.loadStates().filter { it.uuid.isNotBlank() && it.photoCount > 0 }
        statesLoaded = true
    }

    // One page from one state, turned into cards with grades filled in
    private fun fetchOnePage(): List<OutdoorCard>? {
        val available = states.filter { it.uuid !in exhausted }
        val state = pickState(available, random.nextDouble()) ?: return null
        val after = cursors[state.uuid]
        val page = source.photos(state.uuid, after)
        val next = nextCursor(page.photos.map { it.cursor }, page.hasNextPage)
        // A missing or repeated cursor means this state has no further page
        if (next == null || next == after) {
            exhausted.add(state.uuid)
        } else {
            cursors[state.uuid] = next
        }

        val pending = mutableListOf<OutdoorCard>()
        for (photo in page.photos) {
            val tag = firstClimbTag(photo.tags) ?: continue
            val url = mediaUrl(photo.mediaUrl)
            // Skip a photo or climb that already became a card in this session
            if (url.isBlank() || url in seenPhotos || tag.targetId in seenClimbs) continue
            seenPhotos.add(url)
            seenClimbs.add(tag.targetId)
            pending.add(
                OutdoorCard(
                    climbId = tag.targetId,
                    name = tag.climbName.ifBlank { "Climb" },
                    grade = "",
                    areaName = tag.areaName,
                    photoUrl = url,
                )
            )
        }
        if (pending.isEmpty()) return emptyList()
        // Grades are a second request, once the climb ids are known
        val grades = source.grades(pending.map { it.climbId })
        // Shuffle so one state's photos are not always in API order
        return pending.map { card ->
            val pair = grades[card.climbId]
            card.copy(grade = chooseGrade(pair?.yds, pair?.vscale))
        }.shuffled(random)
    }
}
