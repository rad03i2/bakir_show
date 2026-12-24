package com.bakir.makhzan

import android.app.Application
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShowStartupTest {
    @Test fun opensPopulatedWithoutCredentials() {
        val context: Application = RuntimeEnvironment.getApplication()
        val vm = MakhzanViewModel(context)
        val boot = runBlocking { withTimeout(20000) { vm.boot.first { it != Boot.Loading } } }
        assertEquals(Boot.Ready, boot)
        assertEquals("com.bakir.makhzan.show", BuildConfig.APPLICATION_ID)
        val state = checkNotNull(vm.state.value)
        assertEquals("مخزن ئاڤا",state.shopName)
        assertEquals(76,state.activeCustomers.size)
        assertTrue(state.access.canManageUsers)
        assertFalse(File(context.filesDir,"sync.json").exists())
        assertFalse(File(context.filesDir,"session.bin").exists())
    }
}
