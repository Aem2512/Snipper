package keeper.aem

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.cardListPositionOf
import io.github.suqi8.coui.kmp.blur.LocalBlurEnabled
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Add
import io.github.suqi8.coui.kmp.icon.extended.Alarm
import io.github.suqi8.coui.kmp.icon.extended.Background
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Copy
import io.github.suqi8.coui.kmp.icon.extended.Cut
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Download
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Help
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.HorizontalSplit
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Link
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Photos
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Remove
import io.github.suqi8.coui.kmp.icon.extended.Scan
import io.github.suqi8.coui.kmp.icon.extended.Settings as SettingsIcon
import io.github.suqi8.coui.kmp.icon.extended.Sidebar
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.icon.extended.Timer
import io.github.suqi8.coui.kmp.icon.extended.Update
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.icon.extended.Import
import io.github.suqi8.coui.kmp.icon.extended.UploadCloud
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Show
import io.github.suqi8.coui.kmp.icon.extended.Reset
import io.github.suqi8.coui.kmp.icon.extended.Share
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.preference.ArrowPreference as CouiArrowPreference
import io.github.suqi8.coui.kmp.preference.RadioButtonPreference
import io.github.suqi8.coui.kmp.preference.SliderPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.tianli0.coui17.patterns.COUI17Theme
import io.github.tianli0.coui17.patterns.GroupCard
import io.github.tianli0.coui17.patterns.Page
import io.github.tianli0.coui17.patterns.PageDefaults
import io.github.tianli0.coui17.patterns.SectionHeader
import io.github.tianli0.coui17.patterns.pageContainerColor
import io.github.tianli0.coui17.patterns.pageFlingBehavior
import io.github.tianli0.coui17.patterns.pageListPadding
import io.github.tianli0.coui17.patterns.pageScroll
import io.github.tianli0.coui17.patterns.rememberPageListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Settings, built from ColorOS 17 components (COUI17), like Ambient. */
class MainActivity : ComponentActivity() {
    private val resumed = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Updater.schedule(this, false)
        val start = intent?.getStringExtra("page")
        setContent { SettingsApp(resumed.intValue, start) }
    }

    override fun onResume() {
        super.onResume()
        resumed.intValue++
    }
}

private enum class Screen { Guide, Main, Shortcut, Edge, Delay, Style, Buttons, SaveFx, History, Live, Icons, Updates, Advanced, Versions }

@Composable
private fun SettingsApp(tick: Int, start: String?) {
    val ctx = LocalContext.current
    var screen by rememberSaveable {
        mutableStateOf(
            when {
                start == "updates" -> Screen.Updates
                !Prefs.on(ctx, Prefs.GUIDE_DONE) -> Screen.Guide
                else -> Screen.Main
            }
        )
    }
    // Where the Shortcut Guide goes back to (it opens from Main and from the Setup Guide).
    var shortcutFrom by rememberSaveable { mutableStateOf(Screen.Main) }
    val finishGuide = {
        Prefs.set(ctx, Prefs.GUIDE_DONE, true)
        screen = Screen.Main
    }
    val back = {
        screen = when (screen) {
            Screen.Guide -> { Prefs.set(ctx, Prefs.GUIDE_DONE, true); Screen.Main }
            Screen.Shortcut -> shortcutFrom
            Screen.Versions -> Screen.Advanced
            else -> Screen.Main
        }
    }
    // the phone's own accent colour (Material You / ColorOS theme colour) for switches, sliders, links
    val accent = remember(tick) {
        try {
            io.github.tianli0.coui17.patterns.Accent(
                Color(ctx.getColor(android.R.color.system_accent1_600)),
                Color(ctx.getColor(android.R.color.system_accent1_300)),
            )
        } catch (_: Throwable) {
            io.github.tianli0.coui17.patterns.Accent.Blue
        }
    }
    COUI17Theme(accent = accent, platformMaterials = true) {
        BackHandler(enabled = screen != Screen.Main) { back() }
        Box(Modifier.fillMaxSize().background(pageContainerColor())) {
            CompositionLocalProvider(LocalBlurEnabled provides true) {
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        val push = targetState.ordinal > initialState.ordinal
                        val o = spring<IntOffset>(dampingRatio = 1f, stiffness = 380f)
                        (slideInHorizontally(o) { if (push) it / 4 else -it / 4 } + fadeIn()) togetherWith
                            (slideOutHorizontally(o) { if (push) -it / 4 else it / 4 } + fadeOut())
                    },
                    label = "page",
                ) { s ->
                    when (s) {
                        Screen.Guide -> GuidePage(tick, finishGuide) { shortcutFrom = Screen.Guide; screen = Screen.Shortcut }
                        Screen.Main -> MainPage(tick) { shortcutFrom = Screen.Main; screen = it }
                        Screen.Shortcut -> ShortcutPage(back)
                        Screen.Edge -> EdgePage(back)
                        Screen.Advanced -> AdvancedPage(back, { screen = Screen.Versions }, { screen = Screen.Guide }) { screen = Screen.Guide }
                        Screen.Versions -> VersionsPage(back)
                        Screen.Delay -> DelayPage(back)
                        Screen.Style -> StylePage(back)
                        Screen.Buttons -> ButtonsPage(back)
                        Screen.Icons -> IconsPage(back)
                        Screen.History -> HistoryPage(back)
                        Screen.Live -> LivePage(back, tick) { screen = Screen.Edge }
                        Screen.SaveFx -> SaveFxPage(back)
                        Screen.Updates -> UpdatesPage(back, tick)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- shared rows

@Composable
private fun PageList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        state = rememberPageListState(),
        modifier = Modifier.fillMaxWidth().pageScroll(),
        contentPadding = pageListPadding(),
        flingBehavior = pageFlingBehavior(),
        content = content,
    )
}

/** A switch bound to a saved setting. */
@Composable
private fun PrefSwitch(
    title: String, key: String, pos: CardListPosition, summary: String? = null,
    icon: (@Composable () -> Unit)? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    var v by remember(key) { mutableStateOf(Prefs.on(ctx, key)) }
    SwitchPreference(
        checked = v,
        onCheckedChange = { v = it; Prefs.set(ctx, key, it); onChange(it) },
        title = title,
        summary = summary,
        startAction = icon,
        cardListPosition = pos,
        enabled = enabled,
    )
}

/** The leading glyph of a settings row: a white icon on a coloured ColorOS squircle. */
@Composable
private fun IconTile(icon: ImageVector, color: Color) {
    Box(Modifier.size(30.dp).background(color, SquircleShape(8.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

private fun tile(icon: ImageVector, color: Long): @Composable () -> Unit = { IconTile(icon, Color(color)) }

/**
 * A settings row. Rows that do something get COUI's arrow; rows that only show a value
 * (Installed, Latest...) or can't be used right now get no arrow.
 */
@Composable
private fun ArrowPreference(
    title: String,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    cardListPosition: CardListPosition = CardListPosition.None,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    statusText: String? = null,
) {
    if (onClick != null && enabled) {
        CouiArrowPreference(
            title = title, summary = summary, startAction = startAction,
            cardListPosition = cardListPosition, onClick = onClick, statusText = statusText,
        )
        return
    }
    BasicComponent(
        title = title, summary = summary, startAction = startAction,
        cardListPosition = cardListPosition, enabled = enabled,
        endActions = if (statusText == null) null else ({
            Text(
                text = statusText,
                modifier = Modifier.padding(start = 24.dp, end = 4.dp).widthIn(max = 162.dp).align(Alignment.CenterVertically),
                style = COUITheme.textStyles.body2,
                color = COUITheme.colorScheme.onSurfaceSecondary,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }),
    )
}

/** A confirmation window. */
@Composable
private fun Confirm(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(pageContainerColor(), RoundedCornerShape(28.dp))
                .padding(top = 22.dp, bottom = 6.dp),
        ) {
            Text(text = title, fontSize = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 24.dp))
            Text(text = text, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp))
            GroupCard(bottom = 10.dp) {
                ArrowPreference(title = action, cardListPosition = cardListPositionOf(0, 2), onClick = { onConfirm(); onDismiss() })
                ArrowPreference(title = "Cancel", cardListPosition = cardListPositionOf(1, 2), onClick = onDismiss)
            }
        }
    }
}

/** A block of explanation text inside a card. */
@Composable
private fun Note(text: String) {
    GroupCard { Text(text = text, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
}

/** A light tick for each slider step. */
/**
 * One light tick per slider step. It drives the vibration motor directly: a crisp composed tick on
 * phones with good haptics, then the standard tick, then a very short pulse on simple motors. View
 * haptics are not used: phone makers often switch them off or map them to nothing.
 */
private fun tick(ctx: Context) {
    try {
        val vib = ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator ?: return
        if (!vib.hasVibrator()) return
        val e = when {
            vib.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK) ->
                android.os.VibrationEffect.startComposition().addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 1f).compose()
            vib.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_TICK) ->
                android.os.VibrationEffect.startComposition().addPrimitive(android.os.VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f).compose()
            vib.areAllEffectsSupported(android.os.VibrationEffect.EFFECT_TICK) == android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES ->
                android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK)
            vib.hasAmplitudeControl() -> android.os.VibrationEffect.createOneShot(6, 80)
            else -> android.os.VibrationEffect.createOneShot(8, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            vib.vibrate(e, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_TOUCH))
        } else {
            vib.vibrate(e, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    } catch (_: Throwable) {
    }
}

/**
 * Asks for notifications. Android shows its question only until it was refused; after that (or if
 * [asked] before) the phone's own page for Snipper opens instead.
 */
private fun askNotifications(ctx: Context, asked: Boolean) {
    val a = ctx as? ComponentActivity
    if (Build.VERSION.SDK_INT >= 33 && a != null && !asked) {
        a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3)
    } else {
        open(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
}

private fun open(ctx: Context, i: Intent) {
    try {
        ctx.startActivity(i)
    } catch (_: Exception) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        } catch (_: Exception) {
        }
    }
}

/** Snipper's own accessibility page (where its shortcut switch is), or the accessibility list. */
private fun openShortcutSettings(ctx: Context) {
    val comp = ComponentName(ctx, KeeperService::class.java).flattenToString()
    try {
        ctx.startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, comp))
    } catch (_: Exception) {
        open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
}

private fun openPhoneManager(ctx: Context) {
    for (pkg in listOf("com.coloros.phonemanager", "com.oplus.phonemanager", "com.oppo.safe")) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: continue
        try {
            ctx.startActivity(i)
            return
        } catch (_: Exception) {
        }
    }
    open(ctx, Intent(Settings.ACTION_SETTINGS))
}

