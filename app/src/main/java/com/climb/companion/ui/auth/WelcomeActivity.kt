package com.climb.companion.ui.auth

import android.content.Intent
import com.climb.companion.R
import android.os.Bundle
import android.widget.Button
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

//Starting activity for the app, declared in the manifest
class WelcomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_welcome)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        //"Get Started" button
        findViewById<Button>(R.id.get_started_button).setOnClickListener {
            startActivity(Intent(this, CreateAccountActivity::class.java))
        }

        //"I already have an account" button
        findViewById<Button>(R.id.sign_in_button).setOnClickListener {
            startActivity(Intent(this, SignInActivity::class.java))
        }
    }
}
