@file:OptIn(ExperimentalMaterial3Api::class)

package com.limitlock

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.limitlock.core.fmtClock
import com.limitlock.core.fmtMin
import com.limitlock.core.Perms
import com.limitlock.engine.Enforcer
import com.limitlock.engine.WatchService
import com.limitlock.backup.Backup
import com.limitlock.focus.Focus
import com.limitlock.focus.FocusTile
import com.limitlock.widget.LimitWidget
import com.limitlock.engine.LockCard
import com.limitlock.tasks.Reminders
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import com.limitlock.engine.Guard
import com.limitlock.review.WeekReview
import com.limitlock.strict.Strict
import com.limitlock.ui.WeekScreen
import com.limitlock.web.Sites
import com.limitlock.ui.TaskSheetContent
import com.limitlock.schedule.Schedule
import com.limitlock.schedule.Schedules
import com.limitlock.ui.ScheduleItem
import com.limitlock.ui.ScheduleSheetContent
import com.limitlock.limits.Levels
import com.limitlock.limits.RuleStore
import com.limitlock.limits.SaveResult
import com.limitlock.settings.Config
import com.limitlock.ui.aggressiveOem
import com.limitlock.ui.AppInfo
import com.limitlock.ui.AppSheetContent
import com.limitlock.ui.FocusSheetContent
import com.limitlock.ui.HomeScreen
import com.limitlock.ui.LimitTheme
import com.limitlock.ui.LocalPalette
import com.limitlock.ui.PickerScreen
import com.limitlock.ui.SettingsScreen
import com.limitlock.ui.SettingsState
import com.limitlock.ui.SetupScreen
import com.limitlock.ui.UpdateUi
import com.limitlock.update.UpdateInstaller
import com.limitlock.update.Updater
import com.limitlock.core.Day
import com.limitlock.history.UsageHistory
import com.limitlock.ui.AppUse
import com.limitlock.ui.ScreenTimeDay
import com.limitlock.ui.ScreenTimeScreen
import com.limitlock.usage.DayStats
import com.limitlock.usage.DayUsage

class MainActivity : ComponentActivity() {
    private val resumes = mutableIntStateOf(0)
    private val focusAsks = mutableIntStateOf(0)
    private val weekAsks = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { LimitTheme { App(resumes.intValue, focusAsks.intValue, weekAsks.intValue) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** Opened from the Focus tile (straight to the focus picker) or the weekly review notification. */
    private fun handle(i: Intent?) {
        when (i?.getStringExtra(EXTRA_OPEN)) {
            OPEN_FOCUS -> focusAsks.intValue++
            OPEN_WEEK -> weekAsks.intValue++
            else -> return
        }
        i.removeExtra(EXTRA_OPEN)
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_FOCUS = "focus"
        const val OPEN_WEEK = "week"
    }

    override fun onResume() {
        super.onResume()
        resumes.intValue++
        WatchService.startIfNeeded(this)
        com.limitlock.protect.Protection.applyRecents(this)
    }

    /** Leaving the app is when limits or focus may have just changed: bring the widget up to date. */
    override fun onStop() {
        super.onStop()
        LimitWidget.refresh(this)
    }
}

private fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val size = (48 * ctx.resources.displayMetrics.density).toInt()
    return pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
        .filter { it != ctx.packageName }
        .mapNotNull { pkg ->
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                AppInfo(pkg, pm.getApplicationLabel(info).toString(), pm.getApplicationIcon(info).toBitmap(size, size).asImageBitmap())
            } catch (_: Exception) { null }
        }
        .sortedBy { it.label.lowercase() }
}

private enum class Screen { Setup, Home, Picker, Settings, ScreenTime, Week }

private fun scheduleItems(ctx: Context, now: Long = System.currentTimeMillis()) =
    Schedules.all(ctx).map { ScheduleItem(it.id, it.name, it.summary(), it.on, Schedules.isActive(it, now)) }