private fun a11yOn(ctx: Context): Boolean {
    if (KeeperService.instance != null) return true
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
    val me = ComponentName(ctx, KeeperService::class.java)
    return enabled.split(':').any { it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true) }
}

/** Android is not restricting Snipper in the background (battery optimization off). */
private fun batteryFree(ctx: Context): Boolean = try {
    ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
} catch (_: Exception) {
    false
}

/** Android's own "Let app always run in background?" question, or the battery list if that fails. */
@android.annotation.SuppressLint("BatteryLife")
private fun askBattery(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
    } catch (_: Exception) {
        open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

/** Background settings per phone family: (family, steps). */
private val BRAND_STEPS = listOf(
    "ColorOS, OxygenOS, realme UI" to
        "• App Info › Battery usage: turn on Allow background activity and Allow auto launch.\n" +
        "• Phone Manager may flag Snipper because it uses Accessibility: trust or allow it.\n" +
        "• Recent apps: pull Snipper's card down (or tap ⋮) and Lock it.",
    "Samsung One UI" to
        "• App Info › Battery: Unrestricted.\n" +
        "• Settings › Battery › Background usage limits: add Snipper to Never sleeping apps, and make sure it is not in Sleeping or Deep sleeping apps.\n" +
        "• Recent apps: tap Snipper's icon › Keep open.",
    "Pixel and stock Android (Motorola, Nothing...)" to
        "• App Info › App battery usage: Unrestricted (Allow background usage on).\n" +
        "• Nothing else is needed.",
    "Xiaomi HyperOS, MIUI, POCO" to
        "• App Info › Battery saver: No restrictions.\n" +
        "• App Info › Autostart: on.\n" +
        "• Recent apps: long-press Snipper's card and tap the lock.",
    "vivo OriginOS, Funtouch, iQOO" to
        "• Settings › Battery › Background power consumption management › Snipper: Allow.\n" +
        "• i Manager › App manager › Auto-start manager: Snipper on.\n" +
        "• Recent apps: pull Snipper's card down to lock it.",
    "HONOR, Huawei" to
        "• Settings › Battery › App launch › Snipper: switch to Manage manually and turn on Auto-launch, Secondary launch and Run in background.\n" +
        "• Recent apps: pull Snipper's card down to lock it.",
)

/** Which entry of [BRAND_STEPS] fits this phone. */
private fun myBrand(): Int {
    val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
    return when {
        listOf("oppo", "oneplus", "realme").any { it in m } -> 0
        "samsung" in m -> 1
        listOf("xiaomi", "redmi", "poco").any { it in m } -> 3
        listOf("vivo", "iqoo").any { it in m } -> 4
        listOf("honor", "huawei").any { it in m } -> 5
        else -> 2
    }
}

private fun delayName(ms: Int) = when (ms) {
    0 -> "No Delay"
    1000 -> "1 second"
    else -> "$ms ms"
}

private fun styleName(s: Int) = when (s) {
    Prefs.STYLE_THIN -> "Thin White Border"
    Prefs.STYLE_BRACKETS -> "Corner Brackets"
    else -> "Border with Handles"
}

// ---------------------------------------------------------------- main

@Composable
private fun MainPage(tick: Int, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val pkgUri = Uri.parse("package:" + ctx.packageName)
    val a11y = remember(tick) { a11yOn(ctx) }
    val battery = remember(tick) { batteryFree(ctx) }
    val historyCount = remember(tick) { History.list(ctx).size }
    val delay = remember(tick) { Prefs.delay(ctx) }
    val style = remember(tick) { Prefs.style(ctx) }
    var snap by remember { mutableIntStateOf(Prefs.snap(ctx)) }
    var qrOn by remember { mutableStateOf(Prefs.on(ctx, Prefs.QR)) }
    var listed by remember { mutableStateOf(SnipActivity.listed(ctx)) }
    var closed by remember { mutableIntStateOf(0) }
    val pinsNow = remember(tick, closed) {
        val svc = KeeperService.instance
        if (svc != null && svc.enabled()) svc.pins.size else PinStore(ctx).loadStates().size
    }

    Page(title = "Snipper", immersive = true) {
        StretchList {
            if (!a11y) item { Warning { openShortcutSettings(ctx) } }
            if (!a11y || !battery) {
                item { SectionHeader("Setup") }
                item {
                    GroupCard {
                        val n = 4
                        ArrowPreference(
                            title = "Accessibility",
                            summary = "Lets Snipper take the screenshot and keep snips on top of everything. It reads nothing on your screen.",
                            startAction = tile(COUIIcons.SettingsIcon, 0xFF8E8E93),
                            statusText = if (a11y) "On" else "Set up",
                            cardListPosition = cardListPositionOf(0, n),
                            onClick = if (a11y) null else ({ open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }),
                        )
                        ArrowPreference(
                            title = "Allow Restricted Settings",
                            summary = "Switch greyed out? Android blocks it for apps not from the Play Store. In App Info, tap ⋮ (top right), then Allow restricted settings.",
                            startAction = tile(COUIIcons.Help, 0xFFFF9500),
                            cardListPosition = cardListPositionOf(1, n),
                            onClick = { open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) },
                        )
                        ArrowPreference(
                            title = "Battery: Unrestricted",
                            summary = "So Android does not stop Snipper in the background.",
                            startAction = tile(COUIIcons.Timer, 0xFF34C759),
                            statusText = if (battery) "On" else "Allow",
                            cardListPosition = cardListPositionOf(2, n),
                            onClick = if (battery) null else ({ askBattery(ctx) }),
                        )
                        ArrowPreference(
                            title = "Run the Setup Guide",
                            summary = "Step by step, with the settings for your phone",
                            startAction = tile(COUIIcons.Ok, 0xFF34C759),
                            cardListPosition = cardListPositionOf(3, n),
                            onClick = { Prefs.set(ctx, Prefs.GUIDE_DONE, false); go(Screen.Guide) },
                        )
                    }
                }
            }

            item {
                GroupCard {
                    PrefSwitch(
                        "Enabled", Prefs.ENABLED, cardListPositionOf(0, 1),
                        icon = tile(COUIIcons.Ok, 0xFF34C759),
                    ) { closed++ }
                }
            }
            item { SectionHeader("Start a Snip") }
            item {
                GroupCard {
                    val tileRow = Build.VERSION.SDK_INT >= 33
                    val n = if (tileRow) 4 else 3
                    var i = 0
                    ArrowPreference(
                        title = "Shortcut Guide",
                        startAction = tile(COUIIcons.Help, 0xFF0A84FF),
                        cardListPosition = cardListPositionOf(i++, n),
                        onClick = { go(Screen.Shortcut) },
                    )
                    if (tileRow) {
                        ArrowPreference(
                            title = "Add Quick Settings Tile",
                            startAction = tile(COUIIcons.Add, 0xFF34C759),
                            cardListPosition = cardListPositionOf(i++, n),
                            onClick = { addTile(ctx) },
                        )
                    }
                    SwitchPreference(
                        checked = listed,
                        onCheckedChange = { listed = it; SnipActivity.listed(ctx, it) },
                        title = "Snip in App List",
                        summary = "Adds a Snip app, so the side key, Quick Tap or automation apps can start a snip.",
                        startAction = tile(COUIIcons.Home, 0xFF5856D6),
                        cardListPosition = cardListPositionOf(i++, n),
                    )
                    val edgeState = remember(tick) {
                        when {
                            !Prefs.on(ctx, Prefs.EDGE) -> "Off"
                            Prefs.on(ctx, Prefs.EDGE_LEFT) -> "Left"
                            else -> "Right"
                        }
                    }
                    ArrowPreference(
                        title = "Edge Handle",
                        summary = "A thin tab on the screen edge. Tap to snip, hold for recent snips, drag to move it.",
                        startAction = tile(COUIIcons.Sidebar, 0xFFFF9500),
                        statusText = edgeState,
                        cardListPosition = cardListPositionOf(i, n),
                        onClick = { go(Screen.Edge) },
                    )
                }
            }

            item { SectionHeader("Snipping") }
            item {
                GroupCard {
                    val n = 4
                    ArrowPreference(
                        title = "Screenshot Delay",
                        startAction = tile(COUIIcons.Timer, 0xFFFF9500),
                        statusText = delayName(delay),
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = { go(Screen.Delay) },
                    )
                    PrefSwitch("Copy to Clipboard", Prefs.COPY, cardListPositionOf(1, n),
                        summary = "Every new snip is also copied as an image.", icon = tile(COUIIcons.Copy, 0xFF30B0C7))
                    PrefSwitch("Keep Old Snips", Prefs.KEEP_OLD, cardListPositionOf(2, n),
                        summary = "Off: a new snip replaces the ones on screen.", icon = tile(COUIIcons.Layers, 0xFFFF375F))
                    PrefSwitch("Keep Previous Crop Area", Prefs.KEEP_AREA, cardListPositionOf(3, n),
                        summary = "The crop screen opens with your last area selected.", icon = tile(COUIIcons.Cut, 0xFF5E5CE6))
                }
            }

            item { SectionHeader("Selection") }
            item {
                GroupCard {
                    val n = 3
                    ArrowPreference(
                        title = "Selection Style",
                        startAction = tile(COUIIcons.Theme, 0xFFAF52DE),
                        statusText = styleName(style),
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = { go(Screen.Style) },
                    )
                    PrefSwitch("Cropping Guidelines", Prefs.GRID, cardListPositionOf(1, n),
                        summary = "Camera-style grid of 9 that follows the area.", icon = tile(COUIIcons.GridView, 0xFF64748B))
                    SliderPreference(
                        value = snap.toFloat(),
                        onValueChange = {
                            val nv = (it / 4f).roundToInt() * 4
                            if (nv != snap) tick(ctx)
                            snap = nv
                            Prefs.snap(ctx, snap)
                        },
                        title = "Snap to Edges",
                        startAction = tile(COUIIcons.HorizontalSplit, 0xFF0A84FF),
                        valueText = if (snap == 0) "Off" else "$snap dp",
                        valueRange = 0f..Prefs.SNAP_MAX.toFloat(),
                        steps = Prefs.SNAP_MAX / 4 - 1,
                        cardListPosition = cardListPositionOf(2, n),
                    )
                }
            }

            item { SectionHeader("Snips") }
            item {
                GroupCard {
                    val n = 5
                    val shown = remember(tick) { Prefs.BUTTONS.count { Prefs.on(ctx, it) } }
                    ArrowPreference(
                        title = "Menu Buttons",
                        summary = "Choose the drag targets and long-press menu buttons",
                        startAction = tile(COUIIcons.More, 0xFF0A84FF),
                        statusText = "$shown of ${Prefs.BUTTONS.size}",
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = { go(Screen.Buttons) },
                    )
                    ArrowPreference(
                        title = "Save and Delete Animations",
                        startAction = tile(COUIIcons.Download, 0xFF34C759),
                        statusText = remember(tick) { SAVE_FX.first { it.first == Prefs.saveFx(ctx) }.second },
                        cardListPosition = cardListPositionOf(1, n),
                        onClick = { go(Screen.SaveFx) },
                    )
                    PrefSwitch("Rounded Snip Corners", Prefs.ROUND, cardListPositionOf(2, n), icon = tile(COUIIcons.Favorites, 0xFFFF6B3D))
                    PrefSwitch("Shadow", Prefs.SHADOW, cardListPositionOf(3, n),
                        summary = "A soft shadow so snips stand out from the real screen.", icon = tile(COUIIcons.Background, 0xFF8E5CF7))
                    PrefSwitch("Enable Animations", Prefs.ANIM, cardListPositionOf(4, n), icon = tile(COUIIcons.Play, 0xFF34C759))
                }
            }

            item { SectionHeader("QR Codes") }
            item {
                GroupCard {
                    val n = 3
                    PrefSwitch("Read QR Codes", Prefs.QR, cardListPositionOf(0, n),
                        summary = "Each snip is checked for a QR code, on the phone. Drag the snip onto the link button to open or copy it.",
                        icon = tile(COUIIcons.Scan, 0xFF0A84FF)) { qrOn = it }
                    PrefSwitch("Open Links Automatically", Prefs.QR_OPEN, cardListPositionOf(1, n),
                        summary = "A QR link opens in your default browser right away.",
                        icon = tile(COUIIcons.Link, 0xFF30D158), enabled = qrOn)
                    PrefSwitch("Remove Snip After Reading", Prefs.QR_REMOVE, cardListPositionOf(2, n),
                        summary = "The snip goes away once its QR code is read. If the code is not opened, its text is copied.",
                        icon = tile(COUIIcons.Remove, 0xFFFF3B30), enabled = qrOn)
                }
            }

            item {
                GroupCard {
                    ArrowPreference(
                        title = "History",
                        startAction = tile(COUIIcons.Recent, 0xFFFF9F0A),
                        statusText = if (Prefs.on(ctx, Prefs.HISTORY)) "$historyCount" else "Off",
                        cardListPosition = cardListPositionOf(0, 3),
                        onClick = { go(Screen.History) },
                    )
                    val live = remember(tick) {
                        when {
                            !Prefs.on(ctx, Prefs.LIVE) || !Prefs.on(ctx, Prefs.HISTORY) -> "Off"
                            !LiveHistory.canNotify(ctx) || LiveHistory.promotionOff(ctx) -> "Allow"
                            else -> "On"
                        }
                    }
                    ArrowPreference(
                        title = "Live Activity",
                        summary = "Your recent snips in the status bar",
                        startAction = tile(COUIIcons.Notes, 0xFF30B0C7),
                        statusText = live,
                        cardListPosition = cardListPositionOf(1, 3),
                        onClick = { go(Screen.Live) },
                    )
                    ArrowPreference(
                        title = "Close All Snips",
                        startAction = tile(COUIIcons.Close, 0xFF8E8E93),
                        statusText = if (pinsNow > 0) "$pinsNow" else "None",
                        enabled = pinsNow > 0,
                        cardListPosition = cardListPositionOf(2, 3),
                        onClick = {
                            val svc = KeeperService.instance
                            if (svc != null && svc.enabled()) svc.closeAll() else PinStore(ctx).clear()
                            closed++
                        },
                    )
                }
            }
            item {
                GroupCard {
                    ArrowPreference(
                        title = "App Icon",
                        startAction = tile(COUIIcons.Theme, 0xFF30B0C7),
                        statusText = remember { iconName(Prefs.icon(ctx)) },
                        cardListPosition = cardListPositionOf(0, 1),
                        onClick = { go(Screen.Icons) },
                    )
                }
            }
            item {
                GroupCard {
                    val updateReady = remember(tick) { Updater.available(ctx) }
                    ArrowPreference(
                        title = "Updates",
                        startAction = tile(COUIIcons.Update, 0xFF34C759),
                        statusText = if (updateReady) "Update available" else null,
                        cardListPosition = cardListPositionOf(0, 2),
                        onClick = { go(Screen.Updates) },
                    )
                    ArrowPreference(
                        title = "Advanced",
                        startAction = tile(COUIIcons.SettingsIcon, 0xFF8E8E93),
                        summary = "Back up, import and reset settings",
                        cardListPosition = cardListPositionOf(1, 2),
                        onClick = { go(Screen.Advanced) },
                    )
                }
            }
            item { Credits() }
        }
    }
}

