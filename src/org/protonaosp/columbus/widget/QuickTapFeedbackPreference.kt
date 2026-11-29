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
import android.widget.ImageView
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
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
    private val activeSprings = mutableListOf<SpringAnimation>()
    private var badgeCornerAnimator: ValueAnimator? = null
    private var currentBadgeCornerDp: Float = RESTING_CORNER_DP

    private val resetRunnable = Runnable {
        detectedActive = false
        applyVisualState(animate = !isReducedMotion())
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
        cancelActiveAnimators()
        val root = currentBoundRoot() ?: return
        resetViewScales(root)
    }

    override fun onDetached() {
        clearPendingAnimations()
        boundRootRef = null
        super.onDetached()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val root = holder.itemView
        cancelActiveAnimators()
        resetViewScales(root)
        root.setTag(R.id.quick_tap_icon_badge, this)
        boundRootRef = WeakReference(root)
        root.alpha = if (isEnabled) 1f else DISABLED_ALPHA
        applyVisualState(animate = false, targetRoot = root)
    }

    private fun currentBoundRoot(): View? {
        val root = boundRootRef?.get() ?: return null
        if (!root.isAttachedToWindow || root.getTag(R.id.quick_tap_icon_badge) !== this) {
            return null
        }
        return root
    }

    private fun cancelActiveAnimators() {
        activeSprings.forEach { it.cancel() }
        activeSprings.clear()
        badgeCornerAnimator?.cancel()
        badgeCornerAnimator = null
    }

    private fun resetViewScales(root: View) {
        root.findViewById<View>(R.id.quick_tap_icon_badge)?.let { badge ->
            badge.scaleX = 1f
            badge.scaleY = 1f
        }
        root.findViewById<View>(R.id.quick_tap_status_pill)?.let { pill ->
            pill.scaleX = 1f
            pill.scaleY = 1f
        }
    }

    private fun startExpressiveSpring(
        view: View,
        property: DynamicAnimation.ViewProperty,
        startValue: Float,
        finalPosition: Float,
        dampingRatio: Float,
        stiffness: Float,
    ) {
        val anim = SpringAnimation(view, property, finalPosition).apply {
            setStartValue(startValue)
            spring.dampingRatio = dampingRatio
            spring.stiffness = stiffness
        }
        activeSprings.add(anim)
        anim.start()
    }

    private fun applyVisualState(animate: Boolean, targetRoot: View? = currentBoundRoot()) {
        val root = targetRoot ?: return
        val badge = root.findViewById<View>(R.id.quick_tap_icon_badge)
        val icon = root.findViewById<ImageView>(R.id.quick_tap_icon)
        val pill = root.findViewById<TextView>(R.id.quick_tap_status_pill)
        val title = root.findViewById<TextView>(android.R.id.title)

        val active = detectedActive && isEnabled
        val targetCornerDp = if (active) ACTIVE_CORNER_DP else RESTING_CORNER_DP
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

        val badgeDrawable = badge?.background?.mutate() as? GradientDrawable
        badgeDrawable?.setColor(badgeBgColor)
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

        cancelActiveAnimators()

        if (animate && badge != null && pill != null) {
            if (badgeDrawable != null && currentBadgeCornerDp != targetCornerDp) {
                val startDp = currentBadgeCornerDp
                badgeCornerAnimator = ValueAnimator.ofFloat(startDp, targetCornerDp).apply {
                    duration = CORNER_MORPH_DURATION_MS
                    addUpdateListener { anim ->
                        val dpVal = anim.animatedValue as Float
                        currentBadgeCornerDp = dpVal
                        badgeDrawable.cornerRadius = dpVal * density
                    }
                    start()
                }
            } else {
                currentBadgeCornerDp = targetCornerDp
                badgeDrawable?.cornerRadius = targetCornerDp * density
            }

            if (active) {
                startExpressiveSpring(
                    view = badge,
                    property = DynamicAnimation.SCALE_X,
                    startValue = 0.86f,
                    finalPosition = 1f,
                    dampingRatio = 0.50f,
                    stiffness = SpringForce.STIFFNESS_MEDIUM,
                )
                startExpressiveSpring(
                    view = badge,
                    property = DynamicAnimation.SCALE_Y,
                    startValue = 0.86f,
                    finalPosition = 1f,
                    dampingRatio = 0.50f,
                    stiffness = SpringForce.STIFFNESS_MEDIUM,
                )
                startExpressiveSpring(
                    view = pill,
                    property = DynamicAnimation.SCALE_X,
                    startValue = 0.92f,
                    finalPosition = 1f,
                    dampingRatio = 0.58f,
                    stiffness = SpringForce.STIFFNESS_MEDIUM,
                )
                startExpressiveSpring(
                    view = pill,
                    property = DynamicAnimation.SCALE_Y,
                    startValue = 0.92f,
                    finalPosition = 1f,
                    dampingRatio = 0.58f,
                    stiffness = SpringForce.STIFFNESS_MEDIUM,
                )
            } else {
                resetViewScales(root)
            }
        } else {
            currentBadgeCornerDp = targetCornerDp
            badgeDrawable?.cornerRadius = targetCornerDp * density
            resetViewScales(root)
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
        private const val CORNER_MORPH_DURATION_MS = 220L
        private const val RESTING_CORNER_DP = 16f
        private const val ACTIVE_CORNER_DP = 22f
        private const val DISABLED_ALPHA = 0.38f
    }
}
