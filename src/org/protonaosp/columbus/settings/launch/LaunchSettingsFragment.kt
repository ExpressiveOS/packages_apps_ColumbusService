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
import android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
import android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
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
import org.protonaosp.columbus.TAG
import org.protonaosp.columbus.dlog
import org.protonaosp.columbus.getDePrefs
import org.protonaosp.columbus.getEnabled
import org.protonaosp.columbus.getLaunchActionApp
import org.protonaosp.columbus.setAction
import org.protonaosp.columbus.setLaunchActionApp
import org.protonaosp.columbus.setLaunchActionAppShortcut
import org.protonaosp.columbus.settings.ObservablePreferenceFragment
import org.protonaosp.columbus.widget.RadioButtonPreference

class LaunchSettingsFragment :
    ObservablePreferenceFragment(),
    SelectorWithWidgetPreference.OnClickListener,
    SharedPreferences.OnSharedPreferenceChangeListener,
    PackageStateManager.PackageStateListener {

    private var currentUser: Int = -1
    private val _context by lazy { requireContext() }
    private var prefs: SharedPreferences? = null
    private var launcherApps: LauncherApps? = null
    private var openAppValue: String? = null
    private var launchAppKey: String? = null
    private var launchAppShortcutKey: String? = null
    private var applistCategory: PreferenceCategory? = null
    private var statusPreference: PickerStatusPreference? = null

    private var allApps: List<AppPreferenceData> = emptyList()
    private var isLoadingApps: Boolean = true
    private var searchQuery: String = ""

    // Keys
    private val keyEnabled by lazy { _context.getString(R.string.pref_key_enabled) }
    private val keyLaunchAppSummary by lazy {
        _context.getString(R.string.pref_key_launch_app_summary)
    }

    // Prefs
    private val prefLaunchAppSummary by lazy {
        findPreference<TopIntroPreference>(keyLaunchAppSummary)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.setStorageDeviceProtected()
        preferenceManager.sharedPreferencesName = PREFS_NAME
        setPreferencesFromResource(R.xml.launch_settings, rootKey)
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
        searchInput.setHint(R.string.picker_search_apps_hint)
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
                    if (!isLoadingApps) {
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
        launchAppKey = _context.getString(R.string.pref_key_launch_app)
        launchAppShortcutKey = _context.getString(R.string.pref_key_launch_app_shortcut)
        applistCategory =
            preferenceScreen.findPreference<PreferenceCategory>(
                getString(R.string.categ_key_app_list)
            )
        statusPreference = PickerStatusPreference(_context)

        updateIntro()
        showLoadingState()
        viewLifecycleOwner.lifecycleScope.launch { populateRadioPreferences() }
        PackageStateManager.registerListener(this)
    }

    override fun onResume() {
        super.onResume()
        requireActivity().setTitle(R.string.launch_settings_activity_title)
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

    override fun onPackageAdded(packageName: String, uid: Int) {
        if (view != null) {
            viewLifecycleOwner.lifecycleScope.launch { populateRadioPreferences() }
        }
    }

    override fun onPackageRemoved(packageName: String, uid: Int) {
        val applistCategory = applistCategory ?: return

        allApps = allApps.filterNot { it.componentName.packageName == packageName }

        // Reverse-iterate so removing preferences never shifts unvisited indices out of bounds.
        for (i in applistCategory.preferenceCount - 1 downTo 0) {
            val pref = applistCategory.getPreference(i)
            val prefKey = pref.key ?: continue
            if (prefKey.startsWith("${packageName}/")) {
                applistCategory.removePreference(pref)
            }
        }
        if (!isLoadingApps && applistCategory.preferenceCount == 0) {
            showEmptyState()
        }
    }

    override fun onPackageChanged(packageName: String, uid: Int) {
        if (view != null) {
            viewLifecycleOwner.lifecycleScope.launch {
                populateRadioPreferences(iconRefreshPackageName = packageName)
            }
        }
    }

    override fun onRadioButtonClicked(emiter: SelectorWithWidgetPreference) {
        if (emiter !is RadioButtonPreference) return
        val openAppValue = openAppValue ?: return

        val key = emiter.key
        listView?.performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)

        prefs?.apply {
            setAction(_context, openAppValue)
            setLaunchActionApp(_context, key)
            setLaunchActionAppShortcut(_context, key)
        }

        updateState()
    }

    private fun queryForShortcuts(): ArrayList<ShortcutInfo?> {
        val launcherApps = launcherApps ?: return arrayListOf<ShortcutInfo?>()
        val query = LauncherApps.ShortcutQuery()
        query.setQueryFlags(FLAG_MATCH_DYNAMIC or FLAG_MATCH_MANIFEST)
        return try {
            ArrayList(launcherApps.getShortcuts(query, UserHandle.of(currentUser)))
        } catch (e: Exception) {
            dlog(TAG, "Failed to query shortcuts. ${e}")
            arrayListOf<ShortcutInfo?>()
        }
    }

    private fun updateIntro() {
        prefLaunchAppSummary?.setTitle(
            if (prefs?.getEnabled(_context) == true) {
                R.string.setting_app_selection_help_text
            } else {
                R.string.setting_app_selection_help_text_disabled
            }
        )
    }

    private fun showLoadingState() {
        val category = applistCategory ?: return
        val status = statusPreference ?: return
        isLoadingApps = true
        category.removeAll()
        status.setState(isLoading = true, text = getString(R.string.picker_loading_apps))
        category.addPreference(status)
    }

    private fun showEmptyState() {
        val category = applistCategory ?: return
        val status = statusPreference ?: return
        val text = if (searchQuery.isNotEmpty()) {
            getString(R.string.picker_empty_search, searchQuery)
        } else {
            getString(R.string.picker_empty_apps)
        }
        status.setState(isLoading = false, text = text)
        if (category.findPreference<PickerStatusPreference>(PickerStatusPreference.KEY) == null) {
            category.addPreference(status)
        }
    }

    private fun updateState() {
        val applistCategory = applistCategory ?: return

        val preferenceCount = applistCategory.preferenceCount
        if (preferenceCount == 0) {
            return
        }

        val prefs = prefs ?: return

        val enabled = prefs.getEnabled(_context)
        val currentApp = prefs.getLaunchActionApp(_context)
        for (i in 0 until preferenceCount) {
            val pref = applistCategory.getPreference(i)
            if (pref is RadioButtonPreference) {
                pref.setEnabled(enabled)
                pref.setChecked(currentApp == pref.key)
            }
        }
    }

    private data class AppPreferenceData(
        val key: String,
        val componentName: ComponentName,
        val label: CharSequence,
        val icon: Drawable?,
        val shortcuts: ArrayList<ShortcutInfo?>,
    )

    private suspend fun populateRadioPreferences(iconRefreshPackageName: String? = null) {
        val launcherApps = launcherApps ?: return
        val cacheManager = org.protonaosp.columbus.utils.AppIconCacheManager.getInstance()

        val appDataList =
            withContext(Dispatchers.IO) {
                val activityLists =
                    launcherApps.getActivityList(null, UserHandle.of(currentUser)).sortedBy {
                        it.label.toString().lowercase()
                    }
                val shortcutLists = queryForShortcuts()
                val shortcutsByPackage = shortcutLists.groupBy { it?.getPackage() }

                activityLists.map { activity ->
                    val packageName = activity.componentName.packageName
                    val uid = activity.applicationInfo.uid
                    var packageIcon = cacheManager.get(packageName, uid)

                    if (packageIcon == null || iconRefreshPackageName == packageName) {
                        packageIcon = activity.getIcon(DisplayMetrics.DENSITY_DEVICE_STABLE)
                        cacheManager.put(packageName, uid, packageIcon)
                    }

                    val shortcuts =
                        (shortcutsByPackage[packageName] ?: emptyList()).let { ArrayList(it) }
                    AppPreferenceData(
                        key = activity.componentName.flattenToString(),
                        componentName = activity.componentName,
                        label = activity.label,
                        icon = packageIcon,
                        shortcuts = shortcuts,
                    )
                }
            }

        withContext(Dispatchers.Main) {
            if (!isAdded) return@withContext
            allApps = appDataList
            isLoadingApps = false
            renderFilteredPreferences()
        }
    }

    private fun renderFilteredPreferences() {
        val applistCategory = applistCategory ?: return
        val launchAppKey = launchAppKey ?: return
        val launchAppShortcutKey = launchAppShortcutKey ?: return

        val filtered = if (searchQuery.isBlank()) {
            allApps
        } else {
            allApps.filter {
                it.label.contains(searchQuery, ignoreCase = true) ||
                    it.componentName.packageName.contains(searchQuery, ignoreCase = true)
            }
        }

        statusPreference?.let { applistCategory.removePreference(it) }

        val existingPreferences = mutableMapOf<String, RadioButtonPreference>()
        for (i in 0 until applistCategory.preferenceCount) {
            val pref = applistCategory.getPreference(i)
            if (pref is RadioButtonPreference) {
                existingPreferences[pref.key] = pref
            }
        }

        val preferencesToRemove = existingPreferences.keys.toMutableSet()

        filtered.forEachIndexed { index, appData ->
            preferencesToRemove.remove(appData.key)

            val radioPref =
                existingPreferences[appData.key]
                    ?: RadioButtonPreference(_context).also {
                        it.apply {
                            setKey(appData.key)
                            setOnClickListener(this@LaunchSettingsFragment)
                            isPersistent = false
                            applistCategory.addPreference(it)
                        }
                    }

            radioPref.apply {
                order = index
                setTitle(appData.label)
                setIcon(appData.icon)

                val args =
                    Bundle().apply {
                        putParcelable(launchAppKey, appData.componentName)
                        putParcelableArrayList(launchAppShortcutKey, appData.shortcuts)
                        putCharSequence(KEY_APP_LABEL, appData.label)
                    }
                val onClickListener: View.OnClickListener? =
                    if (appData.shortcuts.isEmpty()) {
                        null
                    } else {
                        View.OnClickListener {
                            val fragment = LaunchAppShortcutSettingsFragment()
                            fragment.arguments = args
                            requireActivity()
                                .supportFragmentManager
                                .beginTransaction()
                                .setReorderingAllowed(true)
                                .replace(
                                    com.android.settingslib.collapsingtoolbar.R.id
                                        .content_frame,
                                    fragment,
                                )
                                .addToBackStack(null)
                                .commit()
                        }
                    }
                setExtraWidgetOnClickListener(onClickListener)
            }
        }

        preferencesToRemove.forEach { key ->
            val pref = existingPreferences[key]
            if (pref != null) {
                applistCategory.removePreference(pref)
            }
        }

        if (filtered.isEmpty()) {
            showEmptyState()
        } else {
            updateState()
        }
    }

    companion object {
        const val KEY_APP_LABEL = "launch_app_label"
    }
}
