package com.climb.companion.ui.permissions

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.climb.companion.MainActivity
import com.climb.companion.R
import com.climb.companion.data.PermissionChoices
import com.climb.companion.data.UserSession

class PermissionsActivity : AppCompatActivity() {

    //lazy means it reads the extra the first time and then saves and reuses it
    private val fromProfile by lazy { intent.getBooleanExtra(EXTRA_FROM_PROFILE, false) }

    //registers systems permission dialog ahead of time
    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        PermissionChoices.saveAllowed(this)
        refreshStatus()
        if (!fromProfile) openMain()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_permissions)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        //continue button compiles list of permissions the phone still needs
        findViewById<Button>(R.id.continue_button).setOnClickListener {
            val missing = permissions().filter { !granted(it) }
            if (missing.isEmpty()) {
                PermissionChoices.saveAllowed(this)
                refreshStatus()
                if (!fromProfile) openMain()
            } else {
                requestPermissions.launch(missing.toTypedArray())
            }
        }

        val notNow = findViewById<Button>(R.id.not_now_button)
        //if you are accessing this page through the profile page, you get done button
        //done takes you back to the page and takes this page off back stack
        if (fromProfile) {
            notNow.text = "Done"
            notNow.setOnClickListener { finish() }
            //Open Settings button becomes visible.
            findViewById<Button>(R.id.settings_button).apply {
                visibility = android.view.View.VISIBLE
                setOnClickListener { openSettings() }
            }
            //if it is being access from create account or sign-in
        } else {
            notNow.setOnClickListener {
                PermissionChoices.saveSkipped(this)
                openMain()
            }
        }
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    //Refreshes text for permissions when they are changed
    private fun refreshStatus() {
        findViewById<TextView>(R.id.location_status).text = status(
            granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
                granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        )
        findViewById<TextView>(R.id.camera_status).text = status(granted(Manifest.permission.CAMERA))
    }

    //String to use as the status for the permission
    private fun status(allowed: Boolean): String = if (allowed) "Allowed" else "Not allowed"

    //Checks if permission is granted
    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    //List of permissions
    private fun permissions(): List<String> = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.CAMERA,
    )

    //Intent to open settings
    private fun openSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", packageName, null))
        )
    }

    //goes to main activity and takes this activity off the back stack
    private fun openMain() {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("username", getIntent().getStringExtra("username"))
        val userId = getIntent().getLongExtra("userId", UserSession.userId(this))
        if (userId >= 0) {
            intent.putExtra("userId", userId)
        }
        startActivity(intent)
        finish()
    }

    companion object {
        const val EXTRA_FROM_PROFILE = "from_profile"
    }
}
