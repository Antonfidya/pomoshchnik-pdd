package ru.p10.pdd.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp

internal fun String.color() = Color(removePrefix("#").toLong(16) or 0xff000000L)

internal fun defaults(dark: Boolean) = if (dark) listOf("#191714","#F6EFE5","#F6EFE5","#ECC665")
    else listOf("#EFDFC6","#201811","#201811","#D8B15E")

fun paletteError(values: List<String>, dark: Boolean): String? {
    if (values.size != 4 || values.any { !Regex("#?[0-9a-fA-F]{6}").matches(it) })
        return "Укажите шесть цифр HEX, например #70501A."
    val (bg, text, icon, button) = values.map { it.color() }
    fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + .05f
        val y = b.luminance() + .05f
        return maxOf(x/y, y/x)
    }
    val surfaces = if (dark) listOf(bg, Color(0xff24201c), Color(0xff3a3020))
        else listOf(bg, Color(0xfffaf1e3), Color(0xffe6d3b1))
    val fixed = if (dark) listOf(Color(0xfff3cb73),Color(0xffffa4a8))
        else listOf(Color(0xff70501a),Color(0xff9a2837))
    return when {
        fixed.any { contrast(it,bg) < 4.5f } -> "Измените фон для контраста с подсказками."
        surfaces.any { contrast(it,text) < 4.5f } -> "Увеличьте контраст текста с фоном и карточками."
        surfaces.any { contrast(it,icon) < 3f } -> "Увеличьте контраст значков с фоном и карточками."
        contrast(button,Color(0xff24180f)) < 4.5f -> "Выберите более светлый фон главной кнопки."
        else -> null
    }
}

@Composable
internal fun Editor(dark: Boolean, colors: List<String>, save: (List<String>) -> Unit) {
    var draft by remember(dark, colors) { mutableStateOf(colors) }
    val error = paletteError(draft, dark)
    Text("Свой стиль • " + if (dark) "тёмная тема" else "светлая тема")
    listOf("Фон","Текст","Обычные значки","Главная кнопка").forEachIndexed { index, label ->
        OutlinedTextField(draft[index], { value ->
            draft = draft.toMutableList().apply { set(index, value.trim()) }
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("$label • HEX") },
            leadingIcon = {
                if (Regex("#?[0-9a-fA-F]{6}").matches(draft[index]))
                    Box(Modifier.size(24.dp).background(draft[index].color()))
            })
    }
    if (error != null) {
        Text(error, color = MaterialTheme.colorScheme.error)
        val standard = defaults(dark)
        val corrected = draft.indices.asSequence()
            .map { index ->
                draft.toMutableList().apply { set(index, standard[index]) }.toList()
            }
            .firstOrNull { paletteError(it, dark) == null } ?: standard
        val names = listOf("фон", "текст", "значки", "главная кнопка")
        val changes = corrected.indices.filter { corrected[it] != draft[it] }
            .joinToString(", ") { "${names[it]} ${corrected[it]}" }
        Text("Для читаемости предлагаем: $changes.")
        TextButton(onClick = { draft = corrected }) { Text("Применить предложенные цвета") }
    }
    if (error == null && draft != colors) Text("Нажмите «Сохранить цвета», чтобы применить выбранные.")
    Button(enabled = error == null && draft != colors, onClick = {
        save(draft.map { "#" + it.removePrefix("#").uppercase() })
    }) { Text("Сохранить цвета") }
    TextButton(onClick = {
        draft = if (dark) listOf("#24201C","#C4B7A8","#F3CB73","#F3CB73")
            else listOf("#FAF1E3","#514237","#70501A","#E3BA69")
    }) { Text("Мягкая палитра") }
    TextButton(onClick = { draft = defaults(dark); save(draft) }) { Text("Сбросить текущую тему") }
}