private fun addTile(ctx: Context, recent: Boolean = false) {
    if (Build.VERSION.SDK_INT < 33) return
    try {
        ctx.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(ctx, if (recent) HistoryTile::class.java else CaptureTile::class.java),
            ctx.getString(if (recent) R.string.recent_label else R.string.tile_label),
            android.graphics.drawable.Icon.createWithResource(ctx, if (recent) R.drawable.ic_history else R.drawable.ic_pin),
            ctx.mainExecutor,
        ) { }
    } catch (_: Exception) {
    }
}

/** A red notice at the top while Snipper's accessibility service is off. */
@Composable
private fun Warning(onFix: () -> Unit) {
    val red = Color(0xFFE5483B)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PageDefaults.CardGutter)
            .padding(bottom = PageDefaults.GroupSpacing)
            .background(red.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .clickable { onFix() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(start = 14.dp).size(width = 4.dp, height = 44.dp).background(red, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 14.dp)) {
            Text(text = "Snipper can't snip right now", color = red, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(text = "Its accessibility service is off. Phone Manager may have switched it off. Tap to fix.", fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------- hero

/**
 * The main page's list, led by a wide card with Snipper's pin. Pulling down past the top stretches
 * the card (with resistance) and the pin grows; letting go springs it back, like ColorOS.
 */
@Composable
private fun StretchList(content: LazyListScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val conn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f && pull.value > 0f) {
                    val c = maxOf(available.y, -pull.value)
                    scope.launch { pull.snapTo(pull.value + c) }
                    return Offset(0f, c)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && source == NestedScrollSource.UserInput) {
                    val resist = 0.55f / (1f + pull.value / 380f)   // the further you pull, the harder it gets
                    scope.launch { pull.snapTo(pull.value + available.y * resist) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull.value > 0f) {
                    pull.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 260f))
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    LazyColumn(
        state = rememberPageListState(),
        modifier = Modifier.fillMaxWidth().pageScroll().nestedScroll(conn),
        contentPadding = pageListPadding(),
        flingBehavior = pageFlingBehavior(),
    ) {
        item { Hero(pull.value) }
        content()
    }
}

/** A minimal landscape card with Snipper's pin and a soft accent glow. */
@Composable
private fun Hero(pull: Float) {
    val ctx = LocalContext.current
    // The glow is the icon's own colour.
    val glow = remember { if (Prefs.icon(ctx) == "peel") Color(0xFF36D6C2) else Color(0xFF26AAD4) }
    val extra = with(LocalDensity.current) { pull.toDp() }
    val shape = RoundedCornerShape(28.dp)
    val breath by rememberInfiniteTransition(label = "hero").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PageDefaults.CardGutter)
            .padding(bottom = PageDefaults.GroupSpacing)
            .height(190.dp + extra)
            .clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(0xFF050507))
            drawRect(
                Brush.radialGradient(
                    listOf(glow.copy(alpha = 0.36f + 0.06f * breath), glow.copy(alpha = 0.10f), Color.Transparent),
                    center = center, radius = size.width * 0.58f,
                ),
            )
        }
        val z = 1f + pull / 650f   // the pin grows as you pull
        val k = remember { Prefs.icon(ctx) }
        if (k == "peel") {
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.ic_launcher_fg),
                contentDescription = null,
                modifier = Modifier.requiredSize(300.dp * z * (1f + 0.02f * breath)),
            )
        } else {
            // Just the artwork, without the icon's dark tile.
            androidx.compose.foundation.Image(
                painter = painterResource(if (k == "fog") R.drawable.hero_fog else R.drawable.hero_frost),
                contentDescription = null,
                modifier = Modifier.requiredSize(200.dp * z * (1f + 0.02f * breath)),
            )
        }
    }
}

