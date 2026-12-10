package dev.droidagent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import dev.droidagent.core.Assistant
import dev.droidagent.core.AssistantRole
import dev.droidagent.ui.Appearance
import dev.droidagent.ui.Card
import dev.droidagent.ui.Stage
import dev.droidagent.ui.Tokens
import dev.droidagent.ui.pressable
import dev.droidagent.ui.text

/**
 * The app's own screen. Until the assistant has what it needs, a three-step setup;
 * after that, the same sheet as the overlay, so there is only one assistant UI.
 */
class MainActivity : Activity(), Stage.Listener {

    private lateinit var tokens: Tokens
    private lateinit var permissions: PermissionRows
    private var showingSetup: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tokens = Tokens(this)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** Swap between setup and the stage as permissions change. */
    private fun refresh() {
        val needsSetup = PermissionRows(this, tokens).missing > 0
        if (needsSetup != showingSetup) {
            showingSetup = needsSetup
            if (needsSetup) showSetup() else showStage()
        }
        if (needsSetup) permissions.render()
    }

    /** Leaving the screen ends the conversation: no hidden sessions eating the free quota. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) Assistant.stop()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Calling onResume() here would replay the lifecycle callback; just re-check.
        refresh()
    }

    override fun onLineTapped() {
        if (AssistantRole.hasMicrophone(this)) Assistant.toggle(this)
    }

    private fun showSetup() {
        permissions = PermissionRows(this, tokens)
        val (page, column) = Card.page(this, tokens, back = null, onBack = {}, title = getString(R.string.setup_title),
            body = getString(R.string.setup_body))
        permissions.addTo(Card.card(column, tokens, Appearance(this)))
        setContentView(page)
    }

    private fun showStage() {
        val stage = Stage(this, tokens, Appearance(this), allowOrb = false, listener = this).apply { show() }
        val settings = text(tokens, color = tokens.muted).apply {
            text = getString(R.string.settings)
            setPadding(tokens.gutter, tokens.gutter, tokens.gutter, tokens.gutter)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            pressable()
        }
        setContentView(FrameLayout(this).apply {
            addView(stage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(FrameLayout(context).apply {
                fitsSystemWindows = true
                addView(settings, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END,
                ))
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        })
    }
}
