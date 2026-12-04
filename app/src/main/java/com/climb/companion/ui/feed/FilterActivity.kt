package com.climb.companion.ui.feed

import android.os.Bundle
import android.widget.Button
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.climb.companion.R
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.KilterCatalog
import com.climb.companion.data.KilterSort
import com.climb.companion.data.UserSession
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.RangeSlider
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The indoor filter screen. Saving the filter closes this screen and reloads the feed
class FilterActivity : AppCompatActivity() {

    private lateinit var gradeLabel: TextView
    private lateinit var gradeSlider: RangeSlider
    private lateinit var angleToggle: MaterialButtonToggleGroup
    private lateinit var popularityGroup: RadioGroup
    private lateinit var hideSavedSwitch: SwitchMaterial
    private lateinit var showButton: Button

    private var savedIds: Set<String> = emptySet()
    private var countJob: Job? = null

    // Fills the controls from the saved filter and updates the match count as they change
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_filter)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        gradeLabel = findViewById(R.id.grade_range_label)
        gradeSlider = findViewById(R.id.grade_slider)
        angleToggle = findViewById(R.id.angle_toggle)
        popularityGroup = findViewById(R.id.popularity_group)
        hideSavedSwitch = findViewById(R.id.hide_saved_switch)
        showButton = findViewById(R.id.show_climbs_button)

        val current = FeedFilterStore.load(this)
        showCurrent(current)

        gradeSlider.setLabelFormatter { value -> "V${value.toInt()}" }
        gradeSlider.addOnChangeListener { _, _, _ -> refreshCount() }
        angleToggle.addOnButtonCheckedListener { _, _, isChecked ->
            if (isChecked) refreshCount()
        }
        popularityGroup.setOnCheckedChangeListener { _, _ -> refreshCount() }
        hideSavedSwitch.setOnCheckedChangeListener { _, _ -> refreshCount() }

        findViewById<Button>(R.id.close_button).setOnClickListener { finish() }
        showButton.setOnClickListener {
            FeedFilterStore.save(this, readFilter())
            setResult(RESULT_OK)
            finish()
        }

        // Saved climb ids are needed before "hide saved" can change the count
        lifecycleScope.launch {
            val appContext = applicationContext
            val userId = UserSession.userId(appContext)
            savedIds = if (userId > 0L) {
                withContext(Dispatchers.IO) {
                    AppDatabase.getInstance(appContext).appDao()
                        .getFavorites(userId)
                        .first()
                        .map { it.boardID }
                        .toSet()
                }
            } else {
                emptySet()
            }
            refreshCount()
        }
    }

    // Puts the saved filter into the controls
    private fun showCurrent(filter: FeedFilter) {
        val low = minOf(filter.minGrade, filter.maxGrade).coerceIn(0, 9)
        val high = maxOf(filter.minGrade, filter.maxGrade).coerceIn(0, 9)
        gradeSlider.values = listOf(low.toFloat(), high.toFloat())
        gradeLabel.text = gradeLabel(low, high)
        val angleId = if (filter.angle == 20) {
            R.id.angle_20
        } else if (filter.angle == 30) {
            R.id.angle_30
        } else if (filter.angle == 50) {
            R.id.angle_50
        } else if (filter.angle == null) {
            R.id.angle_any
        } else {
            R.id.angle_40
        }
        angleToggle.check(angleId)
        val popularityId = if (filter.popularity == FeedFilter.LEAST_CLIMBED) {
            R.id.popularity_least
        } else if (filter.popularity == FeedFilter.TOP_CLIMBED) {
            R.id.popularity_top
        } else if (filter.popularity == FeedFilter.NEWEST) {
            R.id.popularity_newest
        } else {
            R.id.popularity_most
        }
        popularityGroup.check(popularityId)
        hideSavedSwitch.isChecked = filter.hideSaved
    }

    // Reads the controls back into a filter
    private fun readFilter(): FeedFilter {
        val values = gradeSlider.values
        val low = values.getOrNull(0)?.toInt() ?: 0
        val high = values.getOrNull(1)?.toInt() ?: 9
        return FeedFilter(
            minGrade = minOf(low, high),
            maxGrade = maxOf(low, high),
            angle = if (angleToggle.checkedButtonId == R.id.angle_20) {
                20
            } else if (angleToggle.checkedButtonId == R.id.angle_30) {
                30
            } else if (angleToggle.checkedButtonId == R.id.angle_50) {
                50
            } else if (angleToggle.checkedButtonId == R.id.angle_any) {
                null
            } else {
                40
            },
            popularity = if (popularityGroup.checkedRadioButtonId == R.id.popularity_least) {
                FeedFilter.LEAST_CLIMBED
            } else if (popularityGroup.checkedRadioButtonId == R.id.popularity_top) {
                FeedFilter.TOP_CLIMBED
            } else if (popularityGroup.checkedRadioButtonId == R.id.popularity_newest) {
                FeedFilter.NEWEST
            } else {
                FeedFilter.MOST_CLIMBED
            },
            hideSaved = hideSavedSwitch.isChecked,
        )
    }

    // Asks kilter.db how many climbs match and puts that number on the button
    private fun refreshCount() {
        val filter = readFilter()
        val values = gradeSlider.values
        gradeLabel.text = gradeLabel(
            values.getOrNull(0)?.toInt() ?: filter.minGrade,
            values.getOrNull(1)?.toInt() ?: filter.maxGrade,
        )
        // Drop the previous count so a fast drag does not apply an older result
        countJob?.cancel()
        countJob = lifecycleScope.launch {
            val count = try {
                withContext(Dispatchers.IO) {
                    KilterCatalog.count(
                        context = applicationContext,
                        minGrade = filter.minGrade,
                        maxGrade = filter.maxGrade,
                        angle = filter.angle,
                        sort = filter.kilterSort(),
                        hideSaved = filter.hideSaved,
                        savedIds = savedIds,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isFinishing) showButton.text = "Show climbs"
                return@launch
            }
            showButton.text = if (count == 0) {
                "No climbs match"
            } else if (count == 1) {
                "Show 1 climb"
            } else {
                "Show $count climbs"
            }
        }
    }

    // The "V3 – V7" text above the grade slider
    private fun gradeLabel(low: Int, high: Int): String {
        val start = minOf(low, high)
        val end = maxOf(low, high)
        return "V$start – V$end"
    }
}
