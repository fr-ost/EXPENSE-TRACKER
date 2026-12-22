package io.github.fr_ost.hisab

import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What only a phone can answer. */
class PhoneTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** The app's typeface has no taka sign: the phone's own fonts have to. */
    @Test
    fun hasATakaSign() = assertTrue(Paint().hasGlyph("৳"))

    @Test
    fun isTheRightApp() = assertEquals(BuildConfig.APPLICATION_ID, context.packageName)
}
