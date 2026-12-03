package com.xjtu.toolbox.plugin

import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.xjtu.toolbox.util.AppJson
import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PluginWebUiTest {
    @get:Rule val temp = TemporaryFolder()
    private val source = "(function(theme){return true;})".toByteArray()
    private val file = PluginFileEntry("ui.js", PluginPackages.sha256Hex(source), source.size.toLong())
    private fun manifest() = PluginPackageManifest(
        id = "test.run_ui", name = "Run UI", type = "web-ui", versionCode = 1,
        webUi = PluginWebUiPart(WEB_UI_SPORTS_RUN, file.path), files = listOf(file), pubkey = "key",
    )
    private fun record(id: String = "test.run_ui", enabled: Boolean = true) = PluginRecord(
        id = id, versionCode = 1, versionName = "1", root = "$id/1",
        signerSha256 = "0".repeat(64), enabled = enabled,
        manifest = manifest().copy(id = id).toRuntimeManifest(),
    )
    private fun installFile(root: File, record: PluginRecord) {
        File(root, "${record.root}/${file.path}").apply { requireNotNull(parentFile).mkdirs(); writeBytes(source) }
    }

    @Test fun onlyExplicitSupportedTargetAndDeclaredBoundedScriptAreAccepted() {
        val valid = manifest()
        validatePackageManifest(valid)
        assertNull(valid.toRuntimeManifest().apiVersionError())
        for (invalid in listOf(
            valid.copy(webUi = PluginWebUiPart("any-browser", "ui.js")),
            valid.copy(webUi = PluginWebUiPart(WEB_UI_SPORTS_RUN, "../ui.js")),
            valid.copy(webUi = PluginWebUiPart(WEB_UI_SPORTS_RUN, "missing.js")),
            valid.copy(files = listOf(file.copy(size = MAX_WEB_UI_SCRIPT_BYTES + 1))),
            valid.copy(web = PluginWebPart("https://example.org")),
        )) assertThrows(IllegalArgumentException::class.java) { validatePackageManifest(invalid) }
    }

    @Test fun noPackageDisabledMissingTamperedAndAmbiguousPackagesKeepTheOriginalPage() {
        val root = temp.newFolder()
        val installed = record()
        assertNull(readSportsRunUi(emptyList(), root))
        assertNull(readSportsRunUi(listOf(installed), root))
        installFile(root, installed)
        assertNotNull(readSportsRunUi(listOf(installed), root))
        assertNull(readSportsRunUi(listOf(installed.copy(enabled = false)), root))
        assertNull(readSportsRunUi(listOf(installed, record("test.other")), root))
        File(root, "${installed.root}/${file.path}").writeBytes(ByteArray(source.size) { 1 })
        assertNull(readSportsRunUi(listOf(installed), root))
        assertNull(readSportsRunUi(listOf(installed.copy(root = "../outside")), root))
    }

    @Test fun onlyOneExtensionPerTargetCanBeEnabledAndNoneBecomesAHomePageOrTool() {
        val first = record()
        val second = record("test.other", enabled = false)
        val chosen = listOf(first, second).withPluginEnabled(second.id, true)
        assertFalse(chosen[0].enabled)
        assertTrue(chosen[1].enabled)
        assertTrue(pluginServices(chosen).isEmpty())
        assertTrue(chosen.registeredTools().none())
        assertTrue(chosen.withPluginEnabled(second.id, false).none { it.enabled })
    }

    @Test fun webUiEnablementOnlyCarriesAcrossTheSameTypeAndTarget() {
        val runtime = manifest().toRuntimeManifest()
        val previous = record(enabled = true)
        assertFalse(pluginShouldStartEnabled(runtime, null))
        assertTrue(pluginShouldStartEnabled(runtime, previous))
        assertFalse(pluginShouldStartEnabled(runtime, previous.copy(enabled = false)))
        assertFalse(pluginShouldStartEnabled(runtime, previous.copy(
            manifest = previous.manifest.copy(webUiTarget = "another-target"),
        )))
        assertFalse(pluginShouldStartEnabled(runtime, previous.copy(
            manifest = PluginManifest(id = "test.run_ui", name = "Old", type = "dex", versionCode = 1),
        )))
        val dex = PluginManifest(id = "test.run_ui", name = "DEX", type = "dex", versionCode = 2)
        assertFalse(pluginShouldStartEnabled(dex, previous))
        assertTrue(pluginShouldStartEnabled(dex, previous.copy(manifest = dex)))
    }

    @Test fun enabledWebUiUpdateNoticeMatchesTheRetainedPermission() {
        assertTrue(webUiInstallNotice(true).contains("继续以当前权限运行"))
        assertTrue(webUiInstallNotice(false).contains("默认停用"))
        assertFalse(webUiInstallNotice(false).contains("继续以当前权限运行"))
    }

    @Test fun scriptsOnlyRunInsideTheExactSchoolH5Path() {
        val extension = PluginWebUi("test.ui", source.toString(Charsets.UTF_8))
        val valid = "https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/view/h5xajt/#/pages/run/index"
        assertNotNull(extension.script(valid, 0, 0, 0, false))
        for (url in listOf(
            valid.replace("https:", "http:"), valid.replace(".cn/", ".cn:8443/"),
            valid.replace(".cn/", ".cn.evil.example/"), valid.replace("//ty", "//user@ty"),
            valid.replace("/view/h5xajt/", "/view/other/"),
            valid.replace("/view/h5xajt/", "/view/h5xajt/../other/"),
        )) assertNull(url, extension.script(url, 0, 0, 0, false))
    }

    private fun signedPackage(bytes: ByteArray = source): File {
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val manifest = manifest().copy(pubkey = Base64.getEncoder().encodeToString(key.public.encoded))
        val json = AppJson.encodeToString(PluginPackageManifest.serializer(), manifest).toByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").apply { initSign(key.private); update(json) }.sign()
        return temp.newFile().also { target ->
            ZipOutputStream(target.outputStream()).use { zip ->
                mapOf(
                    PACKAGE_MANIFEST_NAME to json,
                    PACKAGE_SIGNATURE_NAME to Base64.getEncoder().encode(signature),
                    file.path to bytes,
                ).forEach { (name, content) -> zip.putNextEntry(ZipEntry(name)); zip.write(content); zip.closeEntry() }
            }
        }
    }

    @Test fun extensionPackagesUseExistingSignatureAndFileVerification() {
        val inspected = PluginPackages.inspect(signedPackage())
        assertEquals("web-ui", inspected.runtime.type)
        assertEquals(file, inspected.runtime.webUiScript)
        assertThrows(IllegalArgumentException::class.java) { PluginPackages.inspect(signedPackage(byteArrayOf(1, 2))) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun installingIsOptInAndDisableUninstallAffectOnlyTheNextPageSnapshot() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val manager = PluginManager.get(RuntimeEnvironment.getApplication())
        try {
            val install = manager.inspectFile(signedPackage())
            manager.commit(install)
            assertFalse(manager.records.single().enabled)
            assertNull(manager.sportsRunUi())
            manager.setEnabled("test.run_ui", true)
            val openPage = requireNotNull(manager.sportsRunUi())
            manager.setEnabled("test.run_ui", false)
            assertNull(manager.sportsRunUi())
            assertEquals(source.toString(Charsets.UTF_8), openPage.source)
            manager.setEnabled("test.run_ui", true)
            manager.uninstall("test.run_ui")
            assertTrue(manager.records.isEmpty())
            assertNull(manager.sportsRunUi())
        } finally { Dispatchers.resetMain() }
    }

    @Test fun marketKeepsWebUiSeparateFromWebAndDex() {
        val entry = MarketIndexParser.parse("""{"schema":1,"plugins":[{
            "id":"test.ui","name":"UI","type":"web-ui","download":"https://example.org/ui.zip"
        }]}""").entries.single()
        assertEquals("web-ui", entry.type)
        assertTrue(entry.isWebUi)
        assertFalse(entry.isWeb)
    }
}
