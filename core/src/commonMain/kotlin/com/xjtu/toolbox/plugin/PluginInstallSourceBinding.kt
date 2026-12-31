package com.xjtu.toolbox.plugin

import kotlinx.coroutines.CancellationException

/** Outcome of committing a plugin install followed by optional update-source binding. */
data class PluginInstallCommitOutcome(
    val sourceBindWarning: String? = null,
)

/**
 * Commits a plugin install and then binds its update source.
 * A failure while binding the update source is reported as a non-fatal warning so an already
 * committed install is never misreported as failed.
 */
suspend fun commitPluginInstallAndBindSource(
    commit: suspend () -> Unit,
    bindSource: (suspend () -> Unit)?,
): PluginInstallCommitOutcome {
    commit()
    if (bindSource == null) return PluginInstallCommitOutcome()
    return try {
        bindSource()
        PluginInstallCommitOutcome()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val reason = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "bind_failed"
        PluginInstallCommitOutcome(sourceBindWarning = reason)
    }
}
