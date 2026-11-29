/*
 * SPDX-FileCopyrightText: The Proton AOSP Project
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: DerpFest AOSP
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: GPL-3.0
 */

package org.protonaosp.columbus.settings

import android.os.Bundle
import android.view.MenuItem
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import com.android.settingslib.widget.ExpressiveDesignEnabledProvider
import java.lang.ref.WeakReference
import org.protonaosp.columbus.utils.AppIconCacheManager

class SettingsActivity : CollapsingToolbarBaseActivity(), ExpressiveDesignEnabledProvider {

    override fun isExpressiveDesignEnabled(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .setReorderingAllowed(true)
                .replace(
                    com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                    SettingsFragment(),
                )
                .commit()
        }
    }

    override fun onStart() {
        super.onStart()
        startedActivityRef = WeakReference(this)
    }

    override fun onStop() {
        if (startedActivityRef?.get() === this) {
            startedActivityRef = null
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            AppIconCacheManager.getInstance().release()
        }
        super.onDestroy()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        @Volatile private var startedActivityRef: WeakReference<SettingsActivity>? = null

        fun getStartedActivity(): SettingsActivity? = startedActivityRef?.get()
    }
}
