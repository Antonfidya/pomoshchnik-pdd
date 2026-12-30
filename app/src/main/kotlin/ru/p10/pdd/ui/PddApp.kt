package ru.p10.pdd.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import ru.p10.pdd.R
import ru.p10.pdd.core.*
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.content.edit
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.feature.casefile.CaseLinks
import ru.p10.pdd.feature.casefile.CaseRequest
import ru.p10.pdd.feature.casefile.CaseSection
import ru.p10.pdd.feature.casefile.accidentQuestion
import java.util.Date

internal enum class Page(val title: String) {
    HOME("Главная"), ASK("Консультант"), SOS("ДТП"), LEARN("Обучение"), GUIDE("Справочник"), PROFILE("Профиль"),
    INSPECTOR("Остановил инспектор"), POINT("Назвали пункт или статью"), STORY("Описать ситуацию"), CASES("Мои ДТП"),
    PLAN("План действий"), SETUP("Настройка под себя"), MY_DATA("Мои данные"), DOCUMENTS("Мои документы"), SETS("Мои билеты"),
    TRANSFER("Перенос данных"), ABOUT("О приложении")
}

@Composable
fun PddApp(repository: CaseRepository, dialEmergency: () -> Boolean, caseContent: @Composable (CaseRequest, CaseLinks) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", 0) }
    var mode by remember { mutableIntStateOf(prefs.getInt("mode", 0)) }
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val keyName = "custom-$dark"
    var colors by remember(dark) {
        mutableStateOf(prefs.getString(keyName, null)?.split(",")
            ?.takeIf { paletteError(it, dark) == null } ?: defaults(dark))
    }
    fun shade(light: Long, night: Long) = Color(if (dark) night else light)
    val paper = shade(0xfffaf1e3,0xff24201c)
    val (bg, ink, icon, gold) = colors.map { it.color() }
    val customIcons = colors != defaults(dark)
    val neutralIcon = defaults(dark)[2].color()
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView)
                .isAppearanceLightStatusBars = bg.luminance() >= .179f
        }
    }
    val accent = shade(0xff70501a,0xfff3cb73)
    val board = if (!dark && colors.last() == defaults(false).last())
        Brush.linearGradient(listOf(Color(0xffc2984e),Color(0xffefdca4),Color(0xffd0a754)))
        else Brush.horizontalGradient(List(2) { gold })
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (dark) Color(0xff251b0e) else paper,
        surface = paper, onSurface = ink, background = bg, onBackground = ink,
        error = shade(0xff9a2837,0xffffa4a8), onSurfaceVariant = ink,
        outline = shade(0xff8f7a68,0xff897867), outlineVariant = shade(0xff8f7a68,0xff897867),
        secondaryContainer = shade(0xffe6d3b1,0xff3a3020), onSecondaryContainer = ink)
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var caseId by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val cases by remember(repository, retry) {
        repository.observeCases().catch { error = true }
    }.collectAsState(initial = emptyList())
    var libraryTab by rememberSaveable { mutableStateOf(LibraryTab.RULES) }
    var caseSection by rememberSaveable { mutableStateOf<CaseSection?>(null) }
    var fromPlan by rememberSaveable { mutableStateOf(false) }
    var ownFrom by rememberSaveable { mutableStateOf(Page.PROFILE) }
    var question by rememberSaveable { mutableStateOf("") }
    val plan = remember { PlanStore(context) }
    var planRoute by remember { mutableStateOf(plan.route) }
    val actions = rememberCoroutineScope()
    var changingAnswers by rememberSaveable { mutableStateOf(false) }
    fun open(target: Page, id: String? = null, section: CaseSection? = null, planned: Boolean = false) {
        caseId = id
        caseSection = section
        fromPlan = planned
        question = ""
        changingAnswers = false
        page = target
    }
    /** Pages with own data open from several places and lead back to where they were opened. */
    fun openOwn(target: Page) {
        val from = page
        open(target)
        ownFrom = from
    }
    fun askAi(text: String, planned: Boolean) {
        open(Page.ASK, planned = planned)
        question = text
    }
    fun startPlan(route: AccidentRoute) {
        if (changingAnswers) plan.change(route) else plan.start(route)
        planRoute = route
        open(Page.PLAN)
    }
    /** The plan keeps one case; it appears with the first diagram, photo or notice. */
    fun withPlanCase(use: (AccidentDraft) -> Unit) {
        actions.launch {
            try {
                val stored = plan.caseId?.let { repository.observeCase(it).first() }
                use(stored ?: repository.create().also { plan.caseId = it.id })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            }
        }
    }
    fun openPlanCase(section: CaseSection) = withPlanCase { open(Page.CASES, it.id, section, planned = true) }
    var replacing by remember { mutableStateOf<Situation?>(null) }
    fun takeExample(example: Situation, replace: Boolean) = withPlanCase { stored ->
        val drawn = (repository.currentEdit(stored.id)?.draft ?: stored).diagram.cars.isNotEmpty()
        if (drawn && !replace) replacing = example
        else {
            repository.submitEdit(stored) { it.copy(diagram = example.diagram) }
            open(Page.CASES, stored.id, CaseSection.DIAGRAM, planned = true)
        }
    }
    var browserAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    var aiVersion by remember { mutableIntStateOf(0) }
    val access = rememberAiAccess(aiVersion)
    val system = LocalUriHandler.current
    val focus = LocalFocusManager.current
    val links = remember(system, focus) {
        val external: (String) -> Boolean = { url -> runCatching { system.openUri(url) }.isSuccess }
        LinkOpener(open = { url ->
            when (linkRoute(url)) {
                LinkRoute.PAGE -> {
                    focus.clearFocus()
                    browserAddress = url
                    true
                }
                LinkRoute.EXTERNAL, LinkRoute.SYSTEM -> external(url)
                LinkRoute.BLOCKED -> false
            }
        }, openExternally = external)
    }
    val covered = browserAddress != null || aiSettings
    val back = when(page) {
        Page.POINT, Page.STORY -> Page.INSPECTOR
        Page.PLAN -> Page.SOS
        Page.MY_DATA, Page.DOCUMENTS, Page.SETS, Page.TRANSFER, Page.ABOUT -> ownFrom
        Page.ASK, Page.CASES -> if (fromPlan) Page.PLAN else Page.HOME
        else -> Page.HOME
    }
    BackHandler(page != Page.HOME) { open(back) }
    MaterialTheme(colorScheme = scheme) {
      CompositionLocalProvider(LocalLinks provides links) {
        // Full-screen pages lie above the app, so the search and its answer stay as they were.
        Scaffold(modifier = Modifier.then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
            .background(bg).statusBarsPadding().imePadding(), containerColor = bg, bottomBar = {
            BoxWithConstraints(Modifier.fillMaxWidth().background(paper).navigationBarsPadding()) {
              val measurer = androidx.compose.ui.text.rememberTextMeasurer()
              val widths = Page.entries.take(5).map { tab ->
                  val measured = measurer.measure(tab.title, style = LocalTextStyle.current.copy(fontSize = 11.sp))
                  maxOf(48.dp, with(androidx.compose.ui.platform.LocalDensity.current) { measured.size.width.toDp() + 10.dp })
              }
              val extra = (maxWidth - widths.reduce { sum, width -> sum + width }).coerceAtLeast(0.dp) / 5
              Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Page.entries.take(5).forEachIndexed { index, target ->
                    val active = page == target || ((page == Page.CASES || page == Page.PLAN) && target == Page.SOS)
                    Column(Modifier.width(widths[index] + extra).heightIn(min = 56.dp).background(if(active) scheme.secondaryContainer else paper)
                        .clickable(role = Role.Tab) { open(target) }.semantics { selected = active }
                        .padding(horizontal = 4.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Marker(listOf("home","chat","alert","learn","book")[index], neutralIcon, 23)
                        Text(target.title, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
                    }
                }
            }
              }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                if (page == Page.CASES) caseContent(CaseRequest(caseId, caseSection), CaseLinks({ open(Page.SOS) },
                    { askAi(it, planned = fromPlan) }, if (fromPlan) ({ open(Page.PLAN) }) else null))
                else if (page == Page.LEARN) Learning(onOwnSets = { openOwn(Page.SETS) }, onBack = { open(back) })
                else if (page == Page.GUIDE) Library(libraryTab, { libraryTab = it }, { open(back) }, access, {
                    focus.clearFocus()
                    aiSettings = true
                }) { if (planRoute == AccidentRoute.EUROPROTOCOL) open(Page.PLAN) else startPlan(AccidentRoute.EUROPROTOCOL) }
                else key(page) {
                    Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (page != Page.HOME) TextButton(onClick = { open(back) }) { Text("Назад") }
                            if (page == Page.HOME) {
                                RoadMark(shade(0xff2f663d,0xff92bf9b))
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(if(page == Page.HOME) "Помощник ПДД" else page.title,
                                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold)
                            if (page == Page.HOME) TextButton(onClick = { open(Page.PROFILE) }) { Text(Page.PROFILE.title) }
                        }
                        if (page != Page.HOME && page != Page.SOS && question.isEmpty()) Scene(page)
                        when(page) {
                            Page.HOME -> {
                                Row(Modifier.fillMaxWidth().background(board, RoundedCornerShape(20.dp))
                                    .clickable(role = Role.Button) { open(Page.SOS) }, verticalAlignment = Alignment.CenterVertically) {
                                    Text("ДТП — что делать", Modifier.weight(1f).padding(20.dp), color = Color(0xff24180f), fontSize = 28.sp,
                                        lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                                    Turn()
                                }
                                Action(Page.INSPECTOR.title, shade(0xff1c6eae,0xff91ceff),"shield") { open(Page.INSPECTOR) }
                                SetupCard { open(Page.SETUP) }
                                Scene(Page.HOME)
                                Action("Задать вопрос",if (customIcons) icon else shade(0xff1a5eae,0xff86bfff),"chat") { open(Page.ASK) }
                                Action("Мои ДТП",scheme.error,"alert") { open(Page.CASES) }
                                Action("Дорожные знаки",if (customIcons) icon else shade(0xff1a5eae,0xff86bfff),"sign") {
                                    libraryTab = LibraryTab.SIGNS
                                    open(Page.GUIDE)
                                }
                                Action("Штрафы",if (customIcons) icon else shade(0xff825a00,0xfff8d76e),"ruble") {
                                    libraryTab = LibraryTab.FINES
                                    open(Page.GUIDE)
                                }
                                Action("Справочник",if (customIcons) icon else shade(0xff825a00,0xfff8d76e),"book") { open(Page.GUIDE) }
                                cases.firstOrNull()?.let { draft ->
                                    Action("Продолжить дело",if (customIcons) icon else shade(0xff7439aa,0xffd2a4ff),"document") { open(Page.CASES,draft.id) }
                                }
                            }
                            Page.SOS -> Safety(dialEmergency, { open(Page.CASES) },
                                resume = if (planRoute == null) null else ({ open(Page.PLAN) }), openPlan = ::startPlan)
                            Page.PLAN -> planRoute?.let { route ->
                                PlanScreen(plan, route, PlanActions(
                                    diagram = { openPlanCase(CaseSection.DIAGRAM) },
                                    notice = { openPlanCase(CaseSection.NOTICE) },
                                    casePhotos = { openPlanCase(CaseSection.EVIDENCE) },
                                    askAi = { withPlanCase { askAi(accidentQuestion(repository.currentEdit(it.id)?.draft ?: it), planned = true) } },
                                    takeExample = { takeExample(it, replace = false) },
                                    askAbout = { askAi(it.question(), planned = true) },
                                    dial = dialEmergency,
                                    restart = { open(Page.SOS); changingAnswers = true },
                                ))
                                replacing?.let { example ->
                                    AlertDialog(onDismissRequest = { replacing = null }, title = { Text("Заменить вашу схему примером?") },
                                        text = { Text("В деле уже есть схема. Она будет заменена.") },
                                        confirmButton = { TextButton(onClick = { replacing = null; takeExample(example, replace = true) }) { Text("Заменить") } },
                                        dismissButton = { TextButton(onClick = { replacing = null }) { Text("Отмена") } })
                                }
                            }
                            Page.INSPECTOR -> listOf(Page.POINT,Page.STORY).forEach {
                                Action(it.title,neutralIcon,"›") { open(it) }
                            }
                            Page.SETUP -> SetupScreen(access.connected, SetupLinks({ openOwn(Page.MY_DATA) }, { focus.clearFocus(); aiSettings = true },
                                { openOwn(Page.SETS) }, { openOwn(Page.DOCUMENTS) }, { openOwn(Page.TRANSFER) }, { openOwn(Page.ABOUT) }))
                            Page.MY_DATA -> MyDataScreen()
                            Page.DOCUMENTS -> DocumentsScreen()
                            Page.SETS -> SetsScreen { open(Page.LEARN) }
                            Page.TRANSFER -> TransferScreen(repository)
                            Page.ABOUT -> AboutScreen()
                            Page.PROFILE -> {
                                Action(Page.MY_DATA.title, neutralIcon, "person") { openOwn(Page.MY_DATA) }
                                Action(Page.SETS.title, neutralIcon, "learn") { openOwn(Page.SETS) }
                                Action(Page.DOCUMENTS.title, neutralIcon, "document") { openOwn(Page.DOCUMENTS) }
                                Action(Page.TRANSFER.title, neutralIcon, "›") { openOwn(Page.TRANSFER) }
                                Action(Page.ABOUT.title, neutralIcon, "›") { openOwn(Page.ABOUT) }
                                Action("Подключение ИИ", neutralIcon, "chat") { aiSettings = true }
                                Text(if (access.connected) "Подключено: " + access.services.filter(access::ready).joinToString { it.title }
                                    else "Ключ не введён. ИИ ответит в приложении после подключения.",
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("Тема приложения", style = MaterialTheme.typography.titleLarge)
                                listOf("Как в системе","Светлая • Песок","Тёмная • Уголь").forEachIndexed { index, label ->
                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .clickable(role = Role.RadioButton) {
                                            mode = index
                                            prefs.edit { putInt("mode", mode) }
                                        }.semantics { selected = mode == index },
                                        verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(mode == index, null, Modifier.padding(12.dp))
                                        Text(label)
                                    }
                                }
                                Editor(dark, colors) {
                                    colors = it
                                    prefs.edit {
                                        if (it == defaults(dark)) remove(keyName)
                                        else putString(keyName, it.joinToString(","))
                                    }
                                }
                                HomeScreenShortcut()
                                Text("История дел", style = MaterialTheme.typography.titleLarge)
                                if (cases.isEmpty() && !error) Text("Нет сохранённых дел")
                                var pending by remember { mutableStateOf<AccidentDraft?>(null) }
                                val scope = rememberCoroutineScope()
                                cases.forEach { draft ->
                                    TextButton(onClick = { open(Page.CASES,draft.id) }) {
                                        Text("ДТП • " + java.text.DateFormat.getDateTimeInstance().format(Date(draft.createdAtMillis)))
                                    }
                                    TextButton(onClick = { pending = draft }) { Text("Удалить дело", color = scheme.error) }
                                }
                                pending?.let { draft ->
                                    AlertDialog(onDismissRequest = { pending = null }, title = { Text("Удалить дело и его материалы?") },
                                        confirmButton = { TextButton(onClick = {
                                            pending = null
                                            scope.launch { runCatching { repository.delete(draft.id) }.onFailure { error = true } }
                                        }) { Text("Удалить") } },
                                        dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } })
                                }
                            }
                            else -> Guide(page, access, { focus.clearFocus(); aiSettings = true }, draft = question)
                        }
                        if (error) TextButton(onClick = { error = false; retry++ }) {
                            Text("Ошибка хранилища. Повторить загрузку списка")
                        }
                    }
                }
            }
        }
        if (aiSettings) AiSettingsScreen(access, onChanged = { aiVersion++ }, onClose = { aiSettings = false })
        browserAddress?.let { address ->
            InAppBrowser(address, links.openExternally, onClose = { browserAddress = null })
        }
      }
    }
}

