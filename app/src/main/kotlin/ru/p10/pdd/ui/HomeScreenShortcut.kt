package ru.p10.pdd.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ru.p10.pdd.MainActivity
import ru.p10.pdd.R

@Composable
internal fun HomeScreenShortcut() {
    val context = LocalContext.current
    var requested by rememberSaveable { mutableStateOf<Boolean?>(null) }
    OutlinedButton(onClick = { requested = requestHomeScreenShortcut(context) }) {
        Text("Добавить ярлык на главный экран")
    }
    if (requested != null) {
        // Some launchers accept the request and show nothing, so the manual way is always named.
        Text((if (requested == true) "Подтвердите добавление в окне телефона. Окна нет? " else "") +
            "В списке приложений нажмите и удерживайте значок «Помощник ПДД», затем перетащите его на главный экран.")
    }
}

private fun requestHomeScreenShortcut(context: Context): Boolean {
    val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
    return try {
        if (!manager.isRequestPinShortcutSupported) return false
        val activity = ComponentName(context, MainActivity::class.java)
        val shortcut = ShortcutInfo.Builder(context, "open-pdd")
            .setActivity(activity)
            .setIntent(Intent.makeMainActivity(activity))
            .setShortLabel(context.getString(R.string.app_name))
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .build()
        manager.requestPinShortcut(shortcut, null)
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
