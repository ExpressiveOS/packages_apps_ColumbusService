/*
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.protonaosp.columbus.widget

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settingslib.widget.theme.R as themeR
import java.lang.ref.WeakReference
import org.protonaosp.columbus.R

class QuickTapFeedbackPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(context, attrs) {

    private val handler = Handler(Looper.getMainLooper())
    private var detectedActive = false
    private var tapCount = 0

    private var boundRootRef: WeakReference<View>? = null

    private val resetRunnable = Runnable {
        detectedActive = false
        applyVisualState(animate = false)
    }

    init {
        layoutResource = R.layout.preference_quick_tap_feedback
        isSelectable = false
        isPersistent = false
    }

    fun triggerGestureFeedback() {
        if (!isEnabled) return
        tapCount++
        detectedActive = true
        handler.removeCallbacks(resetRunnable)
        applyVisualState(animate = !isReducedMotion())
        handler.postDelayed(resetRunnable, FEEDBACK_HOLD_MS)
    }

    fun clearPendingAnimations() {
        handler.removeCallbacks(resetRunnable)
        val root = currentBoundRoot() ?: return
        cancelViewAnimators(root)
    }

    override fun onDetached() {
        clearPendingAnimations()
        boundRootRef = null
        super.onDetached()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val root = holder.itemView
        cancelViewAnimators(root)
        root.setTag(R.id.quick_tap_icon_badge, this)
        boundRootRef = WeakReference(root)
        root.alpha = if (isEnabled) 1f else 0.75f
        applyVisualState(animate = false, targetRoot = root)
    }

    private fun currentBoundRoot(): View? {
        val root = boundRootRef?.get() ?: return null
        if (!root.isAttachedToWindow || root.getTag(R.id.quick_tap_icon_badge) !== this) {
            return null
        }
        return root
    }

    private fun cancelViewAnimators(root: View) {
        root.findViewById<View>(R.id.quick_tap_icon_badge)?.let { badge ->
            badge.animate().withEndAction(null).cancel()
            badge.scaleX = 1f
            badge.scaleY = 1f
        }
        root.findViewById<View>(R.id.quick_tap_status_pill)?.let { pill ->
            pill.animate().withEndAction(null).cancel()
            pill.scaleX = 1f
            pill.scaleY = 1f
        }
    }

    private fun applyVisualState(animate: Boolean, targetRoot: View? = currentBoundRoot()) {
        val root = targetRoot ?: return
        val badge = root.findViewById<View>(R.id.quick_tap_icon_badge)
        val icon = root.findViewById<ImageView>(R.id.quick_tap_icon)
        val pill = root.findViewById<TextView>(R.id.quick_tap_status_pill)
        val title = root.findViewById<TextView>(android.R.id.title)

        val active = detectedActive && isEnabled
        val badgeCornerDp = if (active) 22f else 14f
        val density = context.resources.displayMetrics.density

        val badgeBgColor = context.getColor(
            if (active) {
                themeR.color.settingslib_materialColorPrimary
            } else {
                themeR.color.settingslib_materialColorSecondaryContainer
            }
        )
        val badgeFgColor = context.getColor(
            if (active) {
                themeR.color.settingslib_materialColorOnPrimary
            } else {
                themeR.color.settingslib_materialColorOnSecondaryContainer
            }
        )

        val pillBgColor = context.getColor(
            if (active) {
                themeR.color.settingslib_materialColorPrimaryContainer
            } else {
                themeR.color.settingslib_materialColorSecondaryContainer
            }
        )
        val pillFgColor = context.getColor(
            if (active) {
                themeR.color.settingslib_materialColorOnPrimaryContainer
            } else {
                themeR.color.settingslib_materialColorOnSecondaryContainer
            }
        )

        (badge?.background?.mutate() as? GradientDrawable)?.apply {
            setColor(badgeBgColor)
            cornerRadius = badgeCornerDp * density
        }
        icon?.imageTintList = ColorStateList.valueOf(badgeFgColor)

        (pill?.background?.mutate() as? GradientDrawable)?.setColor(pillBgColor)
        pill?.setTextColor(pillFgColor)
        pill?.fontFeatureSettings = "tnum"
        pill?.text = when {
            !isEnabled -> context.getString(R.string.settings_entry_summary_off)
            active -> context.getString(R.string.setting_tap_feedback_detected_pill, tapCount)
            tapCount > 0 -> context.getString(R.string.setting_tap_feedback_count_pill, tapCount)
            else -> context.getString(R.string.setting_tap_feedback_ready_pill)
        }

        title?.text = if (active) {
            context.getString(R.string.gesture_detected)
        } else {
            getTitle()
        }

        badge?.animate()?.withEndAction(null)?.cancel()
        pill?.animate()?.withEndAction(null)?.cancel()

        if (animate && badge != null && pill != null) {
            badge.scaleX = 0.84f
            badge.scaleY = 0.84f
            badge.animate()
                .scaleX(1.08f)
                .scaleY(1.08f)
                .setDuration(180L)
                .setInterpolator(OvershootInterpolator(2.2f))
                .withEndAction {
                    if (currentBoundRoot() === root) {
                        badge.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(140L)
                            .start()
                    }
                }
                .start()

            pill.scaleX = 0.92f
            pill.scaleY = 0.92f
            pill.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(200L)
                .setInterpolator(OvershootInterpolator(1.8f))
                .start()
        } else {
            badge?.scaleX = 1f
            badge?.scaleY = 1f
            pill?.scaleX = 1f
            pill?.scaleY = 1f
        }
    }

    private fun isReducedMotion(): Boolean {
        if (!ValueAnimator.areAnimatorsEnabled()) return true
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        return scale == 0f
    }

    companion object {
        private const val FEEDBACK_HOLD_MS = 1600L
    }
}
