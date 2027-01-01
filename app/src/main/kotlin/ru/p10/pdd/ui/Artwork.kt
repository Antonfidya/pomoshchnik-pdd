package ru.p10.pdd.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.p10.pdd.R

@Composable
internal fun Scene(page: Page) {
    val (id, description) = when(page) {
        Page.HOME -> R.drawable.home to "Городской перекрёсток с машинами в солнечный день"
        Page.ASK -> R.drawable.consultant to "Бирюзовая машина перед Т-образным перекрёстком"
        Page.INSPECTOR -> R.drawable.inspector to "Водитель разговаривает с сотрудником рядом с остановленной машиной"
        Page.PROFILE -> R.drawable.profile to "Бирюзовый автомобиль в гараже на закате"
        Page.GUIDE -> R.drawable.guide to "Пешеход на переходе с островком, машина ждёт"
        Page.SOS -> R.drawable.emergency to "Бирюзовый и оранжевый автомобили столкнулись на перекрёстке"
        else -> return
    }
    Image(painterResource(id), description, Modifier.fillMaxWidth().aspectRatio(SCENE_RATIO).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
}

/** The illustrations are drawn twice as wide as high. */
internal const val SCENE_RATIO = 2f

/** An illustration from the assets. The place is kept while it loads, so the text below does not jump. */
@Composable
internal fun AssetPicture(path: String, description: String?, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { assets.open(path).use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull() }
    }
    Box(modifier) { image?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

@Composable
internal fun Turn() {
    Canvas(Modifier.size(92.dp)) {
        val u = size.width / 92
        val ink = Color(0xff24180f)
        val route = Path().apply {
            moveTo(10*u,92*u)
            cubicTo(10*u,20*u,20*u,10*u,86*u,10*u)
        }
        drawPath(route, ink, style = Stroke(2*u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6*u,5*u))))
        val arrow = Path().apply {
            moveTo(30*u,92*u)
            cubicTo(30*u,49*u,34*u,40*u,75*u,40*u)
            moveTo(60*u,25*u)
            lineTo(76*u,40*u)
            lineTo(60*u,55*u)
        }
        drawPath(arrow, ink, style = Stroke(7*u))
    }
}

@Composable
internal fun Marker(kind: String, tint: Color, width: Int = 32) {
    Canvas(Modifier.size(width.dp)) {
        val u = size.width / 32
        val stroke = Stroke(width = 2.4f*u, join = StrokeJoin.Round, cap = StrokeCap.Round)
        fun line(vararg points: Int) {
            val p = Path()
            p.moveTo(points[0]*u, points[1]*u)
            for (i in 2 until points.size step 2) p.lineTo(points[i]*u, points[i+1]*u)
            drawPath(p, tint, style = stroke)
        }
        when (kind) {
            "home" -> line(2,15,16,3,30,15,26,15,26,28,19,28,19,19,13,19,13,28,6,28,6,15,2,15)
            "person" -> {
                drawCircle(tint,6*u,Offset(16*u,9*u),style = stroke)
                drawPath(Path().apply {
                    moveTo(4*u,28*u)
                    cubicTo(4*u,14*u,28*u,14*u,28*u,28*u)
                    close()
                }, tint, style = stroke)
            }
            "chat" -> {
                line(3,5,29,5,29,23,14,23,7,29,7,23,3,23,3,5)
                for (i in 10..22 step 6) drawCircle(tint,1.6f*u,Offset(i*u,14*u))
            }
            "alert" -> {
                line(16,2,30,16,16,30,2,16,16,2)
                line(16,10,16,17)
                drawCircle(tint,1.6f*u,Offset(16*u,22*u))
            }
            "sign" -> {
                line(16,4,29,26,3,26,16,4)
                line(16,12,16,18)
                drawCircle(tint,1.6f*u,Offset(16*u,22*u))
            }
            "ruble" -> {
                line(11,29,11,4,18,4,23,7,23,14,18,17,7,17)
                line(7,23,18,23)
            }
            "book" -> {
                line(16,8,10,5,2,5,2,25,10,25,16,28,22,25,30,25,30,5,22,5,16,8,16,28)
            }
            "learn" -> {
                line(16,5,30,12,16,19,2,12,16,5)
                line(7,15,7,23,16,28,25,23,25,15)
                line(30,12,30,22)
            }
            "document" -> {
                line(6,3,19,3,26,10,26,29,6,29,6,3)
                line(19,3,19,10,26,10)
                line(11,16,21,16)
                line(11,22,19,22)
            }
            else -> line(10,6,20,16,10,26)
        }
    }
}