// ---------------------------------------------------------------- app icon

/** The launcher icons you can pick: Settings › App Icon. Each is an activity alias in the manifest. */
private val ICONS = listOf("fog", "frost", "peel")

private fun iconName(k: String) = when (k) {
    "fog" -> "Fog"
    "peel" -> "Peel"
    else -> "Frost"
}

/** An icon as the launcher shows it: its two layers, cut to a squircle (the layers are 108 dp, the launcher shows 72). */
@Composable
private fun IconTilePreview(k: String, side: Dp) {
    val bg = if (k == "peel") R.drawable.ic_launcher_bg else R.drawable.ic_dark_bg
    val fg = when (k) {
        "fog" -> R.mipmap.ic_t_fog_fg
        "peel" -> R.drawable.ic_launcher_fg
        else -> R.mipmap.ic_t_frost_fg
    }
    Box(Modifier.size(side).clip(SquircleShape(side * 0.28f)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(painterResource(bg), contentDescription = null, modifier = Modifier.requiredSize(side * 1.5f))
        androidx.compose.foundation.Image(painterResource(fg), contentDescription = null, modifier = Modifier.requiredSize(side * 1.5f))
    }
}

private fun setIcon(ctx: Context, k: String) {
    val pm = ctx.packageManager
    fun comp(x: String) = ComponentName(ctx.packageName, "keeper.aem.Icon" + x.replaceFirstChar { it.uppercase() })
    // Turn the new one on first, so there is never a moment with no launcher icon.
    pm.setComponentEnabledSetting(comp(k), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
    for (x in ICONS) {
        if (x != k) pm.setComponentEnabledSetting(comp(x), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
    }
    Prefs.icon(ctx, k)
}

@Composable
private fun IconsPage(back: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableStateOf(Prefs.icon(ctx)) }
    Page(title = "App Icon", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    ICONS.forEachIndexed { i, k ->
                        RadioButtonPreference(
                            title = iconName(k),
                            selected = cur == k,
                            onClick = {
                                if (cur != k) {
                                    cur = k
                                    setIcon(ctx, k)
                                }
                            },
                            startAction = { IconTilePreview(k, 44.dp) },
                            cardListPosition = cardListPositionOf(i, ICONS.size),
                        )
                    }
                }
            }
            item { Note("ColorOS may take Snipper off your home screen when the icon changes. Add it again from the app drawer.") }
        }
    }
}

// ---------------------------------------------------------------- setup guide

