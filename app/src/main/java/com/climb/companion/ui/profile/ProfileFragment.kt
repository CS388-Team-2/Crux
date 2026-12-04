package com.climb.companion.ui.profile

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.climb.companion.R
import com.climb.companion.data.AppDatabase
import com.climb.companion.data.UserSession
import com.climb.companion.data.entity.Login
import com.climb.companion.ui.auth.ChangePasswordActivity
import com.climb.companion.ui.auth.WelcomeActivity
import com.climb.companion.ui.permissions.PermissionsActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileFragment : Fragment() {

    private var login: Login? = null
    private var editingFirst = false
    private var editingLast = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return inflater.inflate(R.layout.fragment_profile, container, false)
    }

    //Only attaches listeners, does not load the account yet
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        //First / Last name edit buttons
        view.findViewById<ImageButton>(R.id.profile_first_name_edit).setOnClickListener {
            if (editingFirst) saveName(first = true) else beginEdit(first = true)
        }
        view.findViewById<ImageButton>(R.id.profile_last_name_edit).setOnClickListener {
            if (editingLast) saveName(first = false) else beginEdit(first = false)
        }

        //Password and permissions buttons
        view.findViewById<TextView>(R.id.profile_change_password).setOnClickListener {
            startActivity(Intent(requireContext(), ChangePasswordActivity::class.java))
        }
        view.findViewById<TextView>(R.id.profile_permissions).setOnClickListener {
            startActivity(
                Intent(requireContext(), PermissionsActivity::class.java)
                    .putExtra(PermissionsActivity.EXTRA_FROM_PROFILE, true)
            )
        }

        //Sign out and delete account buttons
        view.findViewById<Button>(R.id.profile_sign_out).setOnClickListener {
            leaveToWelcome()
        }
        view.findViewById<Button>(R.id.profile_delete_account).setOnClickListener {
            confirmDelete()
        }
    }

    //This is where the account gets loaded
    //Happens when user clicks on profile tab or comes back from change password/permissions
    override fun onResume() {
        super.onResume()
        editingFirst = false
        editingLast = false
        val userId = UserSession.userId(requireContext())
        if (userId <= 0L) {
            showSignedOut()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                AppDatabase.getInstance(requireContext()).appDao().getLoginById(userId)
            }
            if (loaded == null) {
                showSignedOut()
            } else {
                login = loaded
                showAccount(loaded)
            }
        }
    }

    //In case user is signed out and gets to the profile tab
    private fun showSignedOut() {
        val view = view ?: return
        login = null
        view.findViewById<TextView>(R.id.profile_greeting).text = "Not signed in"
        view.findViewById<View>(R.id.profile_account).visibility = View.GONE
    }

    //Makes profile visible and sets greeting, username, and name
    private fun showAccount(account: Login) {
        val view = view ?: return
        view.findViewById<View>(R.id.profile_account).visibility = View.VISIBLE
        view.findViewById<TextView>(R.id.profile_greeting).text = greeting(account)
        view.findViewById<TextView>(R.id.profile_username).text = account.Username
        showNameAsText(first = true, value = account.FirstName)
        showNameAsText(first = false, value = account.LastName)
    }

    //Shows greeting. First name if given, username if not.
    private fun greeting(account: Login): String {
        var name = account.FirstName
        if (name.isBlank()) {
            name = account.Username
        }
        return "Hi, $name"
    }

    //Starts editing process for first/last name
    private fun beginEdit(first: Boolean) {
        val account = login ?: return
        val view = view ?: return
        val value = if (first) account.FirstName else account.LastName
        val text = view.findViewById<TextView>(if (first) R.id.profile_first_name else R.id.profile_last_name)
        val input = view.findViewById<EditText>(if (first) R.id.profile_first_name_input else R.id.profile_last_name_input)
        val edit = view.findViewById<ImageButton>(if (first) R.id.profile_first_name_edit else R.id.profile_last_name_edit)

        //Make text invisible and not interactable
        //Make input field and check icon visible.
        if (first) editingFirst = true else editingLast = true
        input.setText(value)
        text.visibility = View.GONE
        input.visibility = View.VISIBLE
        edit.setImageResource(R.drawable.ic_check)
        edit.contentDescription = if (first) "Save first name" else "Save last name"
        input.requestFocus()
        input.setSelection(input.text.length)
    }

    //Shows name as text rather than input
    private fun showNameAsText(first: Boolean, value: String) {
        val view = view ?: return

        //boolean first allows these values to be determined as first or last name
        val text = view.findViewById<TextView>(if (first) R.id.profile_first_name else R.id.profile_last_name)
        val input = view.findViewById<EditText>(if (first) R.id.profile_first_name_input else R.id.profile_last_name_input)
        val edit = view.findViewById<ImageButton>(if (first) R.id.profile_first_name_edit else R.id.profile_last_name_edit)

        //sets the text and makes input filed invisible and not interactable
        text.text = value
        text.visibility = View.VISIBLE
        input.visibility = View.GONE

        //Set edit icon
        edit.setImageResource(R.drawable.ic_edit)
        edit.contentDescription = if (first) "Edit first name" else "Edit last name"
        edit.isEnabled = true
    }

    //
    private fun saveName(first: Boolean) {
        val account = login ?: return
        val view = view ?: return

        //Get inputted values and edit pencil icon
        val input = view.findViewById<EditText>(if (first) R.id.profile_first_name_input else R.id.profile_last_name_input)
        val edit = view.findViewById<ImageButton>(if (first) R.id.profile_first_name_edit else R.id.profile_last_name_edit)

        //Format new name values
        val updatedFirst = if (first) input.text.toString().trim() else account.FirstName
        val updatedLast = if (first) account.LastName else input.text.toString().trim()

        //disable editing
        edit.isEnabled = false

        //start coroutine to update names in an IO thread
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    AppDatabase.getInstance(requireContext()).appDao()
                        .updateNames(account.uId, updatedFirst, updatedLast)
                }
                val updated = account.copy(FirstName = updatedFirst, LastName = updatedLast)
                login = updated
                if (first) editingFirst = false else editingLast = false
                hideKeyboard(input)
                showNameAsText(first, if (first) updatedFirst else updatedLast)
                view.findViewById<TextView>(R.id.profile_greeting).text = greeting(updated)
            } finally {
                view.findViewById<ImageButton>(
                    if (first) R.id.profile_first_name_edit else R.id.profile_last_name_edit,
                ).isEnabled = true
            }
        }
    }

    //Used to hide keyboard after saving name
    private fun hideKeyboard(focused: View) {
        val imm = ContextCompat.getSystemService(requireContext(), InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(focused.windowToken, 0)
    }

    //Delete account alert box
    private fun confirmDelete() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete account?")
            .setMessage("This removes your account, diary, sessions, and saved climbs from this phone.")
            .setPositiveButton("Delete") { _, _ -> deleteAccount() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    //Send information to dao to run query and return to welcome screen
    private fun deleteAccount() {
        val userId = UserSession.userId(requireContext())
        if (userId <= 0L) {
            leaveToWelcome()
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                AppDatabase.getInstance(requireContext()).appDao().deleteLogin(userId)
            }
            leaveToWelcome()
        }
    }

    //clears user session and goes back to welcome screen
    private fun leaveToWelcome() {
        UserSession.clear(requireContext())
        startActivity(
            Intent(requireContext(), WelcomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }
}
