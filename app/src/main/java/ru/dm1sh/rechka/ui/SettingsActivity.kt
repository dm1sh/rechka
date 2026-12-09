package ru.dm1sh.rechka.ui

import android.content.Intent
import android.os.Bundle
import kotlin.math.roundToInt
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.DynamicColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textview.MaterialTextView
import ru.dm1sh.rechka.R
import ru.dm1sh.rechka.overlay.BubbleView
import ru.dm1sh.rechka.service.LiteAccessibilityService
import ru.dm1sh.rechka.util.BubblePlacement
import ru.dm1sh.rechka.util.BubbleScreen
import ru.dm1sh.rechka.util.Prefs
import ru.dm1sh.rechka.util.bubbleScreenMetrics

class SettingsActivity : AppCompatActivity() {

    private lateinit var appFilterSubtitle: MaterialTextView
    private lateinit var previewBubble: BubbleView
    private lateinit var edgeMarginSlider: Slider

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<MaterialToolbar>(R.id.topAppBar)
            .setNavigationOnClickListener { finish() }

        val scroll = findViewById<View>(R.id.scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.updatePadding(bottom = bars.bottom)
            insets
        }

        // Preview bubble — real BubbleView right in Settings, so slider
        // changes are visible immediately without opening a chat. Initial
        // alpha is read here so the first paint matches stored prefs;
        // size/scale comes from BubbleView's own Prefs read in init.
        previewBubble = findViewById(R.id.previewBubble)
        previewBubble.setIdleAlpha(Prefs.getBubbleAlpha(this))
        edgeMarginSlider = findViewById(R.id.edgeMarginSlider)
        edgeMarginSlider.valueFrom = Prefs.BUBBLE_EDGE_MARGIN_MIN.toFloat()
        edgeMarginSlider.stepSize = Prefs.BUBBLE_EDGE_MARGIN_STEP.toFloat()