@Composable
private fun GuidePage(tick: Int, done: () -> Unit, shortcuts: () -> Unit) {
    val ctx = LocalContext.current
    val pkgUri = Uri.parse("package:" + ctx.packageName)
    val a11y = remember(tick) { a11yOn(ctx) }
    val battery = remember(tick) { batteryFree(ctx) }
    val brand = remember { myBrand() }
    val appInfo = { open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) }
    fun st(ok: Boolean) = if (ok) "On" else "Set up"
    Page(title = "Set Up Snipper", immersive = true) {
        PageList {
            item { SectionHeader("1  Permissions") }
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Allow Restricted Settings",
                        summary = "Android blocks the next step for apps not from the Play Store. In App Info, tap ⋮ (top right), then Allow restricted settings.",
                        startAction = tile(COUIIcons.Help, 0xFFFF9500),
                        cardListPosition = cardListPositionOf(0, 2),
                        onClick = appInfo,
                    )
                    ArrowPreference(
                        title = "Accessibility",
                        summary = "Lets Snipper take the screenshot when you start a snip and keep snips on top of everything. It reads nothing on your screen.",
                        startAction = tile(COUIIcons.SettingsIcon, 0xFF0A84FF),
                        statusText = st(a11y),
                        cardListPosition = cardListPositionOf(1, 2),
                        onClick = { open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    )
                }
            }
            item { SectionHeader("2  Keep Snipper running") }
            item {
                GroupCard {
                    val n = if (brand == 0) 3 else 2
                    ArrowPreference(
                        title = "Battery: Unrestricted",
                        summary = "Android asks whether Snipper may always run in the background. Allow it, so snips stay and shortcuts answer at once.",
                        startAction = tile(COUIIcons.Timer, 0xFF34C759),
                        statusText = if (battery) "On" else "Allow",
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = { askBattery(ctx) },
                    )
                    ArrowPreference(
                        title = "App Info",
                        summary = "For the steps below.",
                        startAction = tile(COUIIcons.SettingsIcon, 0xFF8E8E93),
                        cardListPosition = cardListPositionOf(1, n),
                        onClick = appInfo,
                    )
                    if (brand == 0) {
                        ArrowPreference(
                            title = "Phone Manager",
                            summary = "If it warns about Snipper or switches it off, trust or allow it, then turn Snipper back on in Accessibility.",
                            startAction = tile(COUIIcons.Ok, 0xFF34C759),
                            cardListPosition = cardListPositionOf(2, n),
                            onClick = { openPhoneManager(ctx) },
                        )
                    }
                }
            }
            item { SectionHeader("On your phone: ${BRAND_STEPS[brand].first}") }
            item { Note(BRAND_STEPS[brand].second) }
            item { SectionHeader("3  Start a snip") }
            item {
                GroupCard {
                    val tileRow = Build.VERSION.SDK_INT >= 33
                    val n = if (tileRow) 2 else 1
                    ArrowPreference(
                        title = "Choose a Shortcut",
                        summary = "2-finger swipe, volume keys, accessibility button, side key, edge handle...",
                        startAction = tile(COUIIcons.Help, 0xFF0A84FF),
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = shortcuts,
                    )
                    if (tileRow) {
                        ArrowPreference(
                            title = "Add Quick Settings Tile",
                            startAction = tile(COUIIcons.Add, 0xFF34C759),
                            cardListPosition = cardListPositionOf(1, n),
                            onClick = { addTile(ctx) },
                        )
                    }
                }
            }
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Done",
                        summary = if (a11y) "Snipper is ready." else "You can come back here from Settings any time.",
                        startAction = tile(COUIIcons.Ok, 0xFF34C759),
                        cardListPosition = cardListPositionOf(0, 1),
                        onClick = done,
                    )
                }
            }
            item { SectionHeader("Other phones") }
            BRAND_STEPS.forEachIndexed { i, (name, steps) ->
                if (i != brand) {
                    item { SectionHeader(name) }
                    item { Note(steps) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- shortcut guide

@Composable
private fun ShortcutPage(back: () -> Unit) {
    val ctx = LocalContext.current
    Page(title = "Shortcut Guide", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Open Snipper's Shortcut Settings",
                        summary = "Turn on the Snipper shortcut and pick how it starts. Every choice starts a snip.",
                        startAction = tile(COUIIcons.SettingsIcon, 0xFF0A84FF),
                        cardListPosition = cardListPositionOf(0, 2),
                        onClick = { openShortcutSettings(ctx) },
                    )
                    if (Build.VERSION.SDK_INT >= 33) {
                        ArrowPreference(
                            title = "Add Quick Settings Tile",
                            startAction = tile(COUIIcons.Add, 0xFF34C759),
                            cardListPosition = cardListPositionOf(1, 2),
                            onClick = { addTile(ctx) },
                        )
                    } else {
                        ArrowPreference(title = "Quick Settings Tile", summary = "Edit your Quick Settings and drag the Snipper tile in.",
                            startAction = tile(COUIIcons.Add, 0xFF34C759), cardListPosition = cardListPositionOf(1, 2))
                    }
                }
            }
            item { SectionHeader("Shortcuts every phone has") }
            item {
                Note(
                    "• Accessibility button: a floating button, or a button in the navigation bar with 3-button navigation.\n" +
                        "• Swipe up with 2 fingers from the bottom (3 fingers when TalkBack is on). Needs gesture navigation.\n" +
                        "• Hold both volume keys for about 3 seconds. Android asks once to confirm the first time.\n" +
                        "• Long-press the Snipper icon and tap Snip, or drag Snip to your home screen."
                )
            }
            item { SectionHeader("ColorOS, OxygenOS, realme UI") }
            item {
                Note(
                    "Settings › Accessibility & convenience › Accessibility › Snipper › Snipper shortcut. " +
                        "Choose the accessibility button, swipe up with 2 fingers, or hold volume keys."
                )
            }
            item { SectionHeader("Samsung One UI") }
            item {
                Note(
                    "Settings › Accessibility › Installed apps › Snipper › Snipper shortcut. " +
                        "Choose the accessibility button, swipe up with 2 fingers, side and volume up keys, or volume up and down keys.\n\n" +
                        "Side key: keep Snip in App List on, then Settings › Advanced features › Side button › Double press › Open app › Snip."
                )
            }
            item { SectionHeader("Pixel and stock Android") }
            item {
                Note(
                    "Settings › Accessibility › Snipper › Snipper shortcut.\n\n" +
                        "Back tap: keep Snip in App List on, then Settings › System › Gestures › Quick Tap › Open app › Snip."
                )
            }
            item { SectionHeader("Xiaomi HyperOS, MIUI") }
            item {
                Note("Settings › Additional settings › Accessibility › Downloaded apps › Snipper › Snipper shortcut.")
            }
            item { SectionHeader("Anything else") }
            item {
                Note(
                    "Any feature that can open an app can start a snip: keep Snip in App List on and pick Snip " +
                        "(Good Lock RegiStar back tap, Tasker, Shortcuts apps...). Menu names change a little between versions."
                )
            }
        }
    }
}

// ---------------------------------------------------------------- edge handle

