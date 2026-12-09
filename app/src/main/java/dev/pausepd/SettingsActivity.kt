package dev.pausepd

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class SettingsActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var txtAccess: TextView
    private lateinit var listGames: LinearLayout
    private lateinit var txtEmpty: TextView
    private lateinit var editPkg: EditText
    private lateinit var btnCopyDiag: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        txtAccess = findViewById(R.id.txtAccess)
        listGames = findViewById(R.id.listGames)
        txtEmpty = findViewById(R.id.txtEmpty)
        editPkg = findViewById(R.id.editPkg)
        btnCopyDiag = findViewById(R.id.btnCopyDiag)

        val swReset = findViewById<Switch>(R.id.swReset)
        swReset.isChecked = Prefs.resetOnUnplug(this)
        swReset.setOnCheckedChangeListener { _, v -> Prefs.setResetOnUnplug(this, v) }

        val swGame = findViewById<Switch>(R.id.swGame)
        swGame.isChecked = Prefs.gameWatch(this)
        swGame.setOnCheckedChangeListener { _, v ->
            Prefs.setGameWatch(this, v)
            if (v) {
                if (!GameWatch.hasAccess(this)) openUsageAccess()
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
                }
                startForegroundService(Intent(this, GameWatchService::class.java))
            } else {
                stopService(Intent(this, GameWatchService::class.java))
            }
            renderAccess()
        }

        findViewById<Button>(R.id.btnGrant).setOnClickListener { openUsageAccess() }
        findViewById<Button>(R.id.btnAdd).setOnClickListener { add() }
        findViewById<Button>(R.id.btnPick).setOnClickListener { pickGame() }
        btnCopyDiag.setOnClickListener { copyDiagnostics() }
        renderGames()
    }

    override fun onResume() {
        super.onResume()
        renderAccess()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    private fun renderAccess() {
        txtAccess.visibility = if (GameWatch.hasAccess(this)) View.GONE else View.VISIBLE
    }

    private fun add() {
        val pkg = editPkg.text.toString().trim()
        if (!pkg.contains('.') || pkg.any { it.isWhitespace() } || pkg.startsWith('.') || pkg.endsWith('.')) {
            Toast.makeText(this, R.string.toast_bad_package, Toast.LENGTH_SHORT).show()
            return
        }
        addPkg(pkg)
        editPkg.setText("")
    }

    private fun addPkg(pkg: String) {
        val existing = Prefs.games(this)
        if (existing.contains(pkg)) {
            Toast.makeText(this, getString(R.string.toast_duplicate, pkg), Toast.LENGTH_SHORT).show()
            return
        }
        Prefs.setGames(this, existing + pkg)
        renderGames()
        Toast.makeText(this, getString(R.string.toast_added, pkg), Toast.LENGTH_SHORT).show()
    }

    private fun pickGame() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = packageManager
        val existing = Prefs.games(this)
        val apps = pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val p = ri.activityInfo.packageName
                if (p == packageName || existing.contains(p)) null
                else p to ri.loadLabel(pm).toString()
            }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        if (apps.isEmpty()) {
            Toast.makeText(this, R.string.toast_no_apps, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { "${it.second}\n${it.first}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.pick_title)
            .setItems(labels) { _, which -> addPkg(apps[which].first) }
            .show()
    }

    private fun renderGames() {
        listGames.removeAllViews()
        val entries = Prefs.games(this)
            .map { pkg -> pkg to appLabel(pkg) }
            .sortedBy { (pkg, label) -> (label ?: pkg).lowercase() }
        txtEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        val ripple = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        entries.forEach { (pkg, label) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                if (ripple.resourceId != 0) setBackgroundResource(ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener { confirmRemove(pkg, label) }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            if (label != null) {
                textCol.addView(TextView(this).apply {
                    text = label
                    textSize = 15f
                    setTextColor(getColor(R.color.text))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                textCol.addView(TextView(this).apply {
                    text = pkg
                    textSize = 12f
                    textDirection = View.TEXT_DIRECTION_LTR
                    setTextColor(getColor(R.color.muted))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
            } else {
                textCol.addView(TextView(this).apply {
                    text = pkg
                    textSize = 15f
                    textDirection = View.TEXT_DIRECTION_LTR
                    setTextColor(getColor(R.color.text))
                })
            }
            val removeHint = TextView(this).apply {
                text = "×"
                textSize = 18f
                setTextColor(getColor(R.color.muted))
                setPadding(dp(12), 0, dp(4), 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(textCol)
            row.addView(removeHint)
            listGames.addView(row)
        }
    }

    private fun confirmRemove(pkg: String, label: String?) {
        val display = if (label != null) "$label ($pkg)" else pkg
        AlertDialog.Builder(this)
            .setTitle(R.string.remove_game_title)
            .setMessage(getString(R.string.remove_game_msg, display))
            .setPositiveButton(R.string.btn_remove) { _, _ ->
                Prefs.setGames(this, Prefs.games(this) - pkg)
                renderGames()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun appLabel(pkg: String): String? = runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun copyDiagnostics() {
        if (io.isShutdown) return
        btnCopyDiag.isEnabled = false
        io.execute {
            val st = PassThrough.read()
            val pkgInfo = runCatching {
                packageManager.getPackageInfo(packageName, 0)
            }.getOrNull()
            val versionName = pkgInfo?.versionName ?: "?"
            val versionCode = pkgInfo?.longVersionCode ?: 0L
            val report = Diagnostics.format(
                versionName = versionName,
                versionCode = versionCode,
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                androidRelease = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT,
                state = st,
                resetOnUnplug = Prefs.resetOnUnplug(this),
                gameWatch = Prefs.gameWatch(this),
                armed = Prefs.armed(this),
                watchedGamesCount = Prefs.games(this).size,
            )
            ui.post {
                if (isDestroyed) return@post
                btnCopyDiag.isEnabled = true
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), report))
                Toast.makeText(this, R.string.toast_diag_copied, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openUsageAccess() {
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.toast_no_settings, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
}
