package com.climb.companion.ui.session

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.climb.companion.R
import com.climb.companion.data.AppDao
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.entity.Attempts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import com.bumptech.glide.Glide


class EditAttemptActivity : AppCompatActivity() {

    private lateinit var dao: AppDao
    private lateinit var attempt: Attempts
    private lateinit var attemptedButton: TextView
    private lateinit var toppedButton: TextView
    private lateinit var noteInput: EditText
    private lateinit var thumbnail: ImageView

    private lateinit var galleryButton: View

    private lateinit var deleteVideo: ImageButton

    // Edits are kept here and only saved when the user taps Save.
    private var result = "Attempted"
    private var route: String? = null
    private var videoPath: String? = null

    private val pickVideo =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) {
                Log.d("PhotoPicker", "No media selected")
                return@registerForActivityResult
            }
            Log.d("PhotoPicker", "Selected URI: $uri")
            // next step: copy the video into app storage and save its path on the attempt
            lifecycleScope.launch {
                val copied = withContext(Dispatchers.IO) {
                    copyFile(this@EditAttemptActivity, uri, attempt.attemptId)
                }
                if (copied != null){
                    videoPath = copied
                    galleryButton.visibility = View.GONE
                    Glide.with(this@EditAttemptActivity).load(File(videoPath)).centerCrop().into(thumbnail)
                    thumbnail.visibility = View.VISIBLE
                    deleteVideo.visibility = View.VISIBLE
                }
            }

        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_edit_attempt)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        attemptedButton = findViewById(R.id.result_attempted)
        toppedButton = findViewById(R.id.result_topped)
        dao = AppDatabase.getInstance(this).appDao()
        noteInput = findViewById(R.id.note_input)
        galleryButton = findViewById(R.id.video_gallery)
        thumbnail = findViewById(R.id.video_thumbnail)
        deleteVideo = findViewById(R.id.remove_video)

        val attemptId = intent.getLongExtra("attemptId", -1L)
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                dao.getAttemptById(attemptId).firstOrNull()
            }
            if (found == null) {
                finish()
                return@launch
            }
            attempt = found
            showAttempt()
        }
    }

    private fun showAttempt() {
        result = attempt.result
        route = attempt.route
        videoPath = attempt.videoPath

        thumbnail.setOnClickListener {
            val path = videoPath
            val intent = Intent(this, VideoPlayerActivity::class.java)
            intent.putExtra("path", path)
            startActivity(intent)
        }

        deleteVideo.setOnClickListener {
            //handle deleting the video here
            if(videoPath != null) {
                val file = File(videoPath)
                file.delete()

                //need to remove path from db and remove file from project
                lifecycleScope.launch { dao.removeVideo(attempt.attemptId) }
                videoPath = null
                thumbnail.visibility = View.GONE
                deleteVideo.visibility = View.GONE
                galleryButton.visibility = View.VISIBLE
            }
        }

        if(videoPath != null){
            galleryButton.visibility = View.GONE
            Glide.with(this).load(File(videoPath)).centerCrop().into(thumbnail)
            thumbnail.visibility = View.VISIBLE
            deleteVideo.visibility = View.VISIBLE
        }

        findViewById<TextView>(R.id.edit_title).text = "Attempt ${intent.getIntExtra("attemptNumber", 0)}"
        findViewById<TextView>(R.id.edit_subtitle).text = if (attempt.isAuto) {
            "${attempt.time} · max ${"%.1f".format(attempt.maxHeight)} m"
        } else {
            attempt.time
        }
        findViewById<TextView>(R.id.route_name).text = attempt.route ?: ""
        noteInput.setText(attempt.note)

        // The x y graph only shows when the phone's sensors caught the attempt
        val sensorGroup = findViewById<View>(R.id.sensor_group)
        sensorGroup.visibility = if (attempt.isAuto) View.VISIBLE else View.GONE
        findViewById<PathGraphView>(R.id.path_graph).setPath(attempt.path)

        showResult()

        findViewById<View>(R.id.edit_close).setOnClickListener { finish() }

        attemptedButton.setOnClickListener {
            result = "Attempted"
            showResult()
        }
        toppedButton.setOnClickListener {
            result = "Topped"
            showResult()
        }

        findViewById<View>(R.id.change_route).setOnClickListener {
            SavedClimbPicker.show(this, lifecycleScope) { label ->
                route = label
                findViewById<TextView>(R.id.route_name).text = label
            }
        }

        galleryButton.setOnClickListener {
            pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }

        val openRecord = View.OnClickListener {
            startActivity(Intent(this, RecordActivity::class.java))
        }
        //findViewById<View>(R.id.video_record).setOnClickListener(openRecord)

        findViewById<View>(R.id.edit_save).setOnClickListener {
            lifecycleScope.launch {
                val updated = attempt.copy(
                    result = result,
                    route = route,
                    note = noteInput.text.toString().trim(),
                    videoPath = videoPath
                )
                withContext(Dispatchers.IO) {
                    dao.updateAttempt(updated)
                }
                finish()
            }
        }
        findViewById<View>(R.id.edit_delete).setOnClickListener {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    //delete video file
                    if(videoPath != null) {
                        val file = File(videoPath)
                        file.delete()
                    }
                    dao.deleteAttempt(attempt.attemptId)
                }
                finish()
            }
        }
    }

    // Highlights whichever result is selected
    private fun showResult() {
        val selected = if (result == "Topped") toppedButton else attemptedButton
        val other = if (result == "Topped") attemptedButton else toppedButton

        selected.setBackgroundResource(R.drawable.bg_dark)
        selected.setTextColor(ContextCompat.getColor(this, R.color.crux_white))
        selected.setTypeface(null, Typeface.BOLD)
        other.setBackgroundResource(0)
        other.setTextColor(ContextCompat.getColor(this, R.color.crux_muted))
        other.setTypeface(null, Typeface.NORMAL)
    }
}

fun copyFile(context: Context, contentUri: Uri, attemptId: Long): String? {
    /*https://stackoverflow.com/questions/5657411/android-getting-a-file-uri-from-a-content-uri*/
    // Preparing Temp file name
    val fileType: String? = context.contentResolver.getType(contentUri)
    var fileExtension = MimeTypeMap.getSingleton().getExtensionFromMimeType(fileType)
    if (fileExtension == null){
        fileExtension = "mp4"
    }
    val fileName = "attempt_${attemptId}.$fileExtension"

    val folder = File(
        context.filesDir,
        "PhotoGallery"
    )
    folder.mkdirs()
    val videoFile = File(folder, fileName)

    try {
        val oStream = FileOutputStream(videoFile)
        val inputStream = context.contentResolver.openInputStream(contentUri)
        if (inputStream == null){return null}

        inputStream.copyTo(oStream)

        oStream.flush()
        inputStream.close()
        oStream.close()
        return videoFile.absolutePath
    } catch (e: Exception) {
        e.printStackTrace()
        return null
    }
}