@Composable
private fun EdgePage(back: () -> Unit) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.on(ctx, Prefs.EDGE)) }
    var leftSide by remember { mutableStateOf(Prefs.on(ctx, Prefs.EDGE_LEFT)) }
    Page(title = "Edge Handle", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    SwitchPreference(
                        checked = on,
                        onCheckedChange = { on = it; Prefs.set(ctx, Prefs.EDGE, it) },
                        title = "Edge Handle",
                        summary = "A thin tab on the screen edge. Tap it to snip, hold it for your recent snips, drag it up or down to move it.",
                        startAction = tile(COUIIcons.Sidebar, 0xFFFF9500),
                        cardListPosition = cardListPositionOf(0, 1),
                    )
                }
            }
            item { SectionHeader("Side") }
            item {
                GroupCard {
                    listOf(true to "Left Edge", false to "Right Edge").forEachIndexed { i, (l, name) ->
                        RadioButtonPreference(
                            title = name,
                            selected = leftSide == l,
                            onClick = { leftSide = l; Prefs.set(ctx, Prefs.EDGE_LEFT, l) },
                            cardListPosition = cardListPositionOf(i, 2),
                            enabled = on,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- advanced

@Composable
private fun AdvancedPage(back: () -> Unit, versions: () -> Unit, guide: () -> Unit, afterReset: () -> Unit) {
    val ctx = LocalContext.current
    var askReset by remember { mutableStateOf(false) }
    var askGuide by remember { mutableStateOf(false) }
    if (askGuide) {
        Confirm(
            "Show the Setup Guide?",
            "Snipper opens the way a new user first sees it. Your settings and snips stay.",
            "Show Setup Guide",
            onConfirm = {
                Prefs.set(ctx, Prefs.GUIDE_DONE, false)
                guide()
            },
        ) { askGuide = false }
    }
    var backupState by remember { mutableStateOf<String?>(null) }
    var importState by remember { mutableStateOf<String?>(null) }
    val exportL = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) backupState = if (Backup.write(ctx, uri)) "Saved" else "Failed" }
    val importL = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) importState = if (Backup.read(ctx, uri)) "Imported" else "Not a Snipper backup" }
    if (askReset) {
        Confirm(
            "Reset App Settings?",
            "Every setting goes back to its default. Snips on screen and History stay.",
            "Reset",
            onConfirm = {
                Prefs.resetAll(ctx)
                SnipActivity.resetListed(ctx)
                afterReset()
            },
        ) { askReset = false }
    }
    Page(title = "Advanced", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Back Up Settings",
                        startAction = tile(COUIIcons.UploadCloud, 0xFF0A84FF),
                        summary = "Save every setting to a file",
                        statusText = backupState,
                        cardListPosition = cardListPositionOf(0, 3),
                        onClick = { exportL.launch("snipper-settings.json") },
                    )
                    ArrowPreference(
                        title = "Import Backup",
                        startAction = tile(COUIIcons.Import, 0xFF0A84FF),
                        statusText = importState,
                        cardListPosition = cardListPositionOf(1, 3),
                        onClick = { importL.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    )
                    ArrowPreference(
                        title = "Reset App Settings",
                        startAction = tile(COUIIcons.Reset, 0xFFFF3B30),
                        summary = "Every setting back to its default",
                        cardListPosition = cardListPositionOf(2, 3),
                        onClick = { askReset = true },
                    )
                }
            }
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Show Setup Guide",
                        startAction = tile(COUIIcons.Help, 0xFF30B0C7),
                        summary = "See Snipper the way a new user does",
                        cardListPosition = cardListPositionOf(0, 2),
                        onClick = { askGuide = true },
                    )
                    ArrowPreference(
                        title = "Version History",
                        startAction = tile(COUIIcons.Notes, 0xFFFF9F0A),
                        summary = "Every Snipper version and what it changed",
                        statusText = remember { Updater.current(ctx) },
                        cardListPosition = cardListPositionOf(1, 2),
                        onClick = versions,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- delay, style

@Composable
private fun DelayPage(back: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableIntStateOf(Prefs.delay(ctx)) }
    Page(title = "Screenshot Delay", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    Prefs.DELAYS.forEachIndexed { i, ms ->
                        RadioButtonPreference(
                            title = delayName(ms),
                            summary = if (i == 0) "Snipper still waits for the Quick Settings panel to close" else null,
                            selected = ms == cur,
                            onClick = { cur = ms; Prefs.delay(ctx, ms) },
                            cardListPosition = cardListPositionOf(i, Prefs.DELAYS.size),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StylePage(back: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableIntStateOf(Prefs.style(ctx)) }
    val rows = listOf(
        Triple(Prefs.STYLE_THIN, styleName(Prefs.STYLE_THIN), "A single thin line around the area"),
        Triple(Prefs.STYLE_HANDLES, styleName(Prefs.STYLE_HANDLES), "A bolder line with round corner handles"),
        Triple(Prefs.STYLE_BRACKETS, styleName(Prefs.STYLE_BRACKETS), "Thick corners and edge bars on a thin frame"),
    )
    Page(title = "Selection Style", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    rows.forEachIndexed { i, (key, name, sum) ->
                        RadioButtonPreference(
                            title = name,
                            summary = sum,
                            selected = key == cur,
                            startAction = { StyleGlyph(key) },
                            onClick = { cur = key; Prefs.style(ctx, key) },
                            cardListPosition = cardListPositionOf(i, rows.size),
                        )
                    }
                }
            }
        }
    }
}

/** A tiny picture of a selection style. */
@Composable
private fun StyleGlyph(style: Int) {
    val ink = COUITheme.colorScheme.onSurfaceSecondary
    Canvas(Modifier.size(30.dp)) {
        val m = 5.dp.toPx()
        val tl = Offset(m, m)
        val sz = androidx.compose.ui.geometry.Size(size.width - 2 * m, size.height - 2 * m)
        if (style == Prefs.STYLE_THIN) {
            drawRect(ink, tl, sz, style = Stroke(1.dp.toPx()))
        } else if (style == Prefs.STYLE_BRACKETS) {
            drawRect(ink, tl, sz, style = Stroke(0.8.dp.toPx()))
            val t = 2.2.dp.toPx()
            val l = 6.dp.toPx()
            val x0 = m; val y0 = m; val x1 = m + sz.width; val y1 = m + sz.height
            for ((cx, cy, dx, dy) in listOf(
                listOf(x0, y0, 1f, 1f), listOf(x1, y0, -1f, 1f), listOf(x0, y1, 1f, -1f), listOf(x1, y1, -1f, -1f)
            )) {
                drawLine(ink, Offset(cx, cy), Offset(cx + dx * l, cy), strokeWidth = t)
                drawLine(ink, Offset(cx, cy), Offset(cx, cy + dy * l), strokeWidth = t)
            }
        } else {
            drawRect(ink, tl, sz, style = Stroke(2.dp.toPx()))
            val r = 2.6.dp.toPx()
            listOf(tl, Offset(m + sz.width, m), Offset(m, m + sz.height), Offset(m + sz.width, m + sz.height))
                .forEach { drawCircle(ink, r, it) }
        }
    }
}

// ---------------------------------------------------------------- version history

@Composable
private fun VersionsPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val entries = remember { Changelog.load(ctx) }
    val current = remember { Updater.current(ctx) }
    Page(title = "Version History", onBack = back, immersive = true) {
        PageList {
            if (entries.isEmpty()) {
                item { Note("No release notes in this build.") }
            }
            entries.forEach { e ->
                item { SectionHeader(if (e.version == current) "${e.version} (installed)" else e.version) }
                item { Note(e.notes.ifBlank { "No notes." }) }
            }
        }
    }
}

// ---------------------------------------------------------------- menu buttons

@Composable
private fun ButtonsPage(back: () -> Unit) {
    val menu = listOf(
        Triple(Prefs.BTN_COPY, "Copy", tile(COUIIcons.Copy, 0xFF30B0C7)),
        Triple(Prefs.BTN_SHARE, "Share", tile(COUIIcons.Share, 0xFF0A84FF)),
        Triple(Prefs.BTN_FIT, "Comfortable Size", tile(COUIIcons.Reset, 0xFF5856D6)),
        Triple(Prefs.BTN_OPACITY, "Opacity", tile(COUIIcons.Show, 0xFF8E8E93)),
        Triple(Prefs.BTN_LOCK, "Click-Through", tile(COUIIcons.Lock, 0xFFFF9500)),
        Triple(Prefs.BTN_MENU_SAVE, "Save to Gallery", tile(COUIIcons.Download, 0xFF34C759)),
    )
    val drops = listOf(
        Triple(Prefs.BTN_CLOSE, "Trash", tile(COUIIcons.Delete, 0xFFFF3B30)),
        Triple(Prefs.BTN_QR, "Open QR Code", tile(COUIIcons.Link, 0xFF30D158)),
        Triple(Prefs.BTN_SAVE, "Save", tile(COUIIcons.Download, 0xFF34C759)),
    )
    Page(title = "Menu Buttons", onBack = back, immersive = true) {
        PageList {
            item { SectionHeader("Long-press menu") }
            item {
                GroupCard {
                    menu.forEachIndexed { i, (key, title, icon) ->
                        PrefSwitch(
                            title, key, cardListPositionOf(i, menu.size), icon = icon,
                            summary = when (key) {
                                Prefs.BTN_FIT -> "Small snips grow and big ones shrink to an easy size for this screen; tap again for the original size"
                                Prefs.BTN_LOCK -> "Touches pass through the snip; tap its lock to undo"
                                Prefs.BTN_MENU_SAVE -> "Saves and keeps the snip on screen"
                                else -> null
                            },
                        )
                    }
                }
            }
            item { SectionHeader("Drop bubbles") }
            item {
                GroupCard {
                    drops.forEachIndexed { i, (key, title, icon) ->
                        PrefSwitch(
                            title, key, cardListPositionOf(i, drops.size), icon = icon,
                            summary = when (key) {
                                Prefs.BTN_CLOSE -> "Deletes the snip (or the whole stack); hold it there for Close All"
                                Prefs.BTN_QR -> "Only shows when the snip has a QR code"
                                Prefs.BTN_SAVE -> "Saves the snip (or the whole stack), then closes it"
                                else -> null
                            },
                        )
                    }
                }
            }
            item {
                Note("Drag a snip to see the bubbles at the bottom of the screen and drop it on one. Double-tap a snip for its original size. Hold a snip over another to stack them.")
            }
        }
    }
}

