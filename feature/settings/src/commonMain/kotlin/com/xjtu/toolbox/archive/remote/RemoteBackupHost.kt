package com.xjtu.toolbox.archive.remote

import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.ArchiveImportPlan
import com.xjtu.toolbox.archive.ArchivePlanOutcome
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.ImportResult
import com.xjtu.toolbox.archive.sync.SyncOptions
import com.xjtu.toolbox.archive.sync.UnifiedSyncEngine

/** 各端接入远端备份设置入口时提供的宿主能力。 */
interface RemoteBackupHost {
    val store: WebDavSyncStore
    val channel: RemoteBackupChannel
        get() = WebDavBackupChannel(store)
    val platformNotice: String?
    val persistCredentialsSupported: Boolean
    val syncEngine: UnifiedSyncEngine? get() = null
    val formFactor: DeviceFormFactor get() = DeviceFormFactor.DESKTOP_WEB
    val supportsWifiOnlyConstraint: Boolean get() = false

    suspend fun exportArchiveZip(): Result<ByteArray>
    suspend fun planRemoteZip(zipBytes: ByteArray, mode: ArchiveImportMode): ArchivePlanOutcome
    suspend fun applyRemotePlan(plan: ArchiveImportPlan): ImportResult
    fun discardRemotePreview() {}
    fun onAutoSyncConfigChanged(options: SyncOptions) {}
}