@Composable
private fun Action(title: String, tint: Color, mark: String, action: () -> Unit) {
    Surface(onClick = action, shape = RoundedCornerShape(14.dp), modifier = Modifier.testTag("action-$title")) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark == "shield") Canvas(Modifier.size(32.dp)) {
                val s = size.width / 32
                val path = Path().apply {
                    moveTo(3*s,5*s); lineTo(16*s,s); lineTo(29*s,5*s)
                    cubicTo(29*s,20*s,26*s,25*s,16*s,31*s)
                    cubicTo(6*s,25*s,3*s,20*s,3*s,5*s)
                }
                drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(2*s))
            } else Marker(mark, tint)
            Text(title,Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
            if (mark == "shield") {
                Canvas(Modifier.size(32.dp)) {
                    val unit = size.width / 32
                    for (direction in listOf(-1, 1)) {
                        val tip = Offset((16 + 10 * direction) * unit, 5 * unit)
                        val handle = Offset((16 - 10 * direction) * unit, 27 * unit)
                        drawLine(tint, tip, handle, 2 * unit, StrokeCap.Round)
                        for (fraction in listOf(.12f, .32f, .63f, .84f)) {
                            val start = tip + (handle - tip) * fraction
                            val end = tip + (handle - tip) * (fraction + .12f)
                            drawLine(tint, start, end, 5 * unit, StrokeCap.Butt)
                        }
                    }
                }
            } else Text("›",Modifier.clearAndSetSemantics {}, color = tint)
        }
    }
}

@Composable
private fun RoadMark(tint: Color) {
    Canvas(Modifier.size(28.dp)) {
        val s = size.width / 28
        for (i in listOf(-1, 1)) {
            drawLine(tint, Offset((14+5*i)*s,3*s), Offset((14+11*i)*s,25*s), 3*s)
        }
        drawLine(tint, Offset(s,11*s), Offset(27*s,11*s),3*s)
        drawLine(tint, Offset(14*s,15*s), Offset(14*s,24*s),2*s)
    }
}