        val sideGroup = findViewById<MaterialButtonToggleGroup>(R.id.sideToggleGroup)
        // Pre-check the button matching the stored side BEFORE wiring the
        // listener so the initial state doesn't fire a side-change event.
        val initialSideId = if (Prefs.getBubbleSide(this) == Prefs.BUBBLE_SIDE_LEFT)
            R.id.sideLeft else R.id.sideRight
        sideGroup.check(initialSideId)
        applyPreviewSide(previewBubble, Prefs.getBubbleSide(this))
        refreshBubblePlacement()
        sideGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val side = if (checkedId == R.id.sideLeft) Prefs.BUBBLE_SIDE_LEFT
                       else Prefs.BUBBLE_SIDE_RIGHT
            Prefs.setBubbleSide(this, side)
            applyPreviewSide(previewBubble, side)
            refreshBubblePlacement()
            LiteAccessibilityService.instance?.applyBubbleSideFromPrefs()
        }

        val sizeSlider = findViewById<Slider>(R.id.sizeSlider)
        sizeSlider.valueFrom = Prefs.BUBBLE_SIZE_MIN
        sizeSlider.valueTo = Prefs.BUBBLE_SIZE_MAX
        sizeSlider.value = Prefs.getBubbleSize(this)
        // Show the slider label as a percent of the base size (1.0 = 100%)
        // instead of the raw float — it's the universal pattern for these
        // kinds of UI controls and reads better than "0.85".
        sizeSlider.setLabelFormatter { value -> "${(value * 100).roundToInt()}%" }
        sizeSlider.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            Prefs.setBubbleSize(this, value)
            previewBubble.applySizeScaleFromPrefs()
            refreshBubblePlacement()
            // Size change requires a relayout — simplest is to rebuild the
            // bubble view, same as how wallpaper-colour changes are handled.
            LiteAccessibilityService.instance?.applyBubbleSizeFromPrefs()
        }

        val transparencySlider = findViewById<Slider>(R.id.transparencySlider)
        transparencySlider.valueFrom = Prefs.BUBBLE_ALPHA_MIN
        transparencySlider.valueTo = Prefs.BUBBLE_ALPHA_MAX
        transparencySlider.value = Prefs.getBubbleAlpha(this)
        // Same percent formatting — alpha 0.857 → "86%", much easier to
        // read than "0.857" or "0.142857".
        transparencySlider.setLabelFormatter { value -> "${(value * 100).roundToInt()}%" }
        transparencySlider.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            Prefs.setBubbleAlpha(this, value)
            previewBubble.setIdleAlpha(value)
            // Service might be off right now (onboarding not finished, or user
            // disabled it). If it's on, nudge it so the overlay bubble reflects
            // the change immediately — no need to toggle or reopen anything.
            LiteAccessibilityService.instance?.applyBubbleAlphaFromPrefs()
        }

        edgeMarginSlider.setLabelFormatter { value ->
            if (value == edgeMarginSlider.valueTo) getString(R.string.settings_bubble_edge_margin_center)
            else "${value.toInt()} dp"
        }
        edgeMarginSlider.addOnChangeListener { slider, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val marginDp = value.toInt()
            Prefs.setBubbleEdgeMargin(this, marginDp, centered = value == slider.valueTo)
            updatePreviewPosition()
            LiteAccessibilityService.instance?.applyBubbleEdgeMarginFromPrefs()
        }
        edgeMarginSlider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) {
                // The stored absolute value may have been temporarily clamped
                // to the last stop after a resize. A deliberate tap there should
                // select persistent centring even if the thumb didn't move.
                if (slider.value == slider.valueTo && !Prefs.isBubbleHorizontallyCentered(this@SettingsActivity)) {
                    Prefs.setBubbleEdgeMargin(this@SettingsActivity, slider.value.toInt(), centered = true)
                    updatePreviewPosition()
                    LiteAccessibilityService.instance?.applyBubbleEdgeMarginFromPrefs()
                }
            }
        })
        (previewBubble.parent as? View)?.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) refreshBubblePlacement()
        }
        previewBubble.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) updatePreviewPosition()
        }

        val hapticsSwitch = findViewById<MaterialSwitch>(R.id.hapticsSwitch)
        val hapticsRow = findViewById<View>(R.id.hapticsRow)

        hapticsSwitch.isChecked = Prefs.isHapticsEnabled(this)
        hapticsSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setHapticsEnabled(this, checked)
        }
        hapticsRow.setOnClickListener { hapticsSwitch.toggle() }

        val hideInSearchSwitch = findViewById<MaterialSwitch>(R.id.hideInSearchSwitch)
        val hideInSearchRow = findViewById<View>(R.id.hideInSearchRow)

        hideInSearchSwitch.isChecked = Prefs.isHideInSearchEnabled(this)
        hideInSearchSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setHideInSearchEnabled(this, checked)
        }
        hideInSearchRow.setOnClickListener { hideInSearchSwitch.toggle() }

        val bubbleLockSwitch = findViewById<MaterialSwitch>(R.id.bubbleLockSwitch)
        val bubbleLockRow = findViewById<View>(R.id.bubbleLockRow)

        bubbleLockSwitch.isChecked = Prefs.isBubblePositionLocked(this)
        bubbleLockSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setBubblePositionLocked(this, checked)
        }
        bubbleLockRow.setOnClickListener { bubbleLockSwitch.toggle() }

        val voiceSuffixSwitch = findViewById<MaterialSwitch>(R.id.voiceSuffixSwitch)
        val voiceSuffixRow = findViewById<View>(R.id.voiceSuffixRow)

        voiceSuffixSwitch.isChecked = Prefs.isVoiceSuffixEnabled(this)
        voiceSuffixSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setVoiceSuffixEnabled(this, checked)
        }
        voiceSuffixRow.setOnClickListener { voiceSuffixSwitch.toggle() }

        val imeAutoStartSwitch = findViewById<MaterialSwitch>(R.id.imeAutoStartSwitch)
        val imeAutoStartRow = findViewById<View>(R.id.imeAutoStartRow)
        imeAutoStartSwitch.isChecked = Prefs.isImeAutoStartEnabled(this)
        imeAutoStartSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setImeAutoStartEnabled(this, checked)
        }
        imeAutoStartRow.setOnClickListener { imeAutoStartSwitch.toggle() }

        val imeWalkieSwitch = findViewById<MaterialSwitch>(R.id.imeWalkieSwitch)
        val imeWalkieRow = findViewById<View>(R.id.imeWalkieRow)
        imeWalkieSwitch.isChecked = Prefs.isImeWalkieTalkieEnabled(this)
        imeWalkieSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setImeWalkieTalkieEnabled(this, checked)
        }
        imeWalkieRow.setOnClickListener { imeWalkieSwitch.toggle() }

        val imeRepeatDeleteSwitch = findViewById<MaterialSwitch>(R.id.imeRepeatDeleteSwitch)
        val imeRepeatDeleteRow = findViewById<View>(R.id.imeRepeatDeleteRow)
        imeRepeatDeleteSwitch.isChecked = Prefs.isImeRepeatDeleteEnabled(this)
        imeRepeatDeleteSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setImeRepeatDeleteEnabled(this, checked)
        }
        imeRepeatDeleteRow.setOnClickListener { imeRepeatDeleteSwitch.toggle() }

        val fileVadSwitch = findViewById<MaterialSwitch>(R.id.fileVadSwitch)
        val fileVadRow = findViewById<View>(R.id.fileVadRow)
        fileVadSwitch.isChecked = Prefs.isFileVadEnabled(this)
        fileVadSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setFileVadEnabled(this, checked)
        }
        fileVadRow.setOnClickListener { fileVadSwitch.toggle() }

        val keepScreenSwitch = findViewById<MaterialSwitch>(R.id.keepScreenSwitch)
        val keepScreenRow = findViewById<View>(R.id.keepScreenRow)
        val keepScreenBody = findViewById<MaterialTextView>(R.id.keepScreenBody)
        val autoStopRow = findViewById<View>(R.id.autoStopRow)
        val autoStopDivider = findViewById<View>(R.id.autoStopDivider)
        val autoStopGroup = findViewById<MaterialButtonToggleGroup>(R.id.autoStopToggleGroup)

        // Show/hide the auto-stop picker based on the keep-screen-on toggle.
        // When the toggle is OFF the system screen timeout already kills the
        // session via screenOffReceiver well before any wall-clock cap could
        // fire, so the picker would just be confusing dead UI.
        fun applyAutoStopVisibility(keepScreenOn: Boolean) {
            autoStopDivider.visibility = if (keepScreenOn) View.VISIBLE else View.GONE
            autoStopRow.visibility = if (keepScreenOn) View.VISIBLE else View.GONE
        }
        fun applyKeepScreenBody(checked: Boolean) {
            keepScreenBody.setText(
                if (checked) R.string.settings_keep_screen_body_on
                else R.string.settings_keep_screen_body_off
            )
        }

        keepScreenSwitch.isChecked = Prefs.isKeepScreenOnEnabled(this)
        applyKeepScreenBody(keepScreenSwitch.isChecked)
        applyAutoStopVisibility(keepScreenSwitch.isChecked)
        keepScreenSwitch.setOnCheckedChangeListener { _, checked ->
            Prefs.setKeepScreenOnEnabled(this, checked)
            applyKeepScreenBody(checked)
            applyAutoStopVisibility(checked)
        }
        keepScreenRow.setOnClickListener { keepScreenSwitch.toggle() }

        autoStopGroup.check(when (Prefs.getAutoStopMinutes(this)) {
            Prefs.AUTO_STOP_15M -> R.id.autoStop15m
            Prefs.AUTO_STOP_3H -> R.id.autoStop3h
            Prefs.AUTO_STOP_OFF -> R.id.autoStopOff
            else -> R.id.autoStop1h
        })
        autoStopGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val minutes = when (checkedId) {
                R.id.autoStop15m -> Prefs.AUTO_STOP_15M
                R.id.autoStop3h -> Prefs.AUTO_STOP_3H
                R.id.autoStopOff -> Prefs.AUTO_STOP_OFF
                else -> Prefs.AUTO_STOP_1H
            }
            Prefs.setAutoStopMinutes(this, minutes)
        }

        // Pause length — VAD silence threshold preset. "Короткая" preselects
        // for existing users (matches what shipped before 1.0.7); their
        // experience is unchanged unless they actively switch.
        val pauseGroup = findViewById<MaterialButtonToggleGroup>(R.id.pauseToggleGroup)
        val pauseHint = findViewById<MaterialTextView>(R.id.pauseHint)
        val initialPause = Prefs.getPauseLength(this)
        pauseGroup.check(when (initialPause) {
            Prefs.PAUSE_MEDIUM -> R.id.pauseMedium
            Prefs.PAUSE_LONG -> R.id.pauseLong
            else -> R.id.pauseShort
        })
        pauseHint.setText(hintForPause(initialPause))
        pauseGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val value = when (checkedId) {
                R.id.pauseMedium -> Prefs.PAUSE_MEDIUM
                R.id.pauseLong -> Prefs.PAUSE_LONG
                else -> Prefs.PAUSE_SHORT
            }
            Prefs.setPauseLength(this, value)
            pauseHint.setText(hintForPause(value))
        }

        findViewById<View>(R.id.dictionaryRow).setOnClickListener {
            startActivity(Intent(this, DictionaryActivity::class.java))
        }

        appFilterSubtitle = findViewById(R.id.appFilterSubtitle)
        findViewById<View>(R.id.appFilterRow).setOnClickListener {
            startActivity(Intent(this, AppFilterActivity::class.java))
        }

        findViewById<View>(R.id.benchmarkRow).setOnClickListener {
            startActivity(Intent(this, BenchmarkActivity::class.java))
        }

        findViewById<MaterialButton>(R.id.resetButton).setOnClickListener {
            // Reset all customisation prefs to project defaults. Sliders and
            // switch update via setValue/isChecked (no fromUser flag → our
            // addOnChangeListener sees fromUser=false and skips the side-
            // effects), so we apply preview + overlay changes manually after.
            // Dictionary text + enabled flag are NOT reset — wiping the user's
            // hand-curated word list from a generic "Reset" button would be
            // surprising; the dictionary screen has its own clear action.
            Prefs.setBubbleSize(this, Prefs.BUBBLE_SIZE_DEFAULT)
            Prefs.setBubbleAlpha(this, Prefs.BUBBLE_ALPHA_DEFAULT)
            Prefs.setBubbleEdgeMargin(this, Prefs.BUBBLE_EDGE_MARGIN_DEFAULT)
            Prefs.setHapticsEnabled(this, false)
            Prefs.setHideInSearchEnabled(this, false)
            Prefs.setBubbleSide(this, Prefs.BUBBLE_SIDE_RIGHT)
            // Reset Y too — "factory defaults" should put the bubble back to
            // the centre. A user who deliberately positioned it isn't going
            // to hit Reset; anyone who does expects everything reverted.
            Prefs.setBubbleY(this, 0)
            Prefs.setPauseLength(this, Prefs.PAUSE_DEFAULT)
            Prefs.setKeepScreenOnEnabled(this, false)
            Prefs.setAutoStopMinutes(this, Prefs.AUTO_STOP_DEFAULT)
            Prefs.setImeAutoStartEnabled(this, true)
            Prefs.setImeWalkieTalkieEnabled(this, false)
            Prefs.setImeRepeatDeleteEnabled(this, false)

            sizeSlider.value = Prefs.BUBBLE_SIZE_DEFAULT
            transparencySlider.value = Prefs.BUBBLE_ALPHA_DEFAULT
            edgeMarginSlider.value = Prefs.BUBBLE_EDGE_MARGIN_DEFAULT.toFloat()
            hapticsSwitch.isChecked = false
            hideInSearchSwitch.isChecked = false
            imeAutoStartSwitch.isChecked = true
            imeWalkieSwitch.isChecked = false
            imeRepeatDeleteSwitch.isChecked = false
            fileVadSwitch.isChecked = true
            sideGroup.check(R.id.sideRight)
            pauseGroup.check(R.id.pauseShort)
            pauseHint.setText(hintForPause(Prefs.PAUSE_DEFAULT))
            keepScreenSwitch.isChecked = false
            applyKeepScreenBody(false)
            applyAutoStopVisibility(false)
            autoStopGroup.check(R.id.autoStop1h)

            previewBubble.applySizeScaleFromPrefs()
            previewBubble.setIdleAlpha(Prefs.BUBBLE_ALPHA_DEFAULT)
            applyPreviewSide(previewBubble, Prefs.BUBBLE_SIDE_RIGHT)
            refreshBubblePlacement()

            LiteAccessibilityService.instance?.applyBubbleSizeFromPrefs()
            LiteAccessibilityService.instance?.applyBubbleAlphaFromPrefs()
            LiteAccessibilityService.instance?.applyBubbleSideFromPrefs()
            LiteAccessibilityService.instance?.applyBubbleEdgeMarginFromPrefs()
            // Position reset — a fresh bubble rebuild picks up the new Y=0.
            LiteAccessibilityService.instance?.applyBubbleSizeFromPrefs()
        }
    }

    override fun onResume() {
        super.onResume()
        updateAppFilterSubtitle()
        // Slider state restored by Android may contain the old screen's range.
        refreshBubblePlacement()
    }

    private fun hintForPause(value: String): Int = when (value) {
        Prefs.PAUSE_MEDIUM -> R.string.settings_pause_hint_medium
        Prefs.PAUSE_LONG -> R.string.settings_pause_hint_long
        else -> R.string.settings_pause_hint_short
    }

    private fun applyPreviewSide(previewBubble: BubbleView, side: String) {
        val lp = previewBubble.layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
        val horizontal = if (side == Prefs.BUBBLE_SIDE_LEFT) android.view.Gravity.START
                         else android.view.Gravity.END
        lp.gravity = horizontal or android.view.Gravity.CENTER_VERTICAL
        previewBubble.layoutParams = lp
    }

    // Use the service's WindowManager, not the possibly split/letterboxed
    // Settings activity. The app context is the fallback while the service is off.
    private fun overlayScreen(): BubbleScreen =
        bubbleScreenMetrics(LiteAccessibilityService.instance ?: applicationContext)

    private fun refreshBubblePlacement() {
        val screen = overlayScreen()
        val fromLeft = Prefs.getBubbleSide(this) == Prefs.BUBBLE_SIDE_LEFT
        val max = BubblePlacement.maxMarginDp(screen, Prefs.getBubbleSize(this), fromLeft)
        val value = if (Prefs.isBubbleHorizontallyCentered(this)) max
                    else Prefs.getBubbleEdgeMargin(this).coerceAtMost(max)
        // Shrink the value before the range; expand the range before the value.
        // Programmatic changes never overwrite the saved absolute offset.
        if (edgeMarginSlider.value > max) edgeMarginSlider.value = max.toFloat()
        if (edgeMarginSlider.valueTo != max.toFloat()) edgeMarginSlider.valueTo = max.toFloat()
        if (edgeMarginSlider.value != value.toFloat()) edgeMarginSlider.value = value.toFloat()
        updatePreviewPosition(screen)
    }

    private fun updatePreviewPosition(screen: BubbleScreen = overlayScreen()) {
        val parent = previewBubble.parent as? View ?: return
        if (parent.width <= 0) return // Recomputed on the first layout.
        val scale = Prefs.getBubbleSize(this)
        val previewWidth = previewBubble.width.takeIf { it > 0 }
            ?: BubblePlacement.viewSizePx(previewBubble.resources.displayMetrics.density, scale)
        previewBubble.translationX = BubblePlacement.previewTranslationPx(
            screen = screen,
            scale = scale,
            fromLeft = Prefs.getBubbleSide(this) == Prefs.BUBBLE_SIDE_LEFT,
            marginDp = Prefs.getBubbleEdgeMargin(this),
            centerSelected = Prefs.isBubbleHorizontallyCentered(this),
            previewWidthPx = parent.width,
            previewViewWidthPx = previewWidth,
        )
    }

    private fun updateAppFilterSubtitle() {
        val mode = Prefs.getAppFilterMode(this)
        val count = Prefs.getAppFilterPackages(this).size
        appFilterSubtitle.text = when {
            count == 0 -> getString(R.string.settings_app_filter_body_all)
            mode == Prefs.APP_FILTER_WHITELIST ->
                getString(R.string.settings_app_filter_body_whitelist, count)
            else ->
                getString(R.string.settings_app_filter_body_blacklist, count)
        }
    }
}
