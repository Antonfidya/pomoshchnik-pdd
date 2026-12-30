package ru.p10.pdd.integration

import android.content.Intent
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.R

@RunWith(AndroidJUnit4::class)
class LauncherConfigurationTest {
    @Test
    fun appDrawerFindsOneEnabledEntryWithTheAdaptiveIcon() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)

        val entry = manager.queryIntentActivities(launcherIntent, 0).single()
        assertEquals(MainActivity::class.java.name, entry.activityInfo.name)
        assertTrue(entry.activityInfo.exported)
        assertEquals(context.getString(R.string.app_name), entry.loadLabel(manager).toString())
        assertTrue("Launcher entry has no app icon resource", entry.iconResource != 0)
        val icon = entry.loadIcon(manager)
        assertTrue(icon is AdaptiveIconDrawable)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertNotNull("Launcher icon has no monochrome layer", (icon as AdaptiveIconDrawable).monochrome)
        }
    }
}