// ---------------------------------------------------------------- history

@Composable
private fun HistoryPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var gen by remember { mutableIntStateOf(0) }
    var on by remember { mutableStateOf(Prefs.on(ctx, Prefs.HISTORY)) }
    var limit by remember { mutableIntStateOf(Prefs.historyLimit(ctx)) }
    var askDelete by remember { mutableStateOf(false) }
    val files by produceState(emptyList<File>(), gen) { value = withContext(Dispatchers.IO) { History.list(ctx) } }

    if (askDelete) {
        Confirm(
            "Delete History?", "All ${files.size} snips in History are deleted. This can't be undone. Snips on screen stay.", "Delete",
            onConfirm = { scope.launch { withContext(Dispatchers.IO) { History.clear(ctx); LiveHistory.cancel(ctx) }; gen++ } },
        ) { askDelete = false }
    }

    Page(title = "History", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    SwitchPreference(
                        checked = on,
                        onCheckedChange = { on = it; Prefs.set(ctx, Prefs.HISTORY, it) },
                        title = "Save History",
                        summary = "Keeps a copy of each snip on the phone. Tap one below to pin it again.",
                        startAction = tile(COUIIcons.Recent, 0xFFFF9F0A),
                        cardListPosition = cardListPositionOf(0, 2),
                    )
                    ArrowPreference(
                        title = "Delete History",
                        startAction = tile(COUIIcons.Delete, 0xFFFF3B30),
                        statusText = if (files.isEmpty()) "Empty" else "${files.size}",
                        enabled = files.isNotEmpty(),
                        cardListPosition = cardListPositionOf(1, 2),
                        onClick = { askDelete = true },
                    )
                }
            }
            item { SectionHeader("Keep the Last") }
            item {
                GroupCard {
                    Prefs.HISTORY_LIMITS.forEachIndexed { i, n ->
                        RadioButtonPreference(
                            title = "$n Snips",
                            selected = n == limit,
                            onClick = {
                                limit = n
                                Prefs.historyLimit(ctx, n)
                                scope.launch { withContext(Dispatchers.IO) { History.trim(ctx) }; gen++ }
                            },
                            cardListPosition = cardListPositionOf(i, Prefs.HISTORY_LIMITS.size),
                        )
                    }
                }
            }
            if (files.isNotEmpty()) {
                item { SectionHeader("Snips") }
                val rows = files.chunked(3)
                items(rows.size) { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = PageDefaults.CardGutter).padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rows[r].forEach { f ->
                            Thumb(f, Modifier.weight(1f).aspectRatio(1f)) {
                                val svc = KeeperService.instance
                                if (svc == null) {
                                    open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                } else {
                                    svc.pinFromHistory(f)
                                    (ctx as? android.app.Activity)?.moveTaskToBack(true)
                                }
                            }
                        }
                        repeat(3 - rows[r].size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- live activity

@Composable
private fun LivePage(back: () -> Unit, tick: Int, edge: () -> Unit) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.on(ctx, Prefs.LIVE)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    // Coming back from a question or the phone's settings checks again.
    val notify = remember(tick) { LiveHistory.canNotify(ctx) }
    val off = remember(tick) { LiveHistory.promotionOff(ctx) }
    val saves = Prefs.on(ctx, Prefs.HISTORY)
    val allow = {
        askNotifications(ctx, asked)
        asked = true
    }
    Page(title = "Live Activity", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    SwitchPreference(
                        checked = on && saves,
                        onCheckedChange = {
                            on = it
                            Prefs.set(ctx, Prefs.LIVE, it)
                            if (it && !notify) allow()
                        },
                        title = "Live Activity",
                        summary = if (saves) "Your recent snips stay in the status bar until you leave them alone for 2 minutes. Tap to swipe through them; hold one there to pick several and stack them."
                        else "Turn on Save History first (Settings, History).",
                        startAction = tile(COUIIcons.Notes, 0xFF30B0C7),
                        cardListPosition = cardListPositionOf(0, 1),
                        enabled = saves,
                    )
                }
            }
            item { SectionHeader("Permissions") }
            item {
                GroupCard {
                    val n = if (Build.VERSION.SDK_INT >= 36) 2 else 1
                    ArrowPreference(
                        title = "Notifications",
                        summary = if (notify) null else "The live activity can't show without them.",
                        startAction = tile(COUIIcons.Alarm, 0xFFFF3B30),
                        statusText = if (notify) "On" else "Allow",
                        cardListPosition = cardListPositionOf(0, n),
                        onClick = if (notify) null else allow,
                    )
                    if (n == 2) {
                        ArrowPreference(
                            title = "Live Activities",
                            summary = if (off) "Off for Snipper, so it shows as an ordinary notification." else null,
                            startAction = tile(COUIIcons.Ok, 0xFF34C759),
                            statusText = if (off) "Allow" else "On",
                            cardListPosition = cardListPositionOf(1, n),
                            onClick = { open(ctx, Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) },
                        )
                    }
                }
            }
            item { SectionHeader("Start It With") }
            item {
                GroupCard {
                    val tiles = Build.VERSION.SDK_INT >= 33
                    val n = if (tiles) 4 else 3
                    var i = 0
                    PrefSwitch("Every New Snip", Prefs.LIVE_AUTO, cardListPositionOf(i++, n),
                        icon = tile(COUIIcons.Add, 0xFF0A84FF), enabled = on && saves)
                    if (tiles) {
                        ArrowPreference(
                            title = "Quick Settings Tile",
                            summary = "Recent Snips: opens them from anywhere",
                            startAction = tile(COUIIcons.HorizontalSplit, 0xFF5856D6),
                            statusText = "Add",
                            cardListPosition = cardListPositionOf(i++, n),
                            onClick = { addTile(ctx, recent = true) },
                        )
                    }
                    ArrowPreference(
                        title = "Hold the Edge Handle",
                        startAction = tile(COUIIcons.Sidebar, 0xFFFF9500),
                        statusText = if (Prefs.on(ctx, Prefs.EDGE)) "On" else "Off",
                        cardListPosition = cardListPositionOf(i++, n),
                        onClick = edge,
                    )
                    ArrowPreference(
                        title = "Now",
                        startAction = tile(COUIIcons.Play, 0xFF34C759),
                        statusText = "Start",
                        cardListPosition = cardListPositionOf(i, n),
                        onClick = {
                            val svc = KeeperService.instance
                            if (svc == null) open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) else {
                                (ctx as? android.app.Activity)?.moveTaskToBack(true)
                                svc.main.postDelayed({ svc.recentSnips(fromShade = false) }, 350L)
                            }
                        },
                    )
                }
            }
            item { Note("You can also hold Snipper's icon on the home screen and tap Recent Snips.") }
        }
    }
}

// ---------------------------------------------------------------- save animation

private val SAVE_FX = listOf(
    Triple(SaveFx.SHUFFLE, "Shuffle", "A different one each time"),
    Triple(SaveFx.HUG, "Bubble Hug", "The bubble grows around the snip and shrinks back with it"),
    Triple(SaveFx.POCKET, "Pocket", "The bubble opens a slot and the snip slides in"),
    Triple(SaveFx.DROP, "Droplet", "The snip rounds into a drop, falls in and sends out a ripple"),
    Triple(SaveFx.ROLL, "Camera Roll", "The snip curves down and becomes the picture in the bubble"),
    Triple(SaveFx.FOLD, "Paper Fold", "The snip folds up twice and drops in"),
    Triple(SaveFx.DOTS, "Dots", "The snip breaks into dots that stream in"),
)

