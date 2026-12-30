package ru.p10.pdd.ui

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal class References(val signs: SignBook, val credits: Map<String, SignCredit>, val fines: FineBook)

/** Signs and fines stored on the phone; one parsed copy serves every screen of the process. */
internal object ReferenceLibrary {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var loaded: Result<References>? = null

    suspend fun load(assets: AssetManager): Result<References> = lock.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            runCatching {
                References(
                    json.decodeFromString(assets.text("signs.json")),
                    json.decodeFromString<List<SignCredit>>(assets.text("sign-credits.json")).associateBy(SignCredit::number),
                    json.decodeFromString(assets.text("fines.json")),
                )
            }
        }.also { loaded = it }
    }

    private fun AssetManager.text(name: String): String = open("reference/$name").bufferedReader().use { it.readText() }
}

@Composable
internal fun rememberReferences(): Result<References>? {
    val assets = LocalContext.current.assets
    val references by produceState<Result<References>?>(null, assets) { value = ReferenceLibrary.load(assets) }
    return references
}

private val pictures = LruCache<String, ImageBitmap>(120)

/** The picture of a sign. The number and the title stand beside it, so it has no description of its own. */
@Composable
internal fun SignPicture(number: String, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val bitmap by produceState(pictures.get(number), number) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                assets.open("reference/signs/$number.webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()?.also { pictures.put(number, it) }
        }
    }
    Box(modifier) { bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) } }
}
