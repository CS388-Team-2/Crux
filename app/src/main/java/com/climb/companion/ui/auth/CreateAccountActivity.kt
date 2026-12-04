package com.climb.companion.ui.auth

import android.content.Intent
import com.climb.companion.R
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.PermissionChoices
import com.climb.companion.data.UserSession
import com.climb.companion.data.entity.Login
import com.climb.companion.MainActivity
import com.climb.companion.ui.permissions.PermissionsActivity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CreateAccountActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_create_account)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val firstNameInput = findViewById<EditText>(R.id.first_name_input)
        val lastNameInput = findViewById<EditText>(R.id.last_name_input)
        val usernameInput = findViewById<EditText>(R.id.username_input)
        val passwordInput = findViewById<EditText>(R.id.password_input)
        val createButton = findViewById<Button>(R.id.create_button)
        val dao = AppDatabase.getInstance(this).appDao()

        createButton.setOnClickListener {
            val firstName = firstNameInput.text.toString().trim()
            val lastName = lastNameInput.text.toString().trim()
            val username = usernameInput.text.toString().trim()
            val password = passwordInput.text.toString().trim()

            if (firstName.isEmpty() || lastName.isEmpty() || username.isEmpty() || password.isEmpty()) {
                Toast.makeText(
                    this,
                    "Please enter a first name, last name, username, and password",
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnClickListener
            }

            //Doesn't allow the create button to send request twice
            createButton.isEnabled = false
            //starts coroutine
            lifecycleScope.launch {
                //moves DB work to IO thread
                val newUserId = withContext(Dispatchers.IO) {
                    if (dao.getLogin(username).isNotEmpty()) { //check if username exists in login table
                        return@withContext 0L
                    }
                    //insert login information into DB
                    dao.insertLogin(
                        Login(
                            Username = username,
                            Password = password,
                            FirstName = firstName,
                            LastName = lastName,
                        ),
                    )
                    //Grabs the newly inserted username from the table
                    dao.getLogin(username).firstOrNull()?.uId ?: -1L
                }
                createButton.isEnabled = true
                if (newUserId == 0L) {
                    //0L means it is taken
                    Toast.makeText(
                        this@CreateAccountActivity,
                        "That username is already taken",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else if (newUserId < 0L) {
                    // Less than 0L means an error.
                    Toast.makeText(
                        this@CreateAccountActivity,
                        "Could not create account",
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    //Anything greater than 0L means so issues
                    //Saves session and goes to openNext to decide which activity to send to
                    UserSession.save(this@CreateAccountActivity, newUserId, username)
                    openNext(newUserId, username)
                }
            }
        }
    }

    //Checks is permissions have been chosen and sends intent based on that
    private fun openNext(userId: Long, username: String) {
        val intent = if (PermissionChoices.hasChoice(this)) {
            Intent(this, MainActivity::class.java)
        } else {
            Intent(this, PermissionsActivity::class.java)
        }
        intent.putExtra("username", username)
        intent.putExtra("userId", userId)
        startActivity(intent)
        finish()
    }
}
