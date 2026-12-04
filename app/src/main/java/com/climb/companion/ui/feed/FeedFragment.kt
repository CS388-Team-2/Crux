package com.climb.companion.ui.feed

import android.content.Intent
import com.climb.companion.R
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.KilterCatalog
import com.climb.companion.data.KilterClimb
import com.climb.companion.data.KilterSort
import com.climb.companion.data.UserSession
import com.climb.companion.data.entity.Favorites
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButtonToggleGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FeedFragment : Fragment() {

    private val savesInFlight = mutableSetOf<String>()
    private val savedIds = mutableSetOf<String>()
    private val outdoorCards = mutableListOf<FeedClimb>()
    private val indoorCards = mutableListOf<FeedClimb>()
    private var indoorOffset = 0 //used to keep track of climbs in a page of kilter climbs
    private var indoorHasMore = true
    private var indoorLoading = false
    private var indoorFilterKey = ""
    private var indoorBoard: com.climb.companion.data.BoardLayout? = null
    private var feedAdapter: FeedClimbAdapter? = null
    private var feedList: RecyclerView? = null
    private var feedEmpty: TextView? = null
    private var modeToggle: MaterialButtonToggleGroup? = null
    private var outdoorMode = false
    private var outdoorLoading = false
    private var loadGeneration = 0
    private var outdoorSession: OutdoorFeedSession? = null

    // Reloads the indoor feed when the filter screen closes with a saved filter
    private val filterLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && !outdoorMode) {
            showIndoor()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_feed, container, false)
    }

    // Creates a filter button, indoor/outdoor toggle button, climb list, and empty state message
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<View>(R.id.filter_button).setOnClickListener {
            filterLauncher.launch(Intent(requireContext(), FilterActivity::class.java))
        }

        val toggle = view.findViewById<MaterialButtonToggleGroup>(R.id.feed_mode_toggle)
        modeToggle = toggle

        //uses preferences file to check if outdoor is selected, indoor by default
        //sets the toggle to outdoor if it is, indoor if it is not
        val startOutdoor = FeedModeStore.isOutdoor(requireContext())
        toggle.check(if (startOutdoor) R.id.outdoor_button else R.id.indoor_button)
        toggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || checkedId == View.NO_ID) return@addOnButtonCheckedListener
            val nextOutdoor = checkedId == R.id.outdoor_button
            if (nextOutdoor == outdoorMode) return@addOnButtonCheckedListener
            FeedModeStore.setOutdoor(requireContext(), nextOutdoor)
            showMode(nextOutdoor)
            if (nextOutdoor) showOutdoor() else showIndoor()
        }

        feedEmpty = view.findViewById(R.id.feed_empty)
        val list = view.findViewById<RecyclerView>(R.id.feed_list)
        feedList = list
        list.layoutManager = LinearLayoutManager(requireContext())
        PagerSnapHelper().attachToRecyclerView(list) //snaps to climbs when scrolling
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (outdoorMode) maybeLoadMoreOutdoor() else maybeLoadMoreIndoor()
            }
        })

        showMode(startOutdoor)
        if (outdoorMode) showOutdoor() else showIndoor()
    }

    // Toggle mode
    private fun showMode(outdoor: Boolean) {
        outdoorMode = outdoor
        val toggle = modeToggle ?: return
        val checkedId = if (outdoor) R.id.outdoor_button else R.id.indoor_button
        if (toggle.checkedButtonId != checkedId) {
            toggle.check(checkedId)
        }
    }

    //Shows outdoor feed page
    private fun showOutdoor() {
        //Hides message saying no outdoor climbs to show
        feedEmpty?.visibility = View.GONE
        if (outdoorCards.isNotEmpty()) {
            installOutdoorAdapter()
            feedList?.post { maybeLoadMoreOutdoor() }
            return
        }
        loadOutdoor(reset = true)
    }

    //Shows the indoor list again, or reloads it when the filter changed
    private fun showIndoor() {
        val appContext = requireContext().applicationContext
        val key = filterKey(appContext)
        feedEmpty?.visibility = View.GONE
        if (indoorCards.isNotEmpty() && key == indoorFilterKey) {
            installIndoorAdapter()
            feedList?.post { maybeLoadMoreIndoor() }
            return
        }
        indoorFilterKey = key
        loadIndoor(reset = true)
    }

    // Loads one page of indoor climbs from kilter.db
    // generations helps keep track of order of loaded climbs to prevent overwriting
    private fun loadIndoor(reset: Boolean) {
        // bails if a page is not being reset, has more climbs, or is loading already
        if (!reset && (indoorLoading || !indoorHasMore)) return

        // reset everything after filter change or reload of kilter climbs
        val list = feedList ?: return
        if (reset) {
            indoorCards.clear()
            indoorOffset = 0
            indoorHasMore = true
            feedAdapter = null
            list.adapter = null
            feedEmpty?.visibility = View.GONE
        }
        indoorLoading = true //set to loading in case another loadIndoor call is made

        // An older load ignores its result once a newer load has started
        val generation = ++loadGeneration
        outdoorLoading = false
        val offset = indoorOffset

        // starts coroutine to query board/page data and load
        viewLifecycleOwner.lifecycleScope.launch {
            val appContext = requireContext().applicationContext
            try {
                //Grabs IDs of saved climbs and filters from preference file
                val favoriteIds = loadSavedIds(appContext)
                val filter = FeedFilterStore.load(appContext)
                val loaded = withContext(Dispatchers.IO) {
                    // reads the hole positions once and reuses them
                    val board = indoorBoard ?: KilterCatalog.board(appContext)
                    //runs climb query
                    val page = KilterCatalog.page(
                        context = appContext,
                        minGrade = filter.minGrade,
                        maxGrade = filter.maxGrade,
                        angle = filter.angle,
                        sort = filter.kilterSort(),
                        hideSaved = filter.hideSaved,
                        savedIds = favoriteIds,
                        offset = offset,
                    )
                    //packages board and page results into a pair to reference later in main thread
                    //board is loaded.first, page is loaded.second
                    board to page
                }
                // Drop this result if the screen is gone or a newer load started
                if (!isAdded || generation != loadGeneration) return@launch

                indoorBoard = loaded.first // keeps hole layout for the adapter
                val page = loaded.second
                savedIds.clear()
                savedIds.addAll(favoriteIds) // cleared then saved to match the DB
                val more = page.climbs.map { it.toFeedClimb() }
                val wasEmpty = indoorCards.isEmpty()
                indoorCards.addAll(more)
                indoorOffset += page.climbs.size //moves forward however many climbs came back
                indoorHasMore = page.hasMore
                if (outdoorMode) return@launch
                //occurs on a first load from it being the first page or a reset
                if (wasEmpty || list.adapter == null) {
                    installIndoorAdapter()
                } else {
                    feedAdapter?.append(more) //later pages call append
                }
                feedEmpty?.text = "No climbs match these filters."
                feedEmpty?.visibility = if (indoorCards.isEmpty()) View.VISIBLE else View.GONE
                list.post { maybeLoadMoreIndoor() } //load more climbs if needed
            } catch (e: CancellationException) { //leaving tab cancels coroutine
                throw e
            } catch (e: Exception) { //any other issue throws this exception
                if (isAdded && !outdoorMode && indoorCards.isEmpty()) {
                    Toast.makeText(requireContext(), "Could not load climbs", Toast.LENGTH_SHORT).show()
                }
            } finally {
                //indoor loading is done and can be set to false
                if (generation == loadGeneration) indoorLoading = false
            }
        }
    }

    // Loads the next indoor page once the user is near the last card
    private fun maybeLoadMoreIndoor() {
        if (outdoorMode || indoorLoading || !indoorHasMore) return
        val list = feedList ?: return
        val layoutManager = list.layoutManager as? LinearLayoutManager ?: return //positions the cards

        // if the list is empty, make count 0 and return
        val count = list.adapter?.itemCount ?: 0
        if (count == 0) return

        //If the list isn't empty, load more climbs if you are at the second to last climb
        val last = layoutManager.findLastVisibleItemPosition()
        if (last >= count - 2) loadIndoor(reset = false)
    }

    // Puts the indoor cards into the list
    // Reuses adapter for each climb
    private fun installIndoorAdapter() {
        val list = feedList ?: return
        val adapter = FeedClimbAdapter(
            climbs = indoorCards.toList(),
            savedUuids = savedIds,
            onSaveClick = { climb -> toggleSave(climb) },
            onDetailsClick = { climb -> openRoute(climb) },
            board = indoorBoard,
        )
        feedAdapter = adapter
        list.adapter = adapter
    }

    // Loads one batch of outdoor climbs from OpenBeta
    private fun loadOutdoor(reset: Boolean) {
        if (!reset && outdoorLoading) return // bails if climbs are loading and it isn't reset
        val session = if (reset) {
            //create new outdoor feed session object on reset
            OutdoorFeedSession(OpenBetaClient()).also {
                outdoorSession = it //this is the new session
                outdoorCards.clear() //clears the list of outdoor climbs this fragment has loaded
            }
        } else {
            outdoorSession ?: return
        }
        if (!reset && !session.hasMore()) return
        outdoorLoading = true
        val generation = ++loadGeneration
        if (reset) {
            feedAdapter = null
            feedList?.adapter = null
            feedEmpty?.visibility = View.GONE
        }

        // This coroutine
        viewLifecycleOwner.lifecycleScope.launch {
            val appContext = requireContext().applicationContext
            try {
                // Tries up to 3 batches so one empty response does not leave the feed blank
                val cards = withContext(Dispatchers.IO) {
                    buildList {
                        var rounds = 0
                        while (isEmpty() && rounds < 3 && session.hasMore()) {
                            addAll(session.nextBatch())
                            rounds++
                        }
                    }
                }
                if (!isAdded || generation != loadGeneration) return@launch
                val more = cards.map { it.toFeedClimb() }
                val wasEmpty = outdoorCards.isEmpty()
                outdoorCards.addAll(more)
                if (!outdoorMode) return@launch

                //if outdoor cards are empty, reset saved and install outdoor adapter
                if (wasEmpty || feedList?.adapter == null) {
                    savedIds.clear()
                    savedIds.addAll(loadSavedIds(appContext))
                    if (!isAdded || generation != loadGeneration || !outdoorMode) return@launch
                    installOutdoorAdapter()
                } else {
                    feedAdapter?.append(more)
                }
                feedEmpty?.text = "No outdoor climbs to show."
                feedEmpty?.visibility = if (outdoorCards.isEmpty()) View.VISIBLE else View.GONE
                feedList?.post { maybeLoadMoreOutdoor() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded && outdoorMode && outdoorCards.isEmpty()) {
                    Toast.makeText(requireContext(), "Could not load outdoor climbs", Toast.LENGTH_SHORT).show()
                    feedEmpty?.text = "No outdoor climbs to show."
                    feedEmpty?.visibility = View.VISIBLE
                }
            } finally {
                if (generation == loadGeneration) outdoorLoading = false
            }
        }
    }

    // Loads the next outdoor batch once the user is near the last card
    private fun maybeLoadMoreOutdoor() {
        if (!outdoorMode || outdoorLoading) return
        val session = outdoorSession ?: return
        if (!session.hasMore()) return //won't load more as long as there are more climbs
        val list = feedList ?: return
        val layoutManager = list.layoutManager as? LinearLayoutManager ?: return

        // if the list is empty, make count 0 and return
        val count = list.adapter?.itemCount ?: 0
        if (count == 0) return

        //If the list isn't empty, load more climbs if you are at the second to last climb
        val last = layoutManager.findLastVisibleItemPosition()
        if (last >= count - 2) loadOutdoor(reset = false)
    }

    // Puts the outdoor cards into the list
    // Reuses adapter for each climb
    private fun installOutdoorAdapter() {
        val list = feedList ?: return
        val adapter = FeedClimbAdapter(
            climbs = outdoorCards.toList(),
            savedUuids = savedIds,
            onSaveClick = { climb -> toggleSave(climb) },
            onDetailsClick = { climb -> openRoute(climb) },
        )
        feedAdapter = adapter
        list.adapter = adapter
    }

    // Reads the signed-in user's saved climb ids from the Favorites table
    private suspend fun loadSavedIds(appContext: android.content.Context): Set<String> {
        val userId = UserSession.userId(appContext)
        if (userId <= 0L) return emptySet()
        return withContext(Dispatchers.IO) {
            AppDatabase.getInstance(appContext).appDao()
                .getFavorites(userId)
                .first()
                .map { it.boardID }
                .toSet()
        }
    }

    //Saves or unsaves one climb in the Favorites table
    private fun toggleSave(climb: FeedClimb) {
        // ignore a second tap while the first save is still running
        if (!savesInFlight.add(climb.uuid)) return
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                // in case user gets signed out while in the feed
                val userId = UserSession.userId(appContext)
                if (userId <= 0L) {
                    Toast.makeText(requireContext(), "Sign in to save climbs", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val dao = AppDatabase.getInstance(appContext).appDao()
                // Outdoor saves use -1 because those climbs have no board angel
                val angle = if (climb.outdoor) OUTDOOR_ANGLE else climb.angleDegrees
                //get saved from database in an IO thread
                val existing = withContext(Dispatchers.IO) {
                    dao.findFavorite(userId, climb.uuid, angle)
                }
                //If the climb isn't saved, insertFavorite will save it
                if (existing == null) {
                    withContext(Dispatchers.IO) {
                        dao.insertFavorite(
                            Favorites(
                                boardID = climb.uuid,
                                angle = angle,
                                uId = userId,
                                climbName = climb.name.takeIf { climb.outdoor },
                                grade = climb.grade.takeIf { climb.outdoor },
                                photoUrl = climb.photoUrl.takeIf { climb.outdoor },
                            )
                        )
                    }
                    savedIds.add(climb.uuid)
                    feedAdapter?.setSaved(climb.uuid, true)
                    if (!climb.outdoor && FeedFilterStore.load(appContext).hideSaved) {
                        indoorFilterKey = filterKey(appContext)
                        loadIndoor(reset = true)
                    }
                } else {
                    //the climb is already saved so deleteFavorite removes it
                    withContext(Dispatchers.IO) {
                        dao.deleteFavorites(existing.favoriteId)
                    }
                    savedIds.remove(climb.uuid)
                    feedAdapter?.setSaved(climb.uuid, false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAdded) {
                    Toast.makeText(requireContext(), "Could not save climb", Toast.LENGTH_SHORT).show()
                }
            } finally {
                savesInFlight.remove(climb.uuid)
            }
        }
    }

    // Opens the route screen for an indoor climb and sends climb id, angle, and name
    private fun openRoute(climb: FeedClimb) {
        if (climb.outdoor) return
        startActivity(
            Intent(requireContext(), RouteDetailActivity::class.java)
                .putExtra(RouteDetailActivity.EXTRA_UUID, climb.uuid)
                .putExtra(RouteDetailActivity.EXTRA_ANGLE, climb.angleDegrees)
                .putExtra(RouteDetailActivity.EXTRA_TITLE, climb.name)
        )
    }

    companion object {
        private const val OUTDOOR_ANGLE = -1

        // Builds one string from the current filter so a change can be detected
        private fun filterKey(context: android.content.Context): String {
            val filter = FeedFilterStore.load(context)
            return listOf(
                filter.minGrade,
                filter.maxGrade,
                filter.angle,
                filter.popularity,
                filter.hideSaved,
            ).joinToString("|")
        }
    }
}

// Turns a Kilter database row into a card the feed can show
private fun KilterClimb.toFeedClimb(): FeedClimb = FeedClimb(
    uuid = uuid,
    name = name,
    grade = grade,
    angle = "$angle°",
    angleDegrees = angle,
    frames = frames,
)

// Turns the filter's popularity choice into the sort kilter.db understands
internal fun FeedFilter.kilterSort(): KilterSort {
    if (popularity == FeedFilter.LEAST_CLIMBED) {
        return KilterSort.LEAST
    } else if (popularity == FeedFilter.TOP_CLIMBED) {
        return KilterSort.TOP
    } else if (popularity == FeedFilter.NEWEST) {
        return KilterSort.NEWEST
    } else {
        return KilterSort.MOST
    }
}

// Turns an OpenBeta climb into a card the feed can show
private fun OutdoorCard.toFeedClimb(): FeedClimb = FeedClimb(
    uuid = climbId,
    name = name,
    grade = grade,
    angle = "",
    areaName = areaName,
    photoUrl = photoUrl,
    outdoor = true,
)
