package tech.levian.body.platform

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35])
class PhotoPrivacyTest {
    @Test fun overlappingPhotoScreensKeepWindowSecureUntilTheLastOneLeaves() {
        Robolectric.buildActivity(Activity::class.java).setup().use {
            val window = it.get().window
            fun secure() = window.attributes.flags and FLAG_SECURE != 0
            val gallery = protectPhotoWindow(window)
            val comparison = protectPhotoWindow(window)
            gallery()
            assertTrue(secure())
            comparison()
            assertFalse(secure())
            window.addFlags(FLAG_SECURE)
            protectPhotoWindow(window)()
            assertTrue(secure())
        }
    }
}
