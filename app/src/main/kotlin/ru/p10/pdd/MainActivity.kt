package ru.p10.pdd

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import ru.p10.pdd.core.SafetyRules
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.feature.casefile.CaseWorkspace
import ru.p10.pdd.ui.PddApp

class MainActivity : ComponentActivity() {
    private val repository by lazy { CaseRepository(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PddApp(repository, dialEmergency = ::openEmergencyDialer) { request, links ->
                CaseWorkspace(repository, request, links)
            }
        }
    }

    private fun openEmergencyDialer(): Boolean = try {
        startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", SafetyRules.emergencyNumber, null)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