/** An animation's speed, from half to double in steps of a tenth. */
@Composable
private fun SpeedSlider(title: String, key: String, icon: @Composable () -> Unit, pos: CardListPosition) {
    val ctx = LocalContext.current
    var v by remember(key) { mutableIntStateOf(Prefs.percent(ctx, key)) }
    SliderPreference(
        value = v.toFloat(),
        onValueChange = {
            val nv = (it / 10f).roundToInt() * 10
            if (nv != v) {
                tick(ctx)
                v = nv
                Prefs.percent(ctx, key, nv)
            }
        },
        title = title,
        startAction = icon,
        valueText = "${v / 100}.${v % 100 / 10}×",
        valueRange = Prefs.SPEED_MIN.toFloat()..Prefs.SPEED_MAX.toFloat(),
        steps = (Prefs.SPEED_MAX - Prefs.SPEED_MIN) / 10 - 1,
        cardListPosition = pos,
    )
}

@Composable
private fun SaveFxPage(back: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableIntStateOf(Prefs.saveFx(ctx)) }
    Page(title = "Save and Delete Animations", onBack = back, immersive = true) {
        PageList {
            item { SectionHeader("Speed When Saving") }
            item {
                GroupCard {
                    SpeedSlider("Moving", Prefs.SPEED_MOVE, tile(COUIIcons.Download, 0xFF34C759), cardListPositionOf(0, 2))
                    SpeedSlider("Folding (Paper Fold)", Prefs.SPEED_FOLD, tile(COUIIcons.Copy, 0xFF0A84FF), cardListPositionOf(1, 2))
                }
            }
            item { SectionHeader("Speed When Deleting") }
            item {
                GroupCard {
                    SpeedSlider("Falling Into the Bin", Prefs.SPEED_THROW, tile(COUIIcons.Delete, 0xFFFF3B30), cardListPositionOf(0, 1))
                }
            }
            item { SectionHeader("Save Animation") }
            item {
                GroupCard {
                    SAVE_FX.forEachIndexed { i, (key, name, sum) ->
                        RadioButtonPreference(
                            title = name,
                            summary = sum,
                            selected = key == cur,
                            onClick = { cur = key; Prefs.saveFx(ctx, key) },
                            cardListPosition = cardListPositionOf(i, SAVE_FX.size),
                        )
                    }
                }
            }
            item { Note("1.0× is the normal speed. These play when you drop a snip on the Save or Trash bubble.") }
        }
    }
}

@Composable
private fun Thumb(file: File, modifier: Modifier, onClick: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { History.thumb(file, 360) } }
    val shape = SquircleShape(14.dp)
    Box(modifier.clip(shape).background(Color(0x22888888), shape).clickable(onClick = onClick)) {
        bmp?.let {
            androidx.compose.foundation.Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

// ---------------------------------------------------------------- updates

@Composable
private fun UpdatesPage(back: () -> Unit, tick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = remember { Updater.current(ctx) }
    var gen by remember { mutableIntStateOf(0) }   // re-read the saved check after each check
    val latest = remember(gen) { Updater.latest(ctx) }
    val notes = remember(gen) { Updater.notes(ctx) }
    val checked = remember(gen) { Updater.checked(ctx) }
    val available = remember(gen) { Updater.available(ctx) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<String?>(null) }
    var auto by remember { mutableStateOf(Updater.auto(ctx)) }
    var notifyAsked by remember { mutableIntStateOf(0) }
    val changelog = remember { Changelog.load(ctx) }

    fun check() {
        if (busy) return
        busy = true; status = "Checking…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { Updater.checkNow(ctx) }
            gen++
            status = when {
                r == null -> "Couldn't check"
                Updater.newer(r, current) -> "Update available"
                else -> "Up to date"
            }
            busy = false
        }
    }

    fun install() {
        if (busy) return
        busy = true; progress = "Downloading…"
        scope.launch {
            val f = withContext(Dispatchers.IO) { Updater.download(ctx) { p -> if (p >= 0) progress = "$p%" } }
            progress = if (f == null) "Download failed" else (withContext(Dispatchers.IO) { Updater.install(ctx, f) } ?: "Installing…")
            busy = false
        }
    }

    Page(title = "Updates", onBack = back, immersive = true) {
        PageList {
            item {
                GroupCard {
                    ArrowPreference(title = "Installed", statusText = current, startAction = tile(COUIIcons.Ok, 0xFF34C759), cardListPosition = cardListPositionOf(0, 2))
                    ArrowPreference(
                        title = "Latest",
                        startAction = tile(COUIIcons.Update, 0xFF0A84FF),
                        statusText = latest ?: "Not checked yet",
                        summary = if (checked > 0) "Checked " + android.text.format.DateUtils.getRelativeTimeSpanString(checked) else null,
                        cardListPosition = cardListPositionOf(1, 2),
                    )
                }
            }
            item {
                GroupCard {
                    ArrowPreference(
                        title = "Check Now",
                        startAction = tile(COUIIcons.Refresh, 0xFF0A84FF),
                        statusText = status,
                        cardListPosition = cardListPositionOf(0, 2),
                        onClick = { check() },
                    )
                    ArrowPreference(
                        title = if (available) "Download and Install $latest" else "Download and Install",
                        startAction = tile(COUIIcons.Download, 0xFF30B0C7),
                        summary = if (available) "Downloads inside Snipper, checks it is signed with Snipper's key, then Android asks you to confirm." else "No update to install.",
                        statusText = progress,
                        enabled = available && !busy,
                        cardListPosition = cardListPositionOf(1, 2),
                        onClick = { install() },
                    )
                }
            }
            if (available && notes.isNotBlank()) {
                item { SectionHeader("What's new in $latest") }
                item { Note(Changelog.tidyBody(notes)) }
            }
            val mine = changelog.firstOrNull { it.version == current }
            if (mine != null && mine.notes.isNotBlank()) {
                item { SectionHeader(if (available) "Installed: $current" else "What's new in $current") }
                item { Note(mine.notes) }
            }
            item {
                GroupCard {
                    PrefSwitch(
                        "Beta Versions", Prefs.BETA, cardListPositionOf(0, 1),
                        summary = "Get test versions before everyone else, also from the automatic check. They may have bugs.",
                        icon = tile(COUIIcons.Update, 0xFFFF9500),
                    )
                }
            }
            item { SectionHeader("Automatic Check") }
            item {
                GroupCard {
                    val canNotify = remember(gen, notifyAsked, tick) { Updater.canNotify(ctx) }
                    ArrowPreference(
                        title = "Update Notifications",
                        startAction = tile(COUIIcons.Alarm, 0xFFFF3B30),
                        summary = "One notification when an automatic check finds a new version.",
                        statusText = if (canNotify) "On" else "Allow",
                        cardListPosition = cardListPositionOf(0, 1),
                        onClick = if (canNotify) null else ({
                            (ctx as? ComponentActivity)?.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 2)
                            notifyAsked++
                        }),
                    )
                }
            }
            item {
                GroupCard {
                    val modes = listOf("off" to "Off", "1" to "Every Day", "2" to "Every 2 Days", "5" to "Every 5 Days", "7" to "Every Week")
                    modes.forEachIndexed { i, (key, name) ->
                        RadioButtonPreference(
                            title = name,
                            summary = if (i == 0) "Only when you tap Check Now" else null,
                            selected = auto == key,
                            onClick = { auto = key; Updater.auto(ctx, key) },
                            cardListPosition = cardListPositionOf(i, modes.size),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- credits

/** A small, quiet thank-you at the bottom of Settings: who made it, the source, and what it is built with. */
@Composable
private fun Credits() {
    val ctx = LocalContext.current
    val version = remember { Updater.current(ctx) }
    val dim = COUITheme.colorScheme.onSurfaceSecondary
    val link = remember { try { Color(ctx.getColor(android.R.color.system_accent1_400)) } catch (_: Throwable) { Color(0xFF0A84FF) } }
    fun web(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 28.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .clickable { web("https://github.com/Aem2512") }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_github),
                contentDescription = "GitHub",
                modifier = Modifier.size(20.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(COUITheme.colorScheme.onSurface),
            )
            Text(text = "Made by Emre", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            Text(text = "@Aem2512", fontSize = 15.sp, color = dim)
        }
        Text(text = "Snipper $version · free and open source (GPL-3.0)", fontSize = 12.sp, color = dim)
        Text(
            text = "View the source on GitHub",
            fontSize = 13.sp,
            color = link,
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                .clickable { web("https://github.com/Aem2512/Snipper") }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Text(text = "Built with COUI17 by TIANLI0 and ZXing", fontSize = 12.sp, color = dim)
    }
}
