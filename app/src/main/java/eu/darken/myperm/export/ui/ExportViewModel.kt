package eu.darken.myperm.export.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.myperm.apps.core.AppInfo
import eu.darken.myperm.apps.core.AppRepo
import eu.darken.myperm.common.coroutine.DispatcherProvider
import eu.darken.myperm.common.debug.logging.Logging.Priority.WARN
import eu.darken.myperm.common.debug.logging.log
import eu.darken.myperm.common.debug.logging.logTag
import eu.darken.myperm.common.flow.SingleEventFlow
import eu.darken.myperm.common.navigation.Nav
import eu.darken.myperm.common.uix.ViewModel4
import eu.darken.myperm.common.upgrade.UpgradeRepo
import eu.darken.myperm.common.upgrade.hasProAccess
import eu.darken.myperm.export.core.AppExportConfig
import eu.darken.myperm.export.core.ExportEngine
import eu.darken.myperm.export.core.ExportFormat
import eu.darken.myperm.export.core.ExportSelectionStore
import eu.darken.myperm.export.core.ExportWriter
import eu.darken.myperm.export.core.PermissionExportConfig
import eu.darken.myperm.permissions.core.Permission
import eu.darken.myperm.permissions.core.PermissionRepo
import eu.darken.myperm.permissions.core.container.BasePermission
import eu.darken.myperm.permissions.core.permissions
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.TimeSource

