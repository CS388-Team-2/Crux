package com.climb.companion.ui.diary

import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.climb.companion.R
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.UserSession
import com.climb.companion.data.entity.Attempts
import com.climb.companion.ui.session.AttemptAdapter
import com.climb.companion.ui.session.EditAttemptActivity
import kotlinx.coroutines.launch

class DiaryAttemptsActivity : AppCompatActivity() {

    private var attempts = mutableListOf<Attempts>()
    private lateinit var dAttemptsRecycler : RecyclerView


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.diary_attempts)

        dAttemptsRecycler = findViewById<RecyclerView>(R.id.diary_attempts_list)

        val diaryAttemptsAdapter = AttemptAdapter(attempts) { attempt, number ->
            val intent = Intent(this, EditAttemptActivity::class.java)
            intent.putExtra("attemptId", attempt.attemptId)
            intent.putExtra("attemptNumber", number)
            startActivity(intent)}
        dAttemptsRecycler.adapter = diaryAttemptsAdapter
        dAttemptsRecycler.layoutManager = LinearLayoutManager(this)



        val userId = UserSession.userId(this)
        val dao = AppDatabase.getInstance(this).appDao()
        val date = intent.getStringExtra("date")
        if (date == null) {
            finish()
            return
        }
        findViewById<ImageButton>(R.id.diary_attempt_back).setOnClickListener { finish() }

        lifecycleScope.launch {
            dao.getDailyAttempts(userId, date).collect{ attemptsList ->
                attempts.clear()
                attempts.addAll(attemptsList)
                diaryAttemptsAdapter.notifyDataSetChanged()
            }
        }

    }
}