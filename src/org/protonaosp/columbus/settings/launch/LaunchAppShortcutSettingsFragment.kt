/*
 * SPDX-FileCopyrightText: TheParasiteProject
 * SPDX-FileCopyrightText: 2026 The ExpressiveOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.protonaosp.columbus.settings.launch

import android.app.ActivityManager
import android.content.ComponentName
import android.content.SharedPreferences
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceCategory
import com.android.settingslib.widget.SelectorWithWidgetPreference
import com.android.settingslib.widget.TopIntroPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.protonaosp.columbus.PREFS_NAME
import org.protonaosp.columbus.PackageStateManager
import org.protonaosp.columbus.R
import org.protonaosp.columbus.getDePrefs
import org.protonaosp.columbus.getEnabled
import org.protonaosp.columbus.getLaunchActionAppShortcut
import org.protonaosp.columbus.setAction
import org.protonaosp.columbus.setLaunchActionApp
import org.protonaosp.columbus.setLaunchActionAppShortcut
import org.protonaosp.columbus.settings.ObservablePreferenceFragment
import org.protonaosp.columbus.widget.RadioButtonPreference

class LaunchAppShortcutSettingsFragment :
    ObservablePreferenceFragment(),
    SelectorWithWidgetPreference.OnClickListener,
    SharedPreferences.OnSharedPreferenceChangeListener,
    PackageStateManager.PackageStateListener {

    private var currentUser: Int = -1
    private val _context by lazy { requireContext() }
    private var prefs: SharedPreferences? = null
    private var launcherApps: LauncherApps? = null
    private var openAppValue: String? = null
    private var application: ComponentName? = null
    private var appLabel: CharSequence? = null
    private var shortcutInfos: ArrayList<ShortcutInfo?>? = null
    private var shortcutlistCategory: PreferenceCategory? = null
    private var statusPreference: PickerStatusPreference? = null

    private var allShortcuts: List<ShortcutPreferenceData> = emptyList()
    private var isLoadingShortcuts: Boolean = true
    private var searchQuery: String = ""

    // Keys
    private val keyEnabled by lazy { _context.getString(R.string.pref_key_enabled) }
    private val keyLaunchShortcutAppSummary by lazy {
        _context.getString(R.string.pref_key_launch_shortcut_app_summary)
    }

    // Prefs
    private val prefLaunchShortcutAppSummary by lazy {
        findPreference<TopIntroPreference>(keyLaunchShortcutAppSummary)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.setStorageDeviceProtected()
        preferenceManager.sharedPreferencesName = PREFS_NAME
        setPreferencesFromResource(R.xml.launch_app_shortcut_settings, rootKey)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val prefView = super.onCreateView(inflater, container, savedInstanceState)
        val wrapper = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val searchHeader = inflater.inflate(R.layout.view_picker_search_header, wrapper, false)
        val searchInput = searchHeader.findViewById<EditText>(R.id.picker_search_input)
        val clearButton = searchHeader.findViewById<ImageButton>(R.id.picker_search_clear)
        searchInput.setHint(R.string.picker_search_shortcuts_hint)
        searchInput.setText(searchQuery)
        clearButton.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
        clearButton.setOnClickListener {
            searchInput.text?.clear()
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val nextQuery = s?.toString()?.trim().orEmpty()
                clearButton.visibility = if (nextQuery.isNotEmpty()) View.VISIBLE else View.GONE
                if (nextQuery != searchQuery) {
                    searchQuery = nextQuery
                    if (!isLoadingShortcuts) {
                        renderFilteredPreferences()
                    }
                }
            }
        })
        wrapper.addView(searchHeader)
        wrapper.addView(
            prefView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        return wrapper
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        prefs = _context.getDePrefs()
        prefs?.registerOnSharedPreferenceChangeListener(this)
        currentUser = ActivityManager.getCurrentUser()
        launcherApps = _context.getSystemService(LauncherApps::class.java)
        openAppValue = _context.getString(R.string.action_launch_value)
        shortcutlistCategory =
            preferenceScreen.findPreference<PreferenceCategory>(
                getString(R.string.categ_key_app_shortcut_list)
            )
        statusPreference = PickerStatusPreference(_context)

        val args = getArguments()
        application =
            args?.getParcelable(
                _context.getString(R.string.pref_key_launch_app),
                ComponentName::class.java,
            )
        appLabel = args?.getCharSequence(LaunchSettingsFragment.KEY_APP_LABEL)
        shortcutInfos =
            args?.getParcelableArrayList(
                _context.getString(R.string.pref_key_launch_app_shortcut),
                ShortcutInfo::class.java,
            )
        updateIntro()
        showLoadingState()
        viewLifecycleOwner.lifecycleScope.launch { populateRadioPreferences() }
        PackageStateManager.registerListener(this)
    }

    override fun onResume() {
        super.onResume()
        updateTitle()
    }

    private fun updateTitle() {
        if (!isAdded) return
        val label = appLabel?.toString()?.trim()
        requireActivity().title = if (!label.isNullOrEmpty()) {
            getString(R.string.launch_shortcut_settings_title, label)
        } else {
            getString(R.string.launch_settings_activity_title)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        prefs?.unregisterOnSharedPreferenceChangeListener(this)
        PackageStateManager.unregisterListener(this)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == keyEnabled) {
            updateIntro()
            updateState()
        }
    }

    override fun onPackageRemoved(packageName: String, uid: Int) {
        val pkgName: String = application?.packageName ?: return

        if (pkgName != packageName || !isAdded) {
            return
        }

        val activity = activity ?: return
        Toast.makeText(
                activity,
                getString(R.string.setting_action_launch_summary_not_installed),
                Toast.LENGTH_SHORT,
            )
            .show()
        val fm = activity.supportFragmentManager
        if (!fm.isStateSaved) {
            fm.popBackStack()
        }
    }

    override fun onPackageChanged(packageName: String, uid: Int) {
        val pkgName: String = application?.packageName ?: return

        if (pkgName != packageName || view == null) {
            return
        }

        viewLifecycleOwner.lifecycleScope.launch { populateRadioPreferences() }
    }

    override fun onRadioButtonClicked(emiter: SelectorWithWidgetPreference) {
        if (emiter !is RadioButtonPreference) return
        val application = application ?: return
        val openAppValue = openAppValue ?: return

        val key = emiter.key
        listView?.performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)

        prefs?.apply {
            setAction(_context, openAppValue)
            setLaunchActionApp(_context, application.flattenToString())
            setLaunchActionAppShortcut(_context, key)
        }

        updateState()
    }

    private fun updateIntro() {
        prefLaunchShortcutAppSummary?.setTitle(
            if (prefs?.getEnabled(_context) == true) {
                R.string.setting_app_shortcut_selection_help_text
            } else {
                R.string.setting_app_shortcut_selection_help_text_disabled
            }
        )
    }

    private fun showLoadingState() {
        val category = shortcutlistCategory ?: return
        val status = statusPreference ?: return
        isLoadingShortcuts = true
        category.removeAll()
        status.setState(isLoading = true, text = getString(R.string.picker_loading_shortcuts))
        category.addPreference(status)
    }

    private fun showEmptyState() {
        val category = shortcutlistCategory ?: return
        val status = statusPreference ?: return
        val text = if (searchQuery.isNotEmpty()) {
            getString(R.string.picker_empty_search, searchQuery)
        } else {
            getString(R.string.picker_empty_shortcuts)
        }
        status.setState(isLoading = false, text = text)
        if (category.findPreference<PickerStatusPreference>(PickerStatusPreference.KEY) == null) {
            category.addPreference(status)
        }
    }

    private fun updateState() {
        val shortcutlistCategory = shortcutlistCategory ?: return

        val preferenceCount = shortcutlistCategory.preferenceCount
        if (preferenceCount == 0) {
            return
        }

        val prefs = prefs ?: return

        val enabled = prefs.getEnabled(_context)
        val currentShortcut = prefs.getLaunchActionAppShortcut(_context)
        for (i in 0 until preferenceCount) {
            val pref = shortcutlistCategory.getPreference(i)
            if (pref is RadioButtonPreference) {
                pref.setEnabled(enabled)
                pref.setChecked(currentShortcut == pref.key)
            }
        }
    }

    private data class ShortcutPreferenceData(
        val key: String,
        val title: CharSequence?,
        val icon: Drawable?,
    )

    private suspend fun populateRadioPreferences() {
        val application = application ?: run {
            isLoadingShortcuts = false
            showEmptyState()
            return
        }
        val launcherApps = launcherApps ?: return
        val rawShortcuts = shortcutInfos.orEmpty().filterNotNull()

        val (resolvedLabel, shortcutDataList) =
            withContext(Dispatchers.IO) {
                val data = mutableListOf<ShortcutPreferenceData>()
                val activityInfo =
                    launcherApps
                        .getActivityList(application.packageName, UserHandle.of(currentUser))
                        .firstOrNull { it.componentName == application }
                val label = appLabel ?: activityInfo?.label
                val appIcon = activityInfo?.getIcon(DisplayMetrics.DENSITY_DEVICE_STABLE)

                if (rawShortcuts.isNotEmpty()) {
                    data.add(
                        ShortcutPreferenceData(
                            key = application.flattenToString(),
                            title = _context.getString(R.string.action_launch_name),
                            icon = appIcon,
                        )
                    )
                    rawShortcuts.forEach { shortcutInfo ->
                        data.add(
                            ShortcutPreferenceData(
                                key = shortcutInfo.id,
                                title = shortcutInfo.label,
                                icon =
                                    launcherApps.getShortcutIconDrawable(
                                        shortcutInfo,
                                        DisplayMetrics.DENSITY_DEVICE_STABLE,
                                    ),
                            )
                        )
                    }
                }
                label to data
            }

        withContext(Dispatchers.Main) {
            if (!isAdded) return@withContext
            if (appLabel.isNullOrBlank() && !resolvedLabel.isNullOrBlank()) {
                appLabel = resolvedLabel
                updateTitle()
            }
            allShortcuts = shortcutDataList
            isLoadingShortcuts = false
            renderFilteredPreferences()
        }
    }

    private fun renderFilteredPreferences() {
        val shortcutlistCategory = shortcutlistCategory ?: return

        val filtered = if (searchQuery.isBlank()) {
            allShortcuts
        } else {
            allShortcuts.filter { it.title?.contains(searchQuery, ignoreCase = true) == true }
        }

        statusPreference?.let { shortcutlistCategory.removePreference(it) }

        val existingPreferences = mutableMapOf<String, RadioButtonPreference>()
        for (i in 0 until shortcutlistCategory.preferenceCount) {
            val pref = shortcutlistCategory.getPreference(i)
            if (pref is RadioButtonPreference) {
                existingPreferences[pref.key] = pref
            }
        }

        val preferencesToRemove = existingPreferences.keys.toMutableSet()

        filtered.forEachIndexed { index, data ->
            preferencesToRemove.remove(data.key)

            val radioPref =
                existingPreferences[data.key]
                    ?: RadioButtonPreference(_context).also {
                        it.apply {
                            setKey(data.key)
                            setOnClickListener(this@LaunchAppShortcutSettingsFragment)
                            isPersistent = false
                            shortcutlistCategory.addPreference(it)
                        }
                    }

            radioPref.apply {
                order = index
                setTitle(data.title)
                setIcon(data.icon)
            }
        }

        preferencesToRemove.forEach { key ->
            val pref = existingPreferences[key]
            if (pref != null) {
                shortcutlistCategory.removePreference(pref)
            }
        }

        if (filtered.isEmpty()) {
            showEmptyState()
        } else {
            updateState()
        }
    }
}
