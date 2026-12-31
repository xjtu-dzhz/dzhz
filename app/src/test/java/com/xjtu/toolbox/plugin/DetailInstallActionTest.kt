package com.xjtu.toolbox.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailInstallActionTest {
    @Test
    fun disablesActionUntilInstalledListAndSourceResolutionFinish() {
        assertEquals(
            DetailInstallActionState(enabled = false, resolving = true),
            resolveDetailInstallAction(
                installedLoaded = false,
                sourceResolved = false,
                uninstalling = false,
                hostTooOld = false,
            ),
        )
        assertEquals(
            DetailInstallActionState(enabled = false, resolving = true),
            resolveDetailInstallAction(
                installedLoaded = true,
                sourceResolved = false,
                uninstalling = false,
                hostTooOld = false,
            ),
        )
        assertEquals(
            DetailInstallActionState(enabled = false, resolving = true),
            resolveDetailInstallAction(
                installedLoaded = false,
                sourceResolved = true,
                uninstalling = false,
                hostTooOld = false,
            ),
        )
    }

    @Test
    fun enablesActionOnlyWhenLoadedResolvedAndEligible() {
        val ready = resolveDetailInstallAction(
            installedLoaded = true,
            sourceResolved = true,
            uninstalling = false,
            hostTooOld = false,
        )
        assertTrue(ready.enabled)
        assertFalse(ready.resolving)

        assertFalse(
            resolveDetailInstallAction(
                installedLoaded = true,
                sourceResolved = true,
                uninstalling = true,
                hostTooOld = false,
            ).enabled,
        )
        assertFalse(
            resolveDetailInstallAction(
                installedLoaded = true,
                sourceResolved = true,
                uninstalling = false,
                hostTooOld = true,
            ).enabled,
        )
    }
}
