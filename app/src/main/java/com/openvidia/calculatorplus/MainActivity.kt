package com.openvidia.calculatorplus

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.openvidia.calculatorplus.data.VaultItem
import com.openvidia.calculatorplus.data.VaultRepository
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var repo: VaultRepository
    private lateinit var root: LinearLayout
    private lateinit var display: TextView
    private var expression = ""
    private var pinBuffer = ""
    private var vaultOpen = false
    private var currentFolder = ""

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSelected(uri)
    }

    private val createExport = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) exportPending?.let { exportItem(it, uri) }
    }
    private var exportPending: VaultItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = VaultRepository(this)
        showCalculator()
    }

    private fun base(title: String) {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 20)
            setBackgroundColor(resolveColor(android.R.attr.colorBackground))
        }
        setContentView(root)
    }

    private fun resolveColor(attr: Int): Int {
        val value = android.util.TypedValue()
        theme.resolveAttribute(attr, value, true)
        return value.data
    }

    private fun text(value: String, size: Float = 18f): TextView =
        TextView(this).apply { text = value; textSize = size; gravity = Gravity.CENTER }

    private fun button(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            // Explicit contrast: some OEM DayNight themes otherwise render
            // Button labels too close to the default button background.
            setTextColor(resolveColor(android.R.attr.textColorPrimary))
            textSize = 21f
            isAllCaps = false
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            minHeight = 58
            minimumHeight = 58
            minWidth = 0
            minimumWidth = 0
            setPadding(4, 4, 4, 4)
            stateListAnimator = null
            setOnClickListener { action() }
        }

    private fun showCalculator() {
        vaultOpen = false
        base("Calculator Plus")
        root.addView(text("Calculator Plus", 18f))
        display = text("0", 48f).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(8, 28, 8, 28)
            minHeight = 180
        }
        root.addView(display, LinearLayout.LayoutParams(-1, 0, 1f))
        val keys = listOf(
            listOf("AC", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", "=")
        )
        keys.forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { key ->
                line.addView(button(key) { calculatorKey(key) },
                    LinearLayout.LayoutParams(0, 64, 1f))
            }
            root.addView(line)
        }
    }

    private fun calculatorKey(key: String) {
        if (key == "AC") expression = ""
        else if (key == "⌫") expression = expression.dropLast(1)
        else if (key == "=") {
            if (expression == "2580") {
                pinBuffer = ""
                showPinSetupOrAuth()
                return
            }
            expression = try { evaluate(expression).toString() } catch (_: Exception) { "Error" }
        } else {
            val symbol = when (key) { "×" -> "*"; "÷" -> "/"; "−" -> "-"; else -> key }
            if (expression == "Error") expression = ""
            expression += symbol
        }
        display.text = expression.ifBlank { "0" }
    }

    // Small arithmetic parser: supports + - * / %, decimals and unary signs.
    private fun evaluate(source: String): Double {
        val s = source.replace("%", "/100")
        var p = 0

        fun factor(): Double {
            if (p < s.length && (s[p] == '+' || s[p] == '-')) {
                val sign = s[p++]
                val value = factor()
                return if (sign == '-') -value else value
            }
            val start = p
            var dots = 0
            while (p < s.length && (s[p].isDigit() || s[p] == '.')) {
                if (s[p] == '.') dots++
                if (dots > 1) throw IllegalArgumentException("Invalid number")
                p++
            }
            if (start == p) throw IllegalArgumentException("Expected number")
            return s.substring(start, p).toDouble()
        }

        fun term(): Double {
            var value = factor()
            while (p < s.length && (s[p] == '*' || s[p] == '/')) {
                val op = s[p++]
                val next = factor()
                if (op == '/' && next == 0.0) throw ArithmeticException("Division by zero")
                value = if (op == '*') value * next else value / next
            }
            return value
        }

        fun expression(): Double {
            var value = term()
            while (p < s.length && (s[p] == '+' || s[p] == '-')) {
                val op = s[p++]
                val next = term()
                value = if (op == '+') value + next else value - next
            }
            return value
        }

        val result = expression()
        if (p != s.length || !result.isFinite()) throw IllegalArgumentException("Invalid expression")
        return result
    }

    private fun showPinSetupOrAuth() {
        val prefs = getSharedPreferences("local_settings", MODE_PRIVATE)
        if (!prefs.contains("pin_hash")) showPinDialog(true)
        else showPinDialog(false)
    }

    private fun hashPin(pin: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(("CalculatorPlus-local-pin-v1:$pin").toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun showPinDialog(setup: Boolean) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = if (setup) "Create 6-digit PIN" else "Enter 6-digit PIN"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (setup) "Set up vault access" else "Calculator settings")
            .setMessage(if (setup) "Choose a six-digit access PIN." else "Enter your access PIN.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val pin = input.text.toString()
                if (!pin.matches(Regex("\\d{6}"))) {
                    toast("PIN must contain exactly six digits")
                } else if (setup) {
                    getSharedPreferences("local_settings", MODE_PRIVATE).edit()
                        .putString("pin_hash", hashPin(pin)).apply()
                    authenticate()
                } else {
                    val saved = getSharedPreferences("local_settings", MODE_PRIVATE)
                        .getString("pin_hash", "")
                    if (hashPin(pin) == saved) authenticate()
                    else toast("Incorrect PIN")
                }
            }.show()
    }

    private fun authenticate() {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            toast("Set up a secure screen lock and strong biometric in Android settings.")
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    // Vault UI is shown only after device authentication.
                    // Keystore key use additionally enforces its own auth validity window.
                    openVault()
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    super.onAuthenticationError(code, message)
                    toast(message.toString())
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Calculator Plus")
            .setSubtitle("Authenticate to open private storage")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun openVault() {
        vaultOpen = true
        showVault()
    }

    private fun showVault() {
        base("Private storage")
        root.addView(text("Private storage", 24f))
        root.addView(text(if (currentFolder.isBlank()) "All items" else "Folder: $currentFolder", 14f))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(button("Add file") { picker.launch(arrayOf("*/*")) }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(button("New note") { noteDialog() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls)
        val controls2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls2.addView(button("New folder") { folderDialog() }, LinearLayout.LayoutParams(0, -2, 1f))
        controls2.addView(button("Folders") { folderChooser() }, LinearLayout.LayoutParams(0, -2, 1f))
        controls2.addView(button("Lock") { currentFolder = ""; showCalculator() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(controls2)

        val items = repo.list().filter {
            currentFolder.isBlank() || it.folder == currentFolder
        }
        if (items.isEmpty()) root.addView(text("No stored items yet.", 15f))
        items.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(4, 8, 4, 8)
            }
            val label = TextView(this).apply {
                text = "${item.name}\n${item.type} • ${item.folder.ifBlank { "Unfiled" }}"
                textSize = 14f
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(button("Open") { openItem(item) })
            row.addView(button("⋮") { itemMenu(item) })
            root.addView(row)
        }
    }

    private fun importSelected(uri: Uri) {
        thread {
            try {
                val name = queryName(uri)
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                repo.importUri(uri, name, mime, currentFolder)
                runOnUiThread { toast("Encrypted and stored"); showVault() }
            } catch (e: Exception) {
                runOnUiThread { toast("Import failed: ${e.message}") }
            }
        }
    }

    private fun queryName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "Imported file"
        }
        return "Imported file"
    }

    private fun noteDialog(item: VaultItem? = null) {
        val title = EditText(this).apply { hint = "Note title" }
        val body = EditText(this).apply {
            hint = "Write your private note"
            minLines = 5
            gravity = Gravity.TOP
        }
        if (item != null) {
            val content = repo.readNote(item)
            title.setText(content.first); body.setText(content.second)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 8)
            addView(title); addView(body)
        }
        MaterialAlertDialogBuilder(this).setTitle(if (item == null) "New encrypted note" else "Edit note")
            .setView(box).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                thread {
                    try {
                        // Editing creates a new encrypted item; old ciphertext is deleted after save.
                        val saved = repo.saveNote(title.text.toString(), body.text.toString(), currentFolder)
                        if (item != null) repo.delete(item)
                        runOnUiThread { toast("Note encrypted"); showVault() }
                    } catch (e: Exception) { runOnUiThread { toast(e.message ?: "Save failed") } }
                }
            }.show()
    }

    private fun folderDialog() {
        val input = EditText(this).apply { hint = "Folder name" }
        MaterialAlertDialogBuilder(this).setTitle("Create folder").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                thread {
                    try {
                        repo.createFolder(input.text.toString())
                        runOnUiThread { showVault() }
                    } catch (e: Exception) { runOnUiThread { toast(e.message ?: "Failed") } }
                }
            }.show()
    }

    private fun folderChooser() {
        val folders = listOf("All items") + repo.folders()
        MaterialAlertDialogBuilder(this).setTitle("Choose folder")
            .setItems(folders.toTypedArray()) { _, which ->
                currentFolder = if (which == 0) "" else folders[which]
                showVault()
            }.show()
    }

    private fun openItem(item: VaultItem) {
        if (item.type == "folder") {
            currentFolder = item.name
            showVault()
        } else if (item.type == "note") {
            noteDialog(item)
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle(item.name)
                .setMessage("Decrypt this item to a temporary private file, then open or export it?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Decrypt") { _, _ -> decryptAndOpen(item) }
                .show()
        }
    }

    private fun decryptAndOpen(item: VaultItem) {
        thread {
            try {
                val temp = File(cacheDir, "preview_${item.id}")
                repo.decryptTo(item, temp)
                runOnUiThread {
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        this, "$packageName.fileprovider", temp
                    )
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try { startActivity(intent) } catch (_: Exception) {
                        toast("No app can open this file. Use Export instead.")
                    }
                }
            } catch (e: Exception) { runOnUiThread { toast("Open failed: ${e.message}") } }
        }
    }

    private fun itemMenu(item: VaultItem) {
        val actions = if (item.type == "note") arrayOf("Open / edit", "Delete")
            else arrayOf("Decrypt / export", "Delete")
        MaterialAlertDialogBuilder(this).setTitle(item.name).setItems(actions) { _, which ->
            when (which) {
                0 -> if (item.type == "note") noteDialog(item) else {
                    exportPending = item
                    createExport.launch(item.name)
                }
                1 -> confirmDelete(item)
            }
        }.show()
    }

    private fun exportItem(item: VaultItem, uri: Uri) {
        thread {
            val temp = File(cacheDir, "export_${item.id}.tmp")
            try {
                repo.decryptTo(item, temp)
                contentResolver.openOutputStream(uri)?.use { out ->
                    temp.inputStream().use { it.copyTo(out) }
                } ?: throw java.io.IOException("Cannot write destination")
                runOnUiThread { toast("Export complete") }
            } catch (e: Exception) {
                runOnUiThread { toast("Export failed: ${e.message}") }
            } finally { temp.delete() }
        }
    }

    private fun confirmDelete(item: VaultItem) {
        MaterialAlertDialogBuilder(this).setTitle("Delete encrypted item?")
            .setMessage("This permanently removes the vault copy. Original imported files are not affected.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                thread {
                    try { repo.delete(item); runOnUiThread { showVault() } }
                    catch (e: Exception) { runOnUiThread { toast(e.message ?: "Delete failed") } }
                }
            }.show()
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        if (vaultOpen) {
            vaultOpen = false
            currentFolder = ""
            // Return to calculator when app leaves foreground.
            window.decorView.post { if (!isFinishing) showCalculator() }
        }
    }
}