@SuppressLint("StaticFieldLeak")
@HiltViewModel
class ExportViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val dispatcherProvider: DispatcherProvider,
    @ApplicationContext private val context: Context,
    private val appRepo: AppRepo,
    private val permissionRepo: PermissionRepo,
    private val exportEngine: ExportEngine,
    private val exportWriter: ExportWriter,
    private val exportSelectionStore: ExportSelectionStore,
    private val upgradeRepo: UpgradeRepo,
) : ViewModel4(dispatcherProvider = dispatcherProvider) {

    // Presentation only: the export write re-checks via hasProAccess().
    val isPro: StateFlow<Boolean> = upgradeRepo.upgradeInfo
        .map { it.isPro }
        .stateIn(vmScope, SharingStarted.Eagerly, false)

    private var mode: ExportMode = restoreMode() ?: ExportMode.Apps(emptyList())

    sealed class ExportMode {
        data class Apps(val ids: List<Pair<String, Int>>) : ExportMode()
        data class Permissions(val ids: List<String>) : ExportMode()
    }

    private val appConfig = MutableStateFlow(AppExportConfig())
    private val permConfig = MutableStateFlow(PermissionExportConfig())
    private val exportResult = MutableStateFlow<ExportResult?>(null)
    private val preview = MutableStateFlow<String?>(null)
    private val isPreviewLoading = MutableStateFlow(false)

    sealed class ExportResult {
        data object InProgress : ExportResult()
        data class Success(
            val uri: Uri,
            val fileName: String,
            val fileSize: Long,
            val duration: Duration,
        ) : ExportResult()

        data class Error(val throwable: Throwable) : ExportResult()
    }

    val events = SingleEventFlow<Event>()

    sealed interface Event {
        data class LaunchSaf(val fileName: String) : Event
    }

    data class State(
        val mode: ExportMode,
        val isPro: Boolean,
        val itemCount: Int,
        val effectiveItemCount: Int,
        val isFreeLimited: Boolean,
        val preview: String? = null,
        val isPreviewLoading: Boolean = false,
        val appConfig: AppExportConfig? = null,
        val permConfig: PermissionExportConfig? = null,
        val exportResult: ExportResult? = null,
    )

    private data class PresentationSlice(
        val exportResult: ExportResult?,
        val preview: String?,
        val isPreviewLoading: Boolean,
        val isPro: Boolean,
    )

    val state: StateFlow<State?> = combine(
        appRepo.appData,
        permissionRepo.state,
        appConfig,
        permConfig,
        // [isPro] is a reactive input, not a one-shot `.value` read: the presentation has to
        // follow the Pro answer as it arrives or changes.
        combine(exportResult, preview, isPreviewLoading, isPro) { r, p, l, pro ->
            PresentationSlice(r, p, l, pro)
        },
    ) { appDataState, permState, appCfg, permCfg, (result, previewText, previewLoading, pro) ->
        val allApps = (appDataState as? AppRepo.AppDataState.Ready)?.apps ?: emptyList()
        val allPerms = (permState as? PermissionRepo.State.Ready)?.permissions ?: emptyList()

        when (val m = mode) {
            is ExportMode.Apps -> {
                val selectedApps = resolveApps(allApps, m.ids)
                val effectiveCfg = enforceFreemium(appCfg, pro)
                val effectiveApps = if (!pro) selectedApps.take(FREE_EXPORT_LIMIT) else selectedApps

                State(
                    mode = m,
                    isPro = pro,
                    itemCount = selectedApps.size,
                    effectiveItemCount = effectiveApps.size,
                    isFreeLimited = !pro && selectedApps.size > FREE_EXPORT_LIMIT,
                    preview = previewText,
                    isPreviewLoading = previewLoading,
                    appConfig = effectiveCfg,
                    exportResult = result,
                )
            }

            is ExportMode.Permissions -> {
                val selectedPerms = resolvePermissions(allPerms, m.ids)
                val effectiveCfg = enforceFreemium(permCfg, pro)
                val effectivePerms = if (!pro) selectedPerms.take(FREE_EXPORT_LIMIT) else selectedPerms

                State(
                    mode = m,
                    isPro = pro,
                    itemCount = selectedPerms.size,
                    effectiveItemCount = effectivePerms.size,
                    isFreeLimited = !pro && selectedPerms.size > FREE_EXPORT_LIMIT,
                    preview = previewText,
                    isPreviewLoading = previewLoading,
                    permConfig = effectiveCfg,
                    exportResult = result,
                )
            }
        }
    }.asStateFlow()

    init {
        // Async preview generation: debounce config changes, run on IO.
        // [isPro] is part of the trigger so a late billing verdict regenerates the preview, and the
        // emitted value is threaded into the generation instead of being re-read there.
        @OptIn(FlowPreview::class)
        combine(appConfig, permConfig, appRepo.appData, permissionRepo.state, isPro) { _, _, _, _, pro ->
            pro
        }.debounce(200L).map { pro ->
            regeneratePreview(pro)
        }.launchInViewModel()
    }

    private suspend fun regeneratePreview(pro: Boolean) {
        // Abort preview if upstream data is in an Error state — otherwise we'd silently
        // render an empty preview, which looks indistinguishable from "nothing selected".
        val rawPermState = permissionRepo.state.first()
        val scanError = appRepo.scanError.value
        val appData = appRepo.appData.first()
        if (rawPermState is PermissionRepo.State.Error ||
            (scanError != null && appData is AppRepo.AppDataState.NoSnapshot)
        ) {
            log(TAG, WARN) { "Preview aborted: data source in error state" }
            preview.value = null
            isPreviewLoading.value = false
            return
        }
        isPreviewLoading.value = true
        val result = withContext(dispatcherProvider.IO) {
            runCatching {
                val allApps = (appData as? AppRepo.AppDataState.Ready)?.apps ?: emptyList()
                val allPerms = (rawPermState as? PermissionRepo.State.Ready)?.permissions ?: emptyList()

                when (val m = mode) {
                    is ExportMode.Apps -> {
                        val selectedApps = resolveApps(allApps, m.ids)
                        val effectiveApps = if (!pro) selectedApps.take(FREE_EXPORT_LIMIT) else selectedApps
                        val effectiveCfg = enforceFreemium(appConfig.value, pro)
                        exportEngine.previewApps(effectiveApps, allPerms, effectiveCfg)
                    }
                    is ExportMode.Permissions -> {
                        val selectedPerms = resolvePermissions(allPerms, m.ids)
                        val effectivePerms = if (!pro) selectedPerms.take(FREE_EXPORT_LIMIT) else selectedPerms
                        val effectiveCfg = enforceFreemium(permConfig.value, pro)
                        exportEngine.previewPermissions(effectivePerms, effectiveCfg)
                    }
                }
            }
        }
        preview.value = result.getOrElse { e ->
            log(TAG, WARN) { "Preview generation failed: $e" }
            null
        }
        isPreviewLoading.value = false
    }

    fun init(route: Nav.Export.Config) {
        // If already restored from SavedStateHandle, skip re-init
        if (handle.contains(KEY_MODE)) {
            log(TAG) { "Already initialized from SavedStateHandle, skipping" }
            return
        }

        val ids = exportSelectionStore.consume(route.token) ?: emptyList()
        mode = when (route.mode) {
            "apps" -> ExportMode.Apps(ids.map { id ->
                val parts = id.split(":")
                parts[0] to parts[1].toInt()
            })

            "permissions" -> ExportMode.Permissions(ids)
            else -> {
                log(TAG, WARN) { "Unknown export mode: ${route.mode}" }
                ExportMode.Apps(emptyList())
            }
        }
        // Persist for process death restoration
        handle[KEY_MODE] = route.mode
        handle[KEY_IDS] = ArrayList(ids)
        log(TAG) { "Initialized with mode=$mode, ${ids.size} items" }
    }

    private fun restoreMode(): ExportMode? {
        val modeStr = handle.get<String>(KEY_MODE) ?: return null
        val ids = handle.get<ArrayList<String>>(KEY_IDS) ?: return null
        log(TAG) { "Restoring from SavedStateHandle: mode=$modeStr, ${ids.size} items" }
        return when (modeStr) {
            "apps" -> ExportMode.Apps(ids.map { id ->
                val parts = id.split(":")
                parts[0] to parts[1].toInt()
            })
            "permissions" -> ExportMode.Permissions(ids)
            else -> null
        }
    }

    fun updateAppConfig(transform: (AppExportConfig) -> AppExportConfig) {
        appConfig.value = transform(appConfig.value)
    }

    fun updatePermConfig(transform: (PermissionExportConfig) -> PermissionExportConfig) {
        permConfig.value = transform(permConfig.value)
    }

    fun startExport() {
        val format = when (mode) {
            is ExportMode.Apps -> enforceFreemium(appConfig.value, isPro.value).format
            is ExportMode.Permissions -> enforceFreemium(permConfig.value, isPro.value).format
        }
        // The file is named for this format, so the write has to stick to it.
        handle[KEY_REQUESTED_FORMAT] = format.name
        val fileName = "permission-pilot-export.${format.extension}"
        events.tryEmit(Event.LaunchSaf(fileName))
    }

    fun onSafUnavailable() {
        log(TAG, WARN) { "No file manager available for SAF" }
        errorEvents.tryEmit(ActivityNotFoundException("No file manager available to save file"))
    }

    fun onSafResult(uri: Uri?) = launch {
        if (uri == null) return@launch // User cancelled

        // Block export when source data is in error; don't silently write an empty file.
        val rawPermState = permissionRepo.state.first()
        val scanError = appRepo.scanError.value
        val appData = appRepo.appData.first()
        if (rawPermState is PermissionRepo.State.Error) {
            log(TAG, WARN) { "Export aborted: PermissionRepo in Error state" }
            errorEvents.tryEmit(rawPermState.error)
            return@launch
        }
        if (scanError != null && appData is AppRepo.AppDataState.NoSnapshot) {
            log(TAG, WARN) { "Export aborted: initial app scan failed" }
            errorEvents.tryEmit(scanError)
            return@launch
        }

        exportResult.value = ExportResult.InProgress
        val startMark = TimeSource.Monotonic.markNow()

        val allApps = (appData as? AppRepo.AppDataState.Ready)?.apps ?: emptyList()
        val allPerms = permissionRepo.permissions.first()
        // Execution gate at the file-write boundary.
        val pro = upgradeRepo.hasProAccess()
        val requested = handle.get<String>(KEY_REQUESTED_FORMAT)
            ?.let { name -> ExportFormat.entries.firstOrNull { it.name == name } }
        if (!pro && requested != null && requested != ExportFormat.MARKDOWN) {
            // Pro ended while the file picker was open: the file is named for a Pro format.
            log(TAG, WARN) { "Export aborted: $requested needs Pro" }
            exportResult.value = null
            navTo(Nav.Main.Upgrade())
            return@launch
        }

        val result = when (val m = mode) {
            is ExportMode.Apps -> {
                val apps = resolveApps(allApps, m.ids).let {
                    if (!pro) it.take(FREE_EXPORT_LIMIT) else it
                }
                val cfg = enforceFreemium(appConfig.value, pro)
                    .let { if (requested != null) it.copy(format = requested) else it }
                exportEngine.exportApps(apps, allPerms, cfg)
            }

            is ExportMode.Permissions -> {
                val perms = resolvePermissions(allPerms, m.ids).let {
                    if (!pro) it.take(FREE_EXPORT_LIMIT) else it
                }
                val cfg = enforceFreemium(permConfig.value, pro)
                    .let { if (requested != null) it.copy(format = requested) else it }
                exportEngine.exportPermissions(perms, cfg)
            }
        }

        result.onSuccess { content ->
            exportWriter.write(uri, content).onSuccess {
                val elapsed = startMark.elapsedNow()
                val fileName = getFileName(uri) ?: "export"
                val fileSize = getFileSize(uri)
                exportResult.value = ExportResult.Success(
                    uri = uri,
                    fileName = fileName,
                    fileSize = fileSize,
                    duration = elapsed,
                )
            }.onFailure { e ->
                log(TAG, WARN) { "Write failed: $e" }
                exportResult.value = ExportResult.Error(e)
            }
        }.onFailure { e ->
            log(TAG, WARN) { "Export failed: $e" }
            exportResult.value = ExportResult.Error(e)
        }
    }

    private fun getFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else null
        }
    }

    private fun getFileSize(uri: Uri): Long {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (cursor.moveToFirst() && sizeIndex >= 0) cursor.getLong(sizeIndex) else -1L
        } ?: -1L
    }

    fun resetExportResult() {
        exportResult.value = null
    }

    fun onUpgrade() {
        navTo(Nav.Main.Upgrade())
    }

    private fun resolveApps(
        allApps: List<AppInfo>,
        ids: List<Pair<String, Int>>,
    ): List<AppInfo> {
        val idSet = ids.toSet()
        return allApps.filter { (it.pkgName.value to it.userHandleId) in idSet }
    }

    private fun resolvePermissions(
        allPerms: Collection<BasePermission>,
        ids: List<String>,
    ): Collection<BasePermission> {
        val idSet = ids.map { Permission.Id(it) }.toSet()
        return allPerms.filter { it.id in idSet }
    }

    private fun enforceFreemium(config: AppExportConfig, isPro: Boolean): AppExportConfig {
        return if (isPro) config else config.copy(format = ExportFormat.MARKDOWN)
    }

    private fun enforceFreemium(config: PermissionExportConfig, isPro: Boolean): PermissionExportConfig {
        return if (isPro) config else config.copy(format = ExportFormat.MARKDOWN)
    }

    companion object {
        private const val FREE_EXPORT_LIMIT = 5
        private const val KEY_MODE = "export_mode"
        private const val KEY_IDS = "export_ids"
        private const val KEY_REQUESTED_FORMAT = "export_requested_format"
        private val TAG = logTag("Export", "VM")
    }
}
