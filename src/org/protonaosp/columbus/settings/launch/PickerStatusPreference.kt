/*
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.protonaosp.columbus.settings.launch

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settingslib.widget.GroupSectionDividerMixin
import org.protonaosp.columbus.R

class PickerStatusPreference(context: Context) : Preference(context), GroupSectionDividerMixin {
    private var loading: Boolean = false
    private var message: CharSequence = ""

    init {
        layoutResource = R.layout.preference_picker_status
        isSelectable = false
        isPersistent = false
        key = KEY
    }

    fun setState(isLoading: Boolean, text: CharSequence) {
        loading = isLoading
        message = text
        notifyChanged()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false
        val progress = holder.findViewById(R.id.picker_status_progress)
        val label = holder.findViewById(R.id.picker_status_message) as? TextView
        progress?.visibility = if (loading) View.VISIBLE else View.GONE
        label?.text = message
    }

    companion object {
        const val KEY = "picker_status_preference"
    }
}