@Composable
private fun App(resumes: Int, focusAsks: Int = 0, weekAsks: Int = 0) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val ui = remember { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    val p = LocalPalette.current

    var rules by remember { mutableStateOf(RuleStore.all(ctx)) }
    var pending by remember { mutableStateOf(RuleStore.pending(ctx)) }
    var perms by remember { mutableStateOf(Perms.check(ctx)) }
    var usage by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var setupDone by remember { mutableStateOf(ui.getBoolean("setupDone", false)) }
    var showSetup by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var inSettings by remember { mutableStateOf(false) }
    var inScreenTime by remember { mutableStateOf(false) }
    var inWeek by remember { mutableStateOf(false) }
    var todayStats by remember { mutableStateOf<DayStats?>(null) }
    var opensToday by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var strictAsk by remember { mutableStateOf<Int?>(null) }
    fun readSettings() = SettingsState(
        Config.quietOn(ctx), Config.quietStart(ctx), Config.quietEnd(ctx), Config.quietActive(ctx),
        Config.summaryOn(ctx),
        BuildConfig.VERSION_NAME,
        updatesOn = Updater.enabled(ctx),
        updateStatus = Updater.status(ctx),
        updatesAvailable = Updater.repo.isNotBlank(),
        schedules = scheduleItems(ctx),
        guardOn = Guard.isEnabled(ctx),
        sitesOn = Sites.on(ctx),
        strictUntil = Strict.until(ctx).takeIf { it > System.currentTimeMillis() } ?: 0L,
        strictWithFocus = Strict.withFocus(ctx),
        strictFocusLocked = Strict.withFocus(ctx) && Focus.active(ctx),
        weeklyOn = Config.weeklyOn(ctx),
        hideRecents = com.limitlock.protect.Protection.hideRecentsPref(ctx),
        hideRecentsForced = Strict.active(ctx),
        lockWhenOff = com.limitlock.protect.Protection.lockWhenOff(ctx),
        canOverlay = com.limitlock.protect.Protection.canOverlay(ctx),
        uninstallBlocked = com.limitlock.protect.Protection.isAdmin(ctx),
        wallpapers = com.limitlock.wallpaper.Scenes.available(ctx),
        wallpaper = com.limitlock.wallpaper.Scenes.chosen(ctx),
        wallpaperSet = com.limitlock.wallpaper.LimitWallpaper.isSet(ctx),
    )
    var settings by remember { mutableStateOf(readSettings()) }
    var sheetPkg by remember { mutableStateOf<String?>(null) }
    var focusSheet by remember { mutableStateOf(false) }
    var focusUntil by remember { mutableLongStateOf(Focus.until(ctx)) }
    var focusStartedAt by remember { mutableLongStateOf(Focus.startedAt(ctx)) }
    fun refreshFocus() {
        val changed = focusUntil != Focus.until(ctx)
        focusUntil = Focus.until(ctx); focusStartedAt = Focus.startedAt(ctx)
        if (changed) { FocusTile.refresh(ctx); LockCard.refresh(ctx) }
    }
    LaunchedEffect(focusAsks) { if (focusAsks > 0 && !Focus.active(ctx)) focusSheet = true }

    // ---- Today list ----
    var tasks by remember { mutableStateOf<List<Task>>(emptyList()) }
    var taskSheet by remember { mutableStateOf<Task?>(null) }
    fun refreshTasks() { tasks = Tasks.today(ctx) }
    fun tasksChanged() {
        refreshTasks()
        LockCard.refresh(ctx)
        Reminders.schedule(ctx)
    }

    // ---- schedules ----
    var scheduleOpen by remember { mutableStateOf(false) }
    var scheduleEditing by remember { mutableStateOf<Schedule?>(null) }

    fun refreshRules() { rules = RuleStore.all(ctx); pending = RuleStore.pending(ctx) }

    // ---- updates from GitHub Releases ----
    var release by remember { mutableStateOf(Updater.available(ctx)) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    fun say(msg: String) { scope.launch { snack.showSnackbar(msg) } }
    fun startUpdate() {
        val r = release ?: return
        if (downloadProgress != null) return
        scope.launch {
            downloadProgress = 0f
            val apk = try {
                UpdateInstaller.download(ctx, r) { pr -> scope.launch { downloadProgress = pr } }
            } catch (_: Exception) {
                null
            }
            downloadProgress = null
            if (apk == null) { say("Download failed. Check your internet and try again."); return@launch }
            UpdateInstaller.verify(ctx, apk)?.let { say(it); return@launch }
            when (val res = UpdateInstaller.install(ctx, apk)) {
                UpdateInstaller.Result.NeedsPermission -> say("Allow LimitLock to install updates, then tap Update again.")
                is UpdateInstaller.Result.Failed -> say(res.reason)
                UpdateInstaller.Result.Started -> {}
            }
        }
    }

    // Refresh when the app comes back to the front, then every few seconds while it is open.
    // With Accessibility on the numbers are live; otherwise they come from Android's (slower) usage records.
    LaunchedEffect(resumes) {
        while (true) {
            refreshRules()
            refreshFocus()
            refreshTasks()
            perms = Perms.check(ctx)
            val canRead = perms.usage
            val live = if (Enforcer.isLive) Enforcer.liveUsage() else null
            val t = System.currentTimeMillis()
            val du = withContext(Dispatchers.Default) { if (canRead) DayUsage.today(ctx) else null }
            usage = live ?: du?.all(t) ?: emptyMap()
            opensToday = if (live != null) Enforcer.liveOpens() else du?.allOpens() ?: emptyMap()
            todayStats = du?.let { d ->
                withContext(Dispatchers.Default) { UsageHistory.withLive(ctx, d.stats(t, UsageHistory.appFilter(ctx)), live.orEmpty()) }
            }
            now = System.currentTimeMillis()
            settings = readSettings()
            Updater.checkIfDue(ctx, now)
            release = Updater.available(ctx)
            delay(if (Enforcer.isLive) 5_000 else 30_000)
        }
    }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.Default) { loadApps(ctx) } }
    val byPkg = remember(apps) { apps.orEmpty().associateBy { it.pkg } }

    // ---- Screen time page: today live, earlier days from saved history ----
    var stSelected by remember { mutableLongStateOf(Day.start()) }
    var stDay by remember { mutableStateOf<ScreenTimeDay?>(null) }
    var stLoading by remember { mutableStateOf(false) }
    var stWeek by remember { mutableStateOf<List<Pair<Long, Long>>>(emptyList()) }
    var savedSince by remember { mutableStateOf<Long?>(null) }
    var historyVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(inScreenTime) {
        if (!inScreenTime) return@LaunchedEffect
        withContext(Dispatchers.IO) { runCatching { UsageHistory.sync(ctx) } }   // save any day Android may soon forget
        historyVersion++
    }
    LaunchedEffect(inScreenTime, stSelected, historyVersion, todayStats, byPkg, rules, tasks) {
        if (!inScreenTime) return@LaunchedEffect
        val today = Day.start()
        stLoading = stDay?.dayStart != stSelected
        val sel = stSelected
        val loaded = withContext(Dispatchers.IO) {
            val stats = if (sel == today) todayStats ?: UsageHistory.day(ctx, sel) else UsageHistory.day(ctx, sel)
            val labels = UsageHistory.labels(ctx)
            val day = stats?.let { s ->
                ScreenTimeDay(
                    dayStart = sel,
                    totalMs = s.totalMs,
                    apps = s.appMs.entries.sortedByDescending { it.value }.map { (pkg, ms) ->
                        AppUse(byPkg[pkg] ?: AppInfo(pkg, labels[pkg] ?: pkg, null), ms, s.opens[pkg] ?: 0, rules[pkg]?.limitMin)
                    },
                    unlocks = s.unlocks, opens = s.totalOpens, firstUse = s.firstUse, hourly = s.hourly,
                    weekAvgMs = UsageHistory.weekAverage(ctx, sel),
                    tasksDone = Tasks.doneOn(ctx, sel).map { it.title },
                )
            }
            Triple(day, UsageHistory.totals(ctx, sel, 7, todayStats?.totalMs), UsageHistory.oldestDay(ctx))
        }
        stDay = loaded.first; stWeek = loaded.second; savedSince = loaded.third; stLoading = false
    }

    // ---- weekly review ----
    var week by remember { mutableStateOf<WeekReview?>(null) }
    val labels = remember(inWeek) { if (inWeek) UsageHistory.labels(ctx) else emptyMap() }
    LaunchedEffect(weekAsks) { if (weekAsks > 0) inWeek = true }
    LaunchedEffect(inWeek) {
        if (!inWeek) return@LaunchedEffect
        week = withContext(Dispatchers.IO) {
            runCatching { UsageHistory.sync(ctx) }
            WeekReview.build(ctx)
        }
    }

    // ---- backup to / restore from a file the person picks ----
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = Backup.export(ctx)
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            say(if (ok) "Backup saved" else "Couldn't save the backup there. Try another place.")
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                try {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    Backup.restore(ctx, text).summary()
                } catch (e: IllegalArgumentException) {
                    e.message ?: "This file isn't a LimitLock backup."
                } catch (_: Exception) {
                    "Couldn't read that file."
                }
            }
            refreshRules()
            settings = readSettings()
            historyVersion++
            WatchService.startIfNeeded(ctx)
            say(msg)
        }
    }

    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Perms.openNotifications(ctx)
        perms = Perms.check(ctx)
    }
    val onFix: (String) -> Unit = { which ->
        when (which) {
            "usage" -> Perms.openUsage(ctx)
            "guard" -> Perms.openAccessibility(ctx)
            "battery" -> Perms.openBattery(ctx)
            "appinfo" -> ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            "notif" -> if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            else Perms.openNotifications(ctx)
        }
    }

    val screen = when {
        !perms.usage || !setupDone || showSetup -> Screen.Setup
        inWeek -> Screen.Week
        inSettings -> Screen.Settings
        inScreenTime -> Screen.ScreenTime
        picking -> Screen.Picker
        else -> Screen.Home
    }
    BackHandler(enabled = screen == Screen.Picker) { picking = false }
    BackHandler(enabled = screen == Screen.Settings) { inSettings = false }
    BackHandler(enabled = screen == Screen.ScreenTime) { inScreenTime = false }
    BackHandler(enabled = screen == Screen.Week) { inWeek = false }
    BackHandler(enabled = showSetup && perms.usage && setupDone) { showSetup = false }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        Crossfade(targetState = screen, label = "screen") { s ->
            when (s) {
                Screen.Setup -> SetupScreen(perms, aggressiveOem(), onFix) {
                    ui.edit().putBoolean("setupDone", true).apply()
                    setupDone = true
                    showSetup = false
                }
                Screen.ScreenTime -> ScreenTimeScreen(
                    day = stDay?.takeIf { it.dayStart == stSelected }, loading = stLoading, week = stWeek,
                    selected = stSelected, today = Day.start(now), savedSince = savedSince,
                    onDay = { stSelected = it }, onApp = { sheetPkg = it }, onBack = { inScreenTime = false },
                    onWeek = { inWeek = true },
                )
                Screen.Week -> WeekScreen(week, byPkg, labels, onBack = { inWeek = false })
                Screen.Picker -> PickerScreen(apps, usage, rules, onPick = { sheetPkg = it }, onBack = { picking = false })
                Screen.Home -> HomeScreen(
                    rules, pending, usage, byPkg, perms, now,
                    onAdd = { picking = true },
                    onOpen = { sheetPkg = it },
                    onSetup = { showSetup = true },
                    onSettings = { inSettings = true },
                    quietLabel = if (settings.quietOn) "Quiet hours ${fmtClock(settings.quietStart)} to ${fmtClock(settings.quietEnd)}" else null,
                    focusUntil = focusUntil,
                    focusStartedAt = focusStartedAt,
                    onFocusStart = { focusSheet = true },
                    update = release?.let { UpdateUi(it.version, Updater.firstLine(it.notes), downloadProgress) },
                    onUpdate = ::startUpdate,
                    screenTimeMs = if (perms.usage) todayStats?.totalMs else null,
                    unlocksToday = todayStats?.unlocks ?: 0,
                    onScreenTime = { stSelected = Day.start(); inScreenTime = true },
                    tasks = tasks,
                    onTaskAdd = { title ->
                        when (Tasks.add(ctx, title)) {
                            Tasks.AddResult.Full -> say("That's ${Tasks.MAX_OPEN} for today. Finish one first.")
                            else -> {}
                        }
                        tasksChanged()
                    },
                    onTaskToggle = { t -> Tasks.setDone(ctx, t.id, !t.done); tasksChanged() },
                    onTaskOpen = { taskSheet = it },
                    opens = opensToday,
                    onFocusUndo = {
                        if (Focus.undo(ctx)) scope.launch { snack.showSnackbar("Focus mode cancelled") }
                        refreshFocus()
                    },
                )
                Screen.Settings -> SettingsScreen(
                    settings,
                    onQuiet = { on, start, end ->
                        if (!Config.setQuiet(ctx, on, start, end))
                            scope.launch { snack.showSnackbar("Quiet hours are running. Change them after they end.") }
                        settings = readSettings()
                    },
                    onSummary = { Config.setSummary(ctx, it); settings = readSettings() },
                    onPermissions = { inSettings = false; showSetup = true },
                    onBack = { inSettings = false },
                    onUpdates = { Updater.setEnabled(ctx, it); settings = readSettings() },
                    onCheckNow = {
                        scope.launch {
                            settings = settings.copy(updateStatus = "Checking…")
                            when (val c = Updater.checkNow(ctx)) {
                                is Updater.Check.Found -> { release = c.release; say("LimitLock ${c.release.version} is available") }
                                Updater.Check.UpToDate -> say("You have the latest version")
                                is Updater.Check.Failed -> say("Couldn't reach GitHub. Try again later.")
                            }
                            settings = readSettings()
                        }
                    },
                    onSource = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.repoUrl))) } },
                    onAddSchedule = { scheduleEditing = null; scheduleOpen = true },
                    onEditSchedule = { id -> scheduleEditing = Schedules.all(ctx).firstOrNull { it.id == id }; scheduleOpen = true },
                    onToggleSchedule = { id, on ->
                        val s = Schedules.all(ctx).firstOrNull { it.id == id }
                        if (s != null && !Schedules.save(ctx, s.copy(on = on))) say("${s.name} is running. Change it after ${fmtClock(s.end)}.")
                        WatchService.startIfNeeded(ctx)
                        settings = readSettings()
                    },
                    onBackup = { saveBackup.launch(Backup.fileName()) },
                    onRestore = { openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
                    onSites = { on ->
                        Sites.setOn(ctx, on)
                        Guard.instance?.syncEvents()
                        settings = readSettings()
                    },
                    onStrict = { strictAsk = it },
                    onStrictFocus = { on ->
                        if (!Strict.setWithFocus(ctx, on)) say("Strict mode is keeping this focus session. Change it after focus ends.")
                        Guard.instance?.syncEvents()
                        settings = readSettings()
                    },
                    onWeekly = { Config.setWeekly(ctx, it); settings = readSettings() },
                    onHideRecents = { on ->
                        com.limitlock.protect.Protection.setHideRecents(ctx, on)
                        com.limitlock.protect.Protection.applyRecents(ctx)
                        settings = readSettings()
                    },
                    onLockWhenOff = { on -> com.limitlock.protect.Protection.setLockWhenOff(ctx, on); settings = readSettings() },
                    onOverlay = { runCatching { ctx.startActivity(com.limitlock.protect.Protection.overlayRequest(ctx)) } },
                    onWallpaper = { id -> com.limitlock.wallpaper.Scenes.choose(ctx, id); settings = readSettings() },
                    onSetWallpaper = {
                        runCatching { ctx.startActivity(com.limitlock.wallpaper.LimitWallpaper.setIntent(ctx)) }
                            .onFailure { say("This phone doesn't support live wallpapers.") }
                    },
                    onUninstallBlock = {
                        val i = if (com.limitlock.protect.Protection.isAdmin(ctx)) Intent(Settings.ACTION_SECURITY_SETTINGS)
                                else com.limitlock.protect.Protection.adminRequest(ctx)
                        runCatching { ctx.startActivity(i) }
                    },
                )
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) { data ->
            Snackbar(data, containerColor = p.ink, contentColor = p.bg, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
        }
    }

    strictAsk?.let { choice ->
        val end = Strict.choiceEnd(choice)
        val endText = if (choice == 2) "midnight" else fmtClock(Config.minuteOfDay(end))
        AlertDialog(
            onDismissRequest = { strictAsk = null },
            containerColor = p.surface,
            title = { Text("Strict mode until $endText?", color = p.ink) },
            text = {
                Text(
                    "Until then, Settings pages that show LimitLock (App info, Accessibility, uninstall) close as soon as they open. " +
                        "You can't end it early.",
                    color = p.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    strictAsk = null
                    if (Strict.startUntil(ctx, end)) say("Strict mode on until $endText")
                    else say("Strict mode already runs past $endText")
                    Guard.instance?.syncEvents()
                    settings = readSettings()
                }) { Text("Turn on", color = p.ink) }
            },
            dismissButton = { TextButton(onClick = { strictAsk = null }) { Text("Cancel", color = p.muted) } },
        )
    }

    if (focusSheet) {
        val focusState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val stillWorks = remember { Focus.allowedLabels(ctx) }
        ModalBottomSheet(
            onDismissRequest = { focusSheet = false },
            sheetState = focusState,
            containerColor = p.surface,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = p.line) },
        ) {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                FocusSheetContent(
                    stillWorks = stillWorks,
                    guardOn = perms.guard,
                    onStart = { m ->
                        Focus.start(ctx, m)
                        refreshFocus()
                        WatchService.startIfNeeded(ctx)
                        scope.launch { focusState.hide() }.invokeOnCompletion {
                            focusSheet = false
                            scope.launch { snack.showSnackbar("Focus on for ${fmtMin(m)}. You have 1 minute to undo.") }
                        }
                    },
                    onEnableGuard = { Perms.openAccessibility(ctx) },
                )
            }
        }
    }

    taskSheet?.let { t ->
        val st = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        fun close(msg: String?) {
            scope.launch { st.hide() }.invokeOnCompletion {
                taskSheet = null
                tasksChanged()
                if (msg != null) say(msg)
            }
        }
        ModalBottomSheet(
            onDismissRequest = { taskSheet = null },
            sheetState = st,
            containerColor = p.surface,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = p.line) },
        ) {
            Column(Modifier.verticalScrollSafe()) {
                TaskSheetContent(
                    task = t, apps = apps, focusOn = focusUntil > System.currentTimeMillis(),
                    onSave = { title, locks, repeat, remindAt ->
                        Tasks.update(ctx, t.id, title, locks, repeat, remindAt)
                        Tasks.get(ctx, t.id)?.let { Reminders.changed(ctx, it) }
                        close("Saved")
                    },
                    onFocus = { m ->
                        if (Focus.start(ctx, m, taskId = t.id, taskTitle = t.title)) {
                            refreshFocus()
                            WatchService.startIfNeeded(ctx)
                            close("Focus on \"${t.title}\" for ${fmtMin(m)}. You have 1 minute to undo.")
                        } else close("Focus is already on")
                    },
                    onToggleDone = { Tasks.setDone(ctx, t.id, !t.done); close(null) },
                    onDelete = { Tasks.remove(ctx, t.id); close("Task deleted") },
                )
            }
        }
    }

    if (scheduleOpen) {
        val st = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val editing = scheduleEditing
        fun close(msg: String?) {
            scope.launch { st.hide() }.invokeOnCompletion {
                scheduleOpen = false
                settings = readSettings()
                if (msg != null) say(msg)
            }
        }
        ModalBottomSheet(
            onDismissRequest = { scheduleOpen = false },
            sheetState = st,
            containerColor = p.surface,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = p.line) },
        ) {
            Column(Modifier.verticalScrollSafe()) {
                ScheduleSheetContent(
                    initial = editing,
                    apps = apps,
                    active = editing != null && editing.on && Schedules.isActive(editing, now),
                    onSave = { s ->
                        if (Schedules.save(ctx, s)) {
                            WatchService.startIfNeeded(ctx)
                            close(if (editing == null) "${s.name} added" else "${s.name} saved")
                        } else close("${s.name} is running. Change it after it ends.")
                    },
                    onRemove = {
                        if (editing != null && Schedules.remove(ctx, editing.id)) close("${editing.name} deleted")
                        else close("This schedule is running. Delete it after it ends.")
                    },
                )
            }
        }
    }

    sheetPkg?.let { pkg ->
        val app = byPkg[pkg] ?: AppInfo(pkg, pkg, null)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val history by produceState<List<Pair<Long, Long>>?>(null, pkg) {
            value = withContext(Dispatchers.Default) {
                if (DayUsage.hasAccess(ctx)) DayUsage.history(ctx, pkg) else null
            }
        }
        fun close(message: String?) {
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                sheetPkg = null
                if (message != null) { picking = false; scope.launch { snack.showSnackbar(message) } }
            }
        }
        fun saved(res: SaveResult, msg: String) {
            refreshRules()
            WatchService.startIfNeeded(ctx)
            close(if (res == SaveResult.FROM_TOMORROW) "Block is locked today. Your change starts tomorrow." else msg)
        }
        ModalBottomSheet(
            onDismissRequest = { sheetPkg = null },
            sheetState = sheetState,
            containerColor = p.surface,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = p.line) },
        ) {
            Column(Modifier.verticalScrollSafe()) {
                AppSheetContent(
                    app = app,
                    usedToday = usage[pkg] ?: 0L,
                    existing = rules[pkg],
                    hasPending = pending.containsKey(pkg),
                    pend = pending[pkg],
                    history = history,
                    opensToday = opensToday[pkg] ?: 0,
                    onSave = { r ->
                        val res = RuleStore.save(ctx, pkg, r)
                        saved(res, "${app.label}: ${fmtMin(r.limitMin)} a day" +
                            (if (r.opens > 0) ", ${r.opens} opens" else "") + ", ${Levels.name(r.level)}")
                    },
                    onRemove = {
                        val res = RuleStore.save(ctx, pkg, null)
                        saved(res, "Limit removed for ${app.label}")
                    },
                )
            }
        }
    }
}

@Composable
private fun Modifier.verticalScrollSafe(): Modifier =
    this.verticalScroll(androidx.compose.foundation.rememberScrollState())
