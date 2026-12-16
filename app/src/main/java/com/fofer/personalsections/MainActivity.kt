package com.fofer.personalsections

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity

/**
 * Home. Opens setup on first launch.
 *
 * Can be set up from a computer with adb, so nobody has to type on the TV:
 *   adb shell am start -n com.fofer.personalsections/.MainActivity \
 *     --es server http://100.x.y.z:8089 --es section 28
 * For more than one section, list them with commas: --es section 27,28
 */
class MainActivity : FragmentActivity() {
    // Text size setting.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TextScale.wrap(newBase))
    }

    companion object {
        const val EXTRA_SERVER = "server"
        const val EXTRA_SECTION = "section"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyExtras(intent)
        if (!Prefs.isSetUp(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_container)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.container, MainFragment())
                .commit()
        }
    }

    private var textSizeAtStart = -1

    override fun onResume() {
        super.onResume()
        // Text size changed in Settings: draw home again at the new size.
        val now = Prefs.textSize(this)
        if (textSizeAtStart >= 0 && now != textSizeAtStart) {
            textSizeAtStart = now
            recreate()
            return
        }
        textSizeAtStart = now
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (applyExtras(intent)) recreate()
    }

    /** Saves a server and sections passed in the launch intent. Returns true if anything changed. */
    private fun applyExtras(i: Intent?): Boolean {
        if (i == null) return false
        val server = i.getStringExtra(EXTRA_SERVER)?.trim().orEmpty()
        val section = i.getStringExtra(EXTRA_SECTION)?.trim().orEmpty()
        i.removeExtra(EXTRA_SERVER)
        i.removeExtra(EXTRA_SECTION)
        if (server.isEmpty() && section.isEmpty()) return false
        val ids = if (section.isEmpty()) Prefs.sectionIds(this) else Prefs.parseIds(section)
        Prefs.save(
            this,
            server.ifEmpty { Prefs.server(this) },
            ids,
            if (section.isEmpty()) Prefs.sectionTitle(this) else if (ids.size > 1) Prefs.MULTI_TITLE else "",
        )
        Repo.clear(this)
        return true
    }
}
