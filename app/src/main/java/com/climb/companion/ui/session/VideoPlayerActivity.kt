package com.climb.companion.ui.session

import android.os.Bundle
import android.widget.Button
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import com.climb.companion.R
import android.net.Uri
import android.widget.MediaController

class VideoPlayerActivity : AppCompatActivity() {
    private lateinit var video: VideoView
    private lateinit var back: Button


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.view_attempt_video)

        back = findViewById(R.id.VideoViewerBack)
        video = findViewById(R.id.videoScreen)

        val path = intent.getStringExtra("path")
        if (path == null){
            finish()
            return
        }

        //val uri = Uri.parse(path)
        video.setVideoPath(path)

        val mediaController = MediaController(this)
        mediaController.setAnchorView(video)
        video.setMediaController(mediaController)

        video.setOnPreparedListener {
            // Starting the video when ready
            video.start()
        }

        back.setOnClickListener { finish() }
    }

    override fun onPause() {
        super.onPause()
        video.pause()
    }
}