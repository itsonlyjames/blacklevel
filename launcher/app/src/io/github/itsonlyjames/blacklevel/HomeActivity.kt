package io.github.itsonlyjames.blacklevel

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

class HomeActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var clock: WordClock

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        web = WebView(this).apply {
            setBackgroundColor(0xFF0D0B09.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // remembers most-recently-opened apps and the page's settings
            settings.allowFileAccess = true
            // the page never scrolls; without this a scrollbar flashes while the viewport settles on load
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER
            // the page is laid out at 1920x1080; let the viewport meta size it to the screen
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            isFocusable = true
            // holding OK picks up an app to move; keep the WebView's own long-press (text selection) out of it
            setOnLongClickListener { true }
            addJavascriptInterface(Bridge(), "Launcher")
            loadUrl("file:///android_asset/index.html")
        }
        val root = FrameLayout(this).apply { addView(web) }
        clock = WordClock(this, root)
        setContentView(root)
        web.requestFocus()
        registerReceiver(installed, IntentFilter(INSTALLED))
        getSystemService(TvInputManager::class.java)?.registerCallback(inputsChanged, handler)
    }

    override fun onDestroy() {
        getSystemService(TvInputManager::class.java)?.unregisterCallback(inputsChanged)
        handler.removeCallbacks(redrawInputs)
        unregisterReceiver(installed)
        super.onDestroy()
    }

    // Redraw the inputs row while Home is on screen as cables go in and out and CEC devices appear.
    // A source that's negotiating can drop and return several times a second, so wait for it to settle.
    private val handler = Handler(Looper.getMainLooper())
    private val redrawInputs = Runnable { web.evaluateJavascript("window.refreshInputs && refreshInputs()", null) }
    private val inputsChanged = object : TvInputManager.TvInputCallback() {
        private fun changed() { handler.removeCallbacks(redrawInputs); handler.postDelayed(redrawInputs, 500) }
        override fun onInputStateChanged(inputId: String, state: Int) = changed()
        override fun onInputAdded(inputId: String) = changed()
        override fun onInputRemoved(inputId: String) = changed()
        override fun onInputUpdated(inputId: String) = changed()
    }

    private fun updateStatus(status: JSONObject) =
        runOnUiThread { web.evaluateJavascript("window.updateStatus && updateStatus($status)", null) }

    private fun updateMessage(text: String) = updateStatus(JSONObject().put("message", text))

    // Android reports back here on the install it was handed: ask the viewer to confirm, or say why it failed.
    // On success there's nothing to do: Android replaces this process with the new version.
    private val installed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                    @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                PackageInstaller.STATUS_SUCCESS -> {}
                PackageInstaller.STATUS_FAILURE_ABORTED -> updateMessage("Update cancelled")
                // A build signed with someone else's key can't be replaced by the release
                PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                    updateMessage("This copy was built from source: update it with adb")
                else -> updateMessage(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Update failed")
            }
        }
    }

    // Pressing Home on Home pauses and resumes it to hand over the intent, without it ever leaving the screen.
    // Only a real return (Home was stopped) reloads the page and plays the entrance; Home on Home goes back
    // to the first app in place.
    private var left = true
    private var homePressed = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePressed = true
    }

    override fun onStop() {
        left = true
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // installs/uninstalls and focus reset when coming back home
        if (left) web.evaluateJavascript("window.refresh && refresh()", null)
        else if (homePressed) web.evaluateJavascript("window.home && home()", null)
        left = false; homePressed = false
        watchSessions()
    }

    override fun onPause() {
        clock.hideNow()
        unwatchSessions()
        super.onPause()
    }

    // Now playing: whichever app has a media session (Spotify, Plex, YouTube…), while Home is on screen.
    // Without the listener enabled, getActiveSessions throws and the page shows nothing.
    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val listener by lazy { ComponentName(this, NowPlayingListener::class.java) }
    private var controllers = listOf<MediaController>()
    @Volatile private var playing = "null"
    private val sessionChanged = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = pushPlaying()
        override fun onMetadataChanged(metadata: MediaMetadata?) = pushPlaying()
        override fun onSessionDestroyed() = pushPlaying()
    }
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { watch(it ?: emptyList()) }

    private fun watchSessions() {
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler)
            watch(sessions.getActiveSessions(listener))
        } catch (e: SecurityException) { watch(emptyList()) }
    }

    private fun unwatchSessions() {
        try { sessions.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (e: Exception) {}
        controllers.forEach { it.unregisterCallback(sessionChanged) }
        controllers = emptyList()
    }

    // coming home always resends, so the page's progress line restarts from the true position
    private fun watch(list: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(sessionChanged) }
        controllers = list
        list.forEach { it.registerCallback(sessionChanged, handler) }
        pushPlaying(force = true)
    }

    // The playing session, else a paused one; a stopped session (Spotify keeps one after you leave it) shows nothing.
    private fun pushPlaying(force: Boolean = false) {
        val live = controllers.filter { c ->
            c.packageName !in inputPlayers &&
                c.playbackState?.state in SHOWING && c.metadata?.let { title(it) }?.isNotBlank() == true
        }
        val c = live.firstOrNull { it.playbackState?.state != PlaybackState.STATE_PAUSED } ?: live.firstOrNull()
        val next = c?.let { nowPlaying(it).toString() } ?: "null"
        if (next == playing && !force) return
        playing = next
        web.evaluateJavascript("window.nowPlaying && nowPlaying($next)", null)
    }

    // The app that shows HDMI inputs and live TV names its session after the input ("HDMI 2"), and only
    // plays while it's on screen, so its session is never what's playing behind Home. That's the app that
    // opens an input for us, and on Sony TVs com.sony.dtv.tvx.
    private val inputPlayers by lazy {
        val ids = getSystemService(TvInputManager::class.java)?.tvInputList?.map { it.id } ?: emptyList()
        ids.flatMap { id ->
            packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id)), 0)
                .map { it.activityInfo.packageName }
        }.toSet() + "com.sony.dtv.tvx"
    }

    private fun title(m: MediaMetadata) =
        (m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: m.description?.title?.toString())?.trim()

    private fun nowPlaying(c: MediaController): JSONObject {
        val m = c.metadata!!
        val s = c.playbackState!!
        val artist = listOf(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            .firstNotNullOfOrNull { k -> m.getString(k)?.trim()?.takeIf { it.isNotBlank() } } ?: m.description?.subtitle?.toString() ?: ""
        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0)).toString() } catch (e: Exception) { "" }
        val album = m.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim() ?: ""
        val out = JSONObject().put("title", title(m)).put("artist", artist).put("album", album).put("app", app)
            .put("playing", s.state != PlaybackState.STATE_PAUSED).put("art", art(m))
        // the position was true at lastPositionUpdateTime on the boot clock; the page counts on from wall-clock time
        val duration = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
        if (duration > 0 && s.position >= 0) out.put("duration", duration).put("position", s.position).put("speed", s.playbackSpeed)
            .put("at", System.currentTimeMillis() - (SystemClock.elapsedRealtime() - s.lastPositionUpdateTime))
        return out
    }

    // Album art as a small JPEG data URL, encoded once per picture. Art the app gives only as a web address
    // is left out, so Home still makes no requests outside the network bar the update check.
    // Spotify sends each new song several times over its first second, alternately with and without the
    // cover; a song keeps the cover it was last sent with, so the page doesn't blink between them.
    private var artFrom: Any? = null
    private var artSong = ""
    private var artUrl = ""
    private fun art(m: MediaMetadata): String {
        val song = "${title(m)}\u0000${m.getString(MediaMetadata.METADATA_KEY_ARTIST)}"
        val bitmap = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            .firstNotNullOfOrNull { m.getBitmap(it) }?.takeUnless { it.isRecycled } ?: m.description?.iconBitmap
        val uri = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .firstNotNullOfOrNull { m.getString(it)?.takeIf { s -> s.isNotBlank() } } ?: m.description?.iconUri?.toString()
        val from: Any? = bitmap ?: uri
        if (from == null && song == artSong) return artUrl
        // the same picture arrives as a new Bitmap with each update
        val same = from === artFrom || (from is String && from == artFrom) ||
            (from is Bitmap && (artFrom as? Bitmap)?.takeUnless { it.isRecycled }?.sameAs(from) == true)
        artSong = song
        if (same) return artUrl
        artFrom = from
        val picture = bitmap ?: uri?.takeIf { it.startsWith("content:") || it.startsWith("android.resource:") || it.startsWith("file:") }?.let {
            try { contentResolver.openInputStream(Uri.parse(it))?.use { s -> BitmapFactory.decodeStream(s) } } catch (e: Exception) { null }
        }
        artUrl = picture?.let { p ->
            // big enough for the idle screen's record label (saver.js), small enough to send in a moment
            val scale = minOf(1f, 640f / maxOf(p.width, p.height))
            val small = if (scale < 1f) Bitmap.createScaledBitmap(p, (p.width * scale).toInt(), (p.height * scale).toInt(), true) else p
            val jpeg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            "data:image/jpeg;base64," + Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP)
        } ?: ""
        return artUrl
    }

    // Home has nowhere to go back to; Back only closes the page's own panels.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_UP) web.evaluateJavascript("window.back && back()", null)
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    inner class Bridge {
        // Stock Sony/Google surfaces are left out; YouTube stays.
        private fun hidden(pkg: String) = pkg == packageName ||
            pkg.startsWith("com.sony.") ||
            (pkg.startsWith("com.google.") && !pkg.startsWith("com.google.android.youtube.tv")) ||
            pkg.startsWith("com.vewd.") || // Sony's bundled browser
            pkg == "com.android.vending" || pkg == "com.android.tv.settings"

        // Starting order until the page's own most-recently-opened list takes over.
        private val preferred = listOf(
            "com.netflix.ninja", "com.google.android.youtube.tv", "org.smarttube.beta", "com.plexapp.android",
            "com.spotify.tv.android", "au.com.kayosports.tv", "au.com.streamotion.ares.tv",
            "com.amazon.amazonvideo.livingroom", "au.net.abc.iview", "com.sbs.ondemand.tv",
            "au.com.ninenow.ctv", "au.com.tenplay", "com.swm.live", "au.com.optus.sport.androidtv",
        )
        private fun order(pkg: String) = preferred.indexOf(pkg).let { if (it < 0) preferred.size else it }

        @JavascriptInterface
        fun apps(): String {
            val pm = packageManager
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            val out = JSONArray()
            pm.queryIntentActivities(main, 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString().trim() }
                .distinctBy { it.first }
                .filterNot { hidden(it.first) }
                .sortedWith(compareBy({ order(it.first) }, { it.second.lowercase() }))
                .forEach { (pkg, label) -> out.put(JSONObject().put("pkg", pkg).put("label", label)) }
            return out.toString()
        }

        // An app's launcher icon as a square PNG data URL, drawn at twice the size the page shows it.
        // Kept per install, so an app that updates its icon gets the new one.
        private val icons = HashMap<String, String>()

        @JavascriptInterface
        fun icon(pkg: String): String {
            val pm = packageManager
            val stamp = try { pm.getPackageInfo(pkg, 0).lastUpdateTime } catch (e: Exception) { return "" }
            return icons.getOrPut("$pkg@$stamp") {
                val drawable = try {
                    pm.getLeanbackLaunchIntentForPackage(pkg)?.let { pm.getActivityIcon(it) } ?: pm.getApplicationIcon(pkg)
                } catch (e: Exception) { return "" }
                val bitmap = Bitmap.createBitmap(224, 224, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                if (drawable is AdaptiveIconDrawable) {
                    // Drawn unmasked and square, so the page picks the shape. The layers are 1.5x the visible icon.
                    listOfNotNull(drawable.background, drawable.foreground).forEach { it.setBounds(-56, -56, 280, 280); it.draw(canvas) }
                } else {
                    drawable.setBounds(0, 0, 224, 224)
                    drawable.draw(canvas)
                }
                val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                "data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)
            }
        }

        // One entry per connected HDMI port, named after the HDMI-CEC device on it ("SHIELD") when
        // there is one, else the port's own name ("PC", "HDMI 2").
        @JavascriptInterface
        fun inputs(): String {
            val tim = getSystemService(TvInputManager::class.java) ?: return "[]"
            val all = tim.tvInputList.filter { it.type == TvInputInfo.TYPE_HDMI }
            val ports = all.filter { it.parentId == null }
                .associateBy { portNumber(it.loadLabel(this@HomeActivity).toString()) }
            val children = all.filter { it.parentId != null }.groupBy { it.parentId }
            val cec = cachedCecNames() // port -> device name; refreshed in the background
            refreshCecNames()

            val out = JSONArray()
            ports.toSortedMap(compareBy { it }).forEach { (port, info) ->
                if (port < 0) return@forEach
                val child = children[info.id]?.firstOrNull()
                val connected = tim.getInputState(info.id) == TvInputManager.INPUT_STATE_CONNECTED || child != null
                if (!connected) return@forEach
                val portName = "HDMI $port"
                val custom = info.loadCustomLabel(this@HomeActivity)?.toString()?.takeIf { it.isNotBlank() }
                val device = cec[port] ?: child?.loadLabel(this@HomeActivity)?.toString()?.takeIf { it.isNotBlank() }
                out.put(JSONObject()
                    .put("id", (child ?: info).id) // the CEC child input selects the device itself
                    .put("label", device ?: custom ?: portName)
                    .put("sub", if (device != null || custom != null) portName else null))
            }
            return out.toString()
        }

        private fun portNumber(label: String) = Regex("""HDMI\s*(\d+)""").find(label)?.groupValues?.get(1)?.toInt() ?: -1

        // Sony's local REST API answers getCurrentExternalInputsStatus without a pre-shared key, but takes
        // ~1 s, so names are cached and the inputs row is redrawn when they change.
        // (TvInputManager doesn't expose CEC names for audio systems such as an AV receiver.)
        private val prefs by lazy { getSharedPreferences("cec", MODE_PRIVATE) }

        private fun cachedCecNames(): Map<Int, String> =
            prefs.all.mapNotNull { (k, v) -> k.toIntOrNull()?.let { port -> (v as? String)?.let { port to it } } }.toMap()

        private fun refreshCecNames() = Thread {
            val fresh = try {
                val conn = URL("http://127.0.0.1/sony/avContent").openConnection() as HttpURLConnection
                conn.connectTimeout = 2000; conn.readTimeout = 4000
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.outputStream.use { it.write("""{"method":"getCurrentExternalInputsStatus","id":1,"params":[],"version":"1.0"}""".toByteArray()) }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val list = JSONObject(body).getJSONArray("result").getJSONArray(0)
                (0 until list.length()).map { list.getJSONObject(it) }
                    .filter { it.optString("uri").startsWith("extInput:cec") && it.optBoolean("connection") }
                    .mapNotNull { o -> Regex("""port=(\d+)""").find(o.getString("uri"))?.groupValues?.get(1)?.toInt()?.let { it to o.getString("title") } }
                    .toMap()
            } catch (e: Exception) { return@Thread }
            if (fresh == cachedCecNames()) return@Thread
            prefs.edit().clear().apply { fresh.forEach { (port, name) -> putString(port.toString(), name) } }.apply()
            runOnUiThread { web.evaluateJavascript("window.refreshInputs && refreshInputs()", null) }
        }.start()

        /** What's playing, as last sent to nowPlaying(), or null; the page asks once as it loads. */
        @JavascriptInterface
        fun nowPlaying(): String = playing

        @JavascriptInterface
        fun launch(pkg: String) = runOnUiThread {
            packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }

        @JavascriptInterface
        fun input(id: String) = runOnUiThread {
            val view = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (view.resolveActivity(packageManager) != null) startActivity(view)
        }

        @JavascriptInterface
        fun settings() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        // The word clock's letters, drawn at the panel's own resolution; the page says what's lit (wordclock.js)
        @JavascriptInterface
        fun clockShow(letters: String) = runOnUiThread { clock.show(letters) }

        @JavascriptInterface
        fun clockLight(json: String) = runOnUiThread { clock.light(JSONObject(json)) }

        @JavascriptInterface
        fun clockHide() = runOnUiThread { clock.hide() }

        // Customise → Idle → Google screensaver: while Home is on screen, keep Android's screensaver (ambient
        // mode) from starting over it. The flag only holds while this window is showing, so other apps keep theirs.
        @JavascriptInterface
        fun keepAwake(on: Boolean) = runOnUiThread {
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Updates come from GitHub Releases, the only request that leaves the local network.
        @JavascriptInterface
        fun version(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

        /** Answers updateStatus({latest}) with the newer version, or null when this one is the latest. */
        @JavascriptInterface
        fun checkUpdate() = Thread {
            try {
                val latest = latestRelease().getString("tag_name").removePrefix("v")
                updateStatus(JSONObject().put("latest", if (newer(latest, version())) latest else JSONObject.NULL))
            } catch (e: Exception) { updateMessage("Couldn't reach GitHub") }
        }.start()

        /** Downloads the release APK, checks it against SHA256SUMS.txt and hands it to Android to install. */
        @JavascriptInterface
        fun installUpdate() {
            if (!packageManager.canRequestPackageInstalls()) {
                runOnUiThread {
                    val allow = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                    val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS)
                    startActivity((if (allow.resolveActivity(packageManager) != null) allow else fallback).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                updateMessage("Allow Blacklevel to install apps, then try again")
                return
            }
            Thread {
                try {
                    val release = latestRelease()
                    val version = release.getString("tag_name").removePrefix("v")
                    val name = "BlacklevelHome-$version.apk"
                    val assets = release.getJSONArray("assets").let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
                        .associate { it.getString("name") to it.getString("browser_download_url") }
                    val url = assets[name] ?: throw Exception("$version has no APK")
                    val sums = assets["SHA256SUMS.txt"] ?: throw Exception("$version has no checksums")
                    // Only GitHub's own download links; it redirects them to its CDN, which get() follows.
                    if (listOf(url, sums).any { URL(it).run { protocol != "https" || host != "github.com" } })
                        throw Exception("$version's downloads aren't on GitHub")
                    updateMessage("Downloading $version…")
                    val apk = get(url)
                    // No line for this APK (expected null) fails here too
                    val expected = String(get(sums)).lines().firstOrNull { it.endsWith(" $name") }?.substringBefore(" ")
                    val actual = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
                    if (expected != actual) throw Exception("The download didn't match its checksum")
                    install(apk)
                    updateMessage("Installing $version…")
                } catch (e: Exception) { updateMessage(e.message ?: "Update failed") }
            }.start()
        }

        private fun install(apk: ByteArray) {
            val installer = packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                // Android 12+ may skip the confirmation for an app updating itself
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("home.apk", 0, apk.size.toLong()).use { out -> out.write(apk); session.fsync(out) }
                val done = Intent(INSTALLED).setPackage(packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(this@HomeActivity, id, done, flags).intentSender)
            }
        }

        private fun latestRelease(): JSONObject = JSONObject(String(get(RELEASES, "application/vnd.github+json")))

        /** The body of a GET; anything but a 2xx throws, so an error page is never read as the answer. */
        private fun get(url: String, accept: String? = null): ByteArray {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000; conn.readTimeout = 15000
            accept?.let { conn.setRequestProperty("Accept", it) }
            if (conn.responseCode !in 200..299) throw Exception("GitHub answered ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes() }
        }

        private fun newer(a: String, b: String): Boolean {
            val x = a.split(".").map { it.toIntOrNull() ?: 0 }
            val y = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val l = x.getOrElse(i) { 0 }; val r = y.getOrElse(i) { 0 }
                if (l != r) return l > r
            }
            return false
        }
    }

    companion object {
        private const val RELEASES = "https://api.github.com/repos/itsonlyjames/blacklevel/releases/latest"
        private const val INSTALLED = "io.github.itsonlyjames.blacklevel.INSTALLED"
        // skipping and connecting pass through on the way to the next song, so they count as playing
        private val SHOWING = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING,
            PlaybackState.STATE_CONNECTING, PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM)
    }
}
