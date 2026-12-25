package com.xjtu.toolbox.main

import android.app.Application
import com.xjtu.toolbox.data.CredentialStore
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.platform.initDataPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LaunchNoticesTest {

    @Test
    fun checkOnceExecutesActionOnlyOnce() = runTest {
        val context = RuntimeEnvironment.getApplication()
        initAndroidPlatform(context)
        initDataPlatform(context)
        val notices = LaunchNotices(context, CredentialStore(context), CoroutineScope(SupervisorJob()))

        var count = 0
        notices.checkOnce { count++ }
        notices.checkOnce { count++ }
        assertEquals(1, count)
    }
}
