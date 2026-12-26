package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.ui.BaranViewModel
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityLaunchTest {

    @Test
    fun mainActivity_andBaranViewModel_instantiateWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<BaranApplication>()
        val vm = BaranViewModel(app)
        assertNotNull(vm.sessionState.value)
        assertNotNull(vm.permissions.value)

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        assertNotNull(controller.get())
    }
}
