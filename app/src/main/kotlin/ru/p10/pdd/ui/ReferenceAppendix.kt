package ru.p10.pdd.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val APPENDIX = "appendix-road-signs-2025-07.pdf"
private const val FIRST_APPENDIX_PAGE = 51
private const val LAST_APPENDIX_PAGE = 120
private val appendixCacheLock = Any()

/** The printed Appendix 1 opened at the page of a sign. */
@Composable
internal fun ReferenceAppendix(start: Int) {
    var opened by rememberSaveable(start) { mutableStateOf<Int?>(null) }
    var zoomed by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { opened = if (opened == null) start else null }) {
        Text(if (opened == null) "Страница приложения 1 · офлайн" else "Свернуть приложение 1")
    }
    val page = opened ?: return

    val viewport = remember { BringIntoViewRequester() }
    var bodyHeight by remember { mutableIntStateOf(0) }
    val viewportHeight = (LocalConfiguration.current.screenHeightDp - 160).coerceIn(200, 540).dp
    val revealHeight = with(LocalDensity.current) { viewportHeight.toPx() }
    Column(Modifier.bringIntoViewRequester(viewport).onSizeChanged { bodyHeight = it.height }) {
        Text("Приложение 1 к ПДД РФ · печатный вид от 16.07.2025, текст выше новее")
        Text("Страница $page из $LAST_APPENDIX_PAGE в источнике")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = page > FIRST_APPENDIX_PAGE, onClick = { opened = page - 1 }) { Text("Назад") }
            TextButton(enabled = page < LAST_APPENDIX_PAGE, onClick = { opened = page + 1 }) { Text("Дальше") }
            TextButton(onClick = { zoomed = !zoomed }) { Text(if (zoomed) "Уменьшить" else "Увеличить") }
        }
        key(page) {
            AppendixPage(page, zoomed) {
                withFrameNanos { }
                if (bodyHeight > 0) {
                    viewport.bringIntoView(Rect(0f, 0f, 1f, minOf(bodyHeight.toFloat(), revealHeight)))
                }
            }
        }
    }
}

@Composable
private fun AppendixPage(page: Int, zoomed: Boolean, onPageReady: suspend () -> Unit) {
    val context = LocalContext.current.applicationContext
    val rendered by produceState<Result<Bitmap>?>(null, context, page) {
        value = withContext(Dispatchers.IO) {
            runCatching { renderAppendixPage(context, page - FIRST_APPENDIX_PAGE) }
        }
    }
    val result = rendered
    if (result == null) {
        CircularProgressIndicator()
    } else {
        val bitmap = result.getOrNull()
        if (bitmap == null) {
            Text("Страницу не удалось открыть. Рисунок и текст знака есть выше.")
        } else {
            LaunchedEffect(bitmap) { onPageReady() }
            val image = remember(bitmap) { bitmap.asImageBitmap() }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val pageWidth = maxWidth * if (zoomed) 2f else 1f
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    Image(image, contentDescription = "Страница $page приложения 1",
                        modifier = Modifier.width(pageWidth)
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height))
                }
            }
        }
    }
}

private fun renderAppendixPage(context: Context, position: Int): Bitmap {
    val file = synchronized(appendixCacheLock) {
        val target = File(context.cacheDir, APPENDIX)
        if (!target.isFile) {
            val temporary = File.createTempFile("signs-", ".pdf", context.cacheDir)
            try {
                context.assets.open("reference/$APPENDIX").use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                check(temporary.renameTo(target))
            } finally {
                temporary.delete()
            }
        }
        target
    }
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            renderer.openPage(position).use { page ->
                val width = 1260
                val height = width * page.height / page.width
                return createBitmap(width, height).apply {
                    eraseColor(Color.WHITE)
                    page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    }
}
