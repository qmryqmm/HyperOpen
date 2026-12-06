package io.github.qmryqmm.hyperopen.ui.edit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.model.ActivityLaunchSpec
import io.github.qmryqmm.hyperopen.model.ShortcutItem
import io.github.qmryqmm.hyperopen.ui.MiuixIconRegistry
import io.github.qmryqmm.hyperopen.ui.RemixIconRegistry
import io.github.qmryqmm.hyperopen.ui.components.CollapsibleSectionTitle
import io.github.qmryqmm.hyperopen.ui.components.ShortcutBubbleIcon
import io.github.qmryqmm.hyperopen.ui.components.ShortcutCard
import io.github.qmryqmm.hyperopen.ui.components.ShortcutListInteractionState
import io.github.qmryqmm.hyperopen.ui.components.ShortcutRowNode
import io.github.qmryqmm.hyperopen.ui.components.dragRowVisuals
import io.github.qmryqmm.hyperopen.ui.components.duplicateShortcut
import io.github.qmryqmm.hyperopen.ui.components.newBlankChildShortcut
import io.github.qmryqmm.hyperopen.ui.components.shortcutRowGestures
import io.github.qmryqmm.hyperopen.ui.components.toComposeImageBitmap
import io.github.qmryqmm.hyperopen.util.AndroidUserHelper
import io.github.qmryqmm.hyperopen.util.AndroidUserOption
import io.github.qmryqmm.hyperopen.view.IconGlyphFactory
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Copy
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.Photos
import top.yukonga.miuix.kmp.icon.extended.Scan
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 「启动 Activity」附加 Extra 的编辑器内存行（保存/测试时转 ActivityLaunchSpec.Extra） */
data class ActivityExtraRow(
    val key: String = "",
    val type: String = ActivityLaunchSpec.TYPE_STRING,
    val value: String = "",
)

/** Extra 类型循环切换：string → int → long → bool → float → string */
private fun nextExtraType(t: String): String = when (t) {
    ActivityLaunchSpec.TYPE_STRING -> ActivityLaunchSpec.TYPE_INT
    ActivityLaunchSpec.TYPE_INT -> ActivityLaunchSpec.TYPE_LONG
    ActivityLaunchSpec.TYPE_LONG -> ActivityLaunchSpec.TYPE_BOOL
    ActivityLaunchSpec.TYPE_BOOL -> ActivityLaunchSpec.TYPE_FLOAT
    else -> ActivityLaunchSpec.TYPE_STRING
}

private fun normalizeOpaqueColor(color: Int, fallback: Int): Int =
    if (color != 0) (color or 0xFF000000.toInt()) else fallback

private fun isLightSwatch(argb: Int): Boolean {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return (r * 299 + g * 587 + b * 114) / 1000 >= 210
}

private fun parseHexColor(text: String): Int? {
    val t = text.trim().removePrefix("#").removePrefix("0x").removePrefix("0X")
    if (t.length != 6) return null
    return try {
        (0xFF shl 24) or t.toLong(16).toInt()
    } catch (_: Throwable) {
        null
    }
}

private fun composePadColor(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

private fun formatRgbHex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

private val ICON_PRESET_COLORS = listOf(
    "纯白" to 0xFFFFFFFF.toInt(),
    "暗夜黑" to 0xFF1F2329.toInt(),
    "微信绿" to 0xFF07C160.toInt(),
    "支付宝蓝" to 0xFF1677FF.toInt(),
    "科技蓝" to 0xFF2A82E4.toInt(),
    "小米橙" to 0xFFFF6900.toInt(),
    "网易红" to 0xFFE60026.toInt(),
    "极客紫" to 0xFF7928CA.toInt(),
)

/** 预览卡片上的「铅笔」编辑角标：主色圆底 + 白色铅笔，提示该区域可点开浮窗编辑 */
@Composable
private fun EditBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MiuixIcons.Edit,
            contentDescription = "编辑",
            tint = Color.White,
            modifier = Modifier.size(11.dp),
        )
    }
}

/** 矢量前景/底垫公用的色板 + 十六进制 + RGB 分量编辑区块，保证两套取色交互完全一致 */
@Composable
private fun VectorColorEditorSection(
    sectionLabel: String,
    color: Int,
    hexInput: String,
    hexLabel: String,
    channelPrefix: String,
    colorSummaryTarget: String,
    showCustomStar: Boolean = false,
    onColorChange: (Int) -> Unit,
    onHexInputChange: (String) -> Unit,
) {
    val borderColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    Column {
        Text(
            text = sectionLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ICON_PRESET_COLORS.forEach { (_, colorValue) ->
                val light = isLightSwatch(colorValue)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(colorValue))
                        .then(if (light) Modifier.border(1.dp, borderColor, CircleShape) else Modifier)
                        .clickable {
                            onColorChange(colorValue)
                            onHexInputChange(formatRgbHex(colorValue))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (color == colorValue) {
                        Text(
                            "✓",
                            color = if (light) Color(0xFF1F2329) else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val previewLight = isLightSwatch(color)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(color))
                    .then(if (previewLight) Modifier.border(1.dp, borderColor, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (showCustomStar && ICON_PRESET_COLORS.none { it.second == color }) {
                    Text(
                        "✦",
                        color = if (previewLight) Color(0xFF1F2329) else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
            TextField(
                value = hexInput,
                onValueChange = { value ->
                    onHexInputChange(value)
                    parseHexColor(value)?.let { onColorChange(it) }
                },
                label = hexLabel,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        SliderPreference(
            title = "${channelPrefix}红色分量",
            summary = "自定义${colorSummaryTarget}的红色通道 (R)",
            valueText = "$r",
            value = r.toFloat(),
            valueRange = 0f..255f,
            onValueChange = { nextR ->
                val updated = composePadColor(nextR.toInt(), g, b)
                onColorChange(updated)
                onHexInputChange(formatRgbHex(updated))
            },
        )
        SliderPreference(
            title = "${channelPrefix}绿色分量",
            summary = "自定义${colorSummaryTarget}的绿色通道 (G)",
            valueText = "$g",
            value = g.toFloat(),
            valueRange = 0f..255f,
            onValueChange = { nextG ->
                val updated = composePadColor(r, nextG.toInt(), b)
                onColorChange(updated)
                onHexInputChange(formatRgbHex(updated))
            },
        )
        SliderPreference(
            title = "${channelPrefix}蓝色分量",
            summary = "自定义${colorSummaryTarget}的蓝色通道 (B)",
            valueText = "$b",
            value = b.toFloat(),
            valueRange = 0f..255f,
            onValueChange = { nextB ->
                val updated = composePadColor(r, g, nextB.toInt())
                onColorChange(updated)
                onHexInputChange(formatRgbHex(updated))
            },
        )
    }
}

/** 应用选择器唤起模式：NONE=关闭，PAYLOAD=从动作区选择启动应用，ICON=从图标浮窗仅选择图标来源 */
private enum class PickAppMode {
    NONE,
    PAYLOAD,
    ICON,
}

/**
 * 快捷方式详情编辑页面：提供图标外观、提示文字样式、启动用户及多类动作参数的完整配置。
 */
@Composable
fun ShortcutEditPage(
    contentPadding: PaddingValues,
    initialItem: ShortcutItem,
    isNew: Boolean,
    backTrigger: Int = 0,
    onSave: (ShortcutItem, Boolean) -> Unit,
    onDelete: (ShortcutItem) -> Unit,
    onExitWithoutSave: () -> Unit,
    onEditChild: ((ShortcutItem, ShortcutItem) -> Unit)? = null,
    existingShortcuts: List<ShortcutItem> = emptyList(),
    allowFolderAction: Boolean = true,
) {
    val ctx = LocalContext.current
    val lazyListState = rememberLazyListState()
    val editScope = rememberCoroutineScope()

    // 选项分组展开/收起状态（持久化到 hyperopen_ui_state）
    val uiPrefs = remember { ctx.getSharedPreferences("hyperopen_ui_state", android.content.Context.MODE_PRIVATE) }
    val collapsed = remember {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>().apply {
            listOf(
                "basic_info", "action_type", "target_user", "payload",
            ).forEach { k ->
                if (uiPrefs.getBoolean("edit_section_collapsed_$k", false)) put(k, true)
            }
        }
    }
    fun isOpen(key: String) = collapsed[key] != true
    fun toggle(key: String) {
        val willCollapse = isOpen(key)
        collapsed[key] = willCollapse
        uiPrefs.edit().putBoolean("edit_section_collapsed_$key", willCollapse).apply()
    }

    var title by remember { mutableStateOf(initialItem.title) }
    var subtitle by remember { mutableStateOf(initialItem.subtitle) }
    var actionType by remember { mutableStateOf(initialItem.actionType) }
    var actionPayload by remember { mutableStateOf(initialItem.actionPayload) }
    var iconPackage by remember { mutableStateOf(initialItem.iconPackage) }
    var iconGlyph by remember { mutableStateOf(initialItem.iconGlyph) }
    var iconColor by remember { mutableIntStateOf(normalizeOpaqueColor(initialItem.tintColor, 0xFFFFFFFF.toInt())) }
    var glyphPadEnabled by remember { mutableStateOf(initialItem.glyphPadEnabled) }
    var glyphPadColor by remember { mutableIntStateOf(normalizeOpaqueColor(initialItem.glyphPadColor, 0xFF2A82E4.toInt())) }
    var glyphPadAlpha by remember { mutableFloatStateOf(ShortcutItem.clampPadAlpha(initialItem.glyphPadAlpha)) }
    var iconStyleTab by remember { mutableIntStateOf(0) }
    var appIconCropMode by remember {
        mutableIntStateOf(
            if (initialItem.appIconCropMode > 0) initialItem.appIconCropMode
            else HyperOpenConfig.CROP_ADAPTIVE_EXPAND
        )
    }
    var enabled by remember { mutableStateOf(initialItem.enabled) }
    // FOLDER 子快捷方式卡片列表，保存时序列化回 payload
    val folderChildren = remember {
        mutableStateListOf<ShortcutItem>().apply { addAll(initialItem.parseFolderChildren()) }
    }
    var childrenRev by remember { mutableIntStateOf(0) }
    // 提示文字样式状态（hint* 字段）
    var followGlobalHintStyle by remember { mutableStateOf(initialItem.followGlobalHintStyle) }
    var hintTextColor by remember { mutableIntStateOf(initialItem.hintTextColor) }
    var hintTextAlpha by remember { mutableFloatStateOf(initialItem.hintTextAlpha) }
    var hintTextColorSub by remember { mutableIntStateOf(initialItem.hintTextColorSub) }
    /** -1 = 跟随标题透明度 ×0.82 */
    var hintTextAlphaSub by remember { mutableFloatStateOf(initialItem.hintTextAlphaSub) }
    var hintTextShadow by remember { mutableFloatStateOf(initialItem.hintTextShadow.toFloat()) }
    var hintTextStroke by remember { mutableFloatStateOf(initialItem.hintTextStroke.toFloat()) }
    var hintTextWeight by remember { mutableIntStateOf(initialItem.hintTextWeight) }
    var hintTextLetterSpacing by remember { mutableFloatStateOf(initialItem.hintTextLetterSpacing) }
    var showHintTitle by remember { mutableStateOf(initialItem.showHintTitle) }
    var showHintSubtitle by remember { mutableStateOf(initialItem.showHintSubtitle) }
    // 颜色十六进制输入（关闭「跟随」后显示，与底垫 padHexInput 同款双向同步模式）
    var hintHexInput by remember {
        val base = if (initialItem.hintTextColor != 0) initialItem.hintTextColor else initialItem.resolveIconPrimaryColor()
        mutableStateOf(formatRgbHex(base))
    }
    var hintHexSubInput by remember {
        val base = if (initialItem.hintTextColorSub != 0) initialItem.hintTextColorSub
            else if (initialItem.hintTextColor != 0) initialItem.hintTextColor else initialItem.resolveIconPrimaryColor()
        mutableStateOf(formatRgbHex(base))
    }
    // 加载设备用户列表（先快速加载，再在 IO 线程补充 Root 用户）
    var userOptions by remember(ctx) { mutableStateOf(AndroidUserHelper.loadFastUsers(ctx)) }
    LaunchedEffect(ctx) {
        userOptions = withContext(Dispatchers.IO) {
            AndroidUserHelper.loadDeviceUsersWithRootEnrich(ctx)
        }
    }
    // 启动用户（0=主空间，>0 跨用户如双开）与 Shell Root 开关（兼容旧 URI 用户标记）
    val initialPickedUser = if (initialItem.userId > 0) initialItem.userId
        else if (initialItem.actionType == ShortcutItem.ACTION_INTENT_URI)
            ShortcutItem.extractUserFromPayload(initialItem.actionPayload).coerceAtLeast(0)
        else 0
    var pickedUser by remember { mutableIntStateOf(initialPickedUser) }
    var shellAsRoot by remember { mutableStateOf(initialItem.shellUseRoot) }
    var customUserMode by remember {
        mutableStateOf(initialPickedUser > 0 && userOptions.none { it.id == initialPickedUser })
    }
    var customUserText by remember {
        mutableStateOf(
            if (initialPickedUser > 0 && userOptions.none { it.id == initialPickedUser }) {
                initialPickedUser.toString()
            } else {
                ""
            }
        )
    }
    LaunchedEffect(userOptions, initialPickedUser) {
        if (customUserMode && pickedUser > 0 && userOptions.any { it.id == pickedUser }) {
            customUserMode = false
            customUserText = ""
        }
    }
    // 「启动 Activity」结构化 Intent 编辑状态
    val initialActSpec = remember(initialItem) {
        if (initialItem.actionType == ShortcutItem.ACTION_ACTIVITY) ActivityLaunchSpec.fromJson(initialItem.actionPayload)
        else ActivityLaunchSpec()
    }
    var actAction by remember { mutableStateOf(initialActSpec.action ?: "") }
    var actData by remember { mutableStateOf(initialActSpec.data ?: "") }
    var actComponent by remember { mutableStateOf(initialActSpec.component ?: "") }
    var actPackage by remember { mutableStateOf(initialActSpec.packageName ?: "") }
    var actExtras by remember {
        mutableStateOf(initialActSpec.extras.map { ActivityExtraRow(it.key ?: "", it.type ?: "string", it.value ?: "") })
    }
    var actNewTask by remember { mutableStateOf(initialActSpec.newTask) }
    var actUseRoot by remember { mutableStateOf(initialActSpec.useRoot) }
    // 将当前结构化 Activity 配置组装为 payload JSON（保存与测试共用）
    fun buildActPayload(): String {
        val spec = ActivityLaunchSpec()
        spec.action = actAction.trim()
        spec.data = actData.trim()
        spec.component = actComponent.trim()
        spec.packageName = actPackage.trim()
        spec.newTask = actNewTask
        spec.useRoot = actUseRoot
        spec.extras = actExtras.map { ActivityLaunchSpec.Extra(it.key.trim(), it.type, it.value) }
        return spec.toJson()
    }
    // 将当前编辑状态组装为 ShortcutItem
    fun buildSavedItem(): ShortcutItem {
        val newItem = initialItem.copy()
        newItem.title = title.trim().ifBlank { "快捷方式" }
        newItem.subtitle = subtitle.trim()
        newItem.actionType = actionType
        newItem.actionPayload = when {
            actionType == ShortcutItem.ACTION_ACTIVITY -> buildActPayload()
            // FOLDER：子项以卡片列表维护，保存时序列化回 payload JSON 数组
            actionType == ShortcutItem.ACTION_FOLDER -> HyperOpenConfig.serializeShortcutsJson(folderChildren.toList())
            else -> actionPayload.trim()
        }
        newItem.iconPackage = iconPackage.trim()
        newItem.iconGlyph = iconGlyph.trim()
        newItem.tintColor = iconColor
        newItem.glyphPadEnabled = glyphPadEnabled
        newItem.glyphPadColor = glyphPadColor
        newItem.glyphPadAlpha = ShortcutItem.clampPadAlpha(glyphPadAlpha)
        newItem.appIconCropMode = appIconCropMode
        newItem.enabled = enabled
        newItem.userId = pickedUser
        newItem.shellUseRoot = shellAsRoot
        newItem.followGlobalHintStyle = followGlobalHintStyle
        newItem.hintTextColor = hintTextColor
        newItem.hintTextAlpha = hintTextAlpha.coerceIn(0.05f, 1f)
        newItem.hintTextColorSub = hintTextColorSub
        newItem.hintTextAlphaSub = hintTextAlphaSub
        newItem.hintTextShadow = hintTextShadow.toInt().coerceIn(0, 100)
        newItem.hintTextStroke = Math.round(hintTextStroke).coerceIn(0, 4)
        newItem.hintTextWeight = hintTextWeight
        newItem.hintTextLetterSpacing = (Math.round(hintTextLetterSpacing * 2f) / 2f).coerceIn(-2f, 6f)
        newItem.showHintTitle = showHintTitle
        newItem.showHintSubtitle = showHintSubtitle
        if (newItem.actionType == ShortcutItem.ACTION_INTENT_URI) {
            // 同步写入 URI 用户标记，兼容未重启的旧版 SystemUI
            newItem.actionPayload = ShortcutItem.syncUserMarker(newItem.actionPayload, pickedUser)
        }
        return newItem
    }
    /**
     * 保存与「启动测试」前的必填动作参数与 Extra 类型校验：
     * 返回 null 表示通过，返回非空字符串表示具体错误原因。
     */
    fun validateActionInput(): String? {
        if (actionType == ShortcutItem.ACTION_APP ||
            actionType == ShortcutItem.ACTION_INTENT_URI ||
            actionType == ShortcutItem.ACTION_ACTIVITY
        ) {
            if (customUserMode) {
                val parsedUser = customUserText.trim().toIntOrNull()
                if (parsedUser == null || parsedUser !in 1..9999) {
                    return "请填写有效的自定义用户 ID（1~9999 之间的整数）"
                }
            }
        }
        when (actionType) {
            ShortcutItem.ACTION_APP -> {
                if (actionPayload.trim().isEmpty()) {
                    return "请填写或从已安装应用选取目标应用包名"
                }
            }
            ShortcutItem.ACTION_INTENT_URI -> {
                val uriText = actionPayload.trim()
                if (uriText.isEmpty()) {
                    return "请填写 Intent URI 字符串"
                }
                val parsedOk = runCatching {
                    Intent.parseUri(uriText, Intent.URI_INTENT_SCHEME)
                }.isSuccess
                if (!parsedOk) {
                    return "Intent URI 格式无效，请检查语法"
                }
            }
            ShortcutItem.ACTION_SHELL -> {
                if (actionPayload.trim().isEmpty()) {
                    return "请填写要执行的 Shell 脚本命令"
                }
            }
            ShortcutItem.ACTION_BROADCAST -> {
                if (actionPayload.trim().isEmpty()) {
                    return "请填写要发送的广播 Action"
                }
            }
            ShortcutItem.ACTION_ACTIVITY -> {
                val comp = actComponent.trim()
                val pkg = actPackage.trim()
                val act = actAction.trim()
                val dat = actData.trim()
                if (comp.isNotEmpty()) {
                    if (comp.contains("/")) {
                        val cn = android.content.ComponentName.unflattenFromString(comp)
                        if (cn == null || cn.packageName.isBlank() || cn.className.isBlank()) {
                            return "目标组件格式无效，请填写正确的类名并配合目标包名"
                        }
                    } else if (pkg.isEmpty()) {
                        return "已填写目标组件类名，请同时填写目标包名"
                    }
                }
                if (actUseRoot) {
                    if (comp.isEmpty() && pkg.isEmpty()) {
                        return "Root 打开模式需填写目标包名与组件类名"
                    }
                } else {
                    if (comp.isEmpty() && pkg.isEmpty() && act.isEmpty() && dat.isEmpty()) {
                        return "请至少填写目标包名/组件类名，或填写 Action / Data URI"
                    }
                    for (extra in actExtras) {
                        val k = extra.key.trim()
                        val v = extra.value.trim()
                        if (k.isEmpty() && v.isEmpty()) continue
                        if (k.isEmpty()) {
                            return "Extra 参数存在未填写 Key 的项"
                        }
                        when (extra.type) {
                            ActivityLaunchSpec.TYPE_INT -> {
                                if (v.toIntOrNull() == null) {
                                    return "Extra「$k」的值不是有效的 int 整数"
                                }
                            }
                            ActivityLaunchSpec.TYPE_LONG -> {
                                if (v.toLongOrNull() == null) {
                                    return "Extra「$k」的值不是有效的 long 长整数"
                                }
                            }
                            ActivityLaunchSpec.TYPE_FLOAT -> {
                                val f = v.toFloatOrNull()
                                if (f == null || f.isNaN() || f.isInfinite()) {
                                    return "Extra「$k」的值不是有效的 float 浮点数"
                                }
                            }
                            ActivityLaunchSpec.TYPE_BOOL -> {
                                if (!v.equals("true", ignoreCase = true) && !v.equals("false", ignoreCase = true)) {
                                    return "Extra「$k」的 bool 值必须为 true 或 false"
                                }
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    var pickAppMode by remember { mutableStateOf(PickAppMode.NONE) }
    var showActivityPicker by remember { mutableStateOf(false) }
    var showMiuixIconPicker by remember { mutableStateOf(false) }
    var showRemixIconPicker by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showIconDialog by remember { mutableStateOf(false) }
    var showTextDialog by remember { mutableStateOf(false) }

    var iconHexInput by remember {
        mutableStateOf(formatRgbHex(iconColor))
    }
    // 自定义矢量图标底垫颜色：十六进制文本框（与 RGB 分量滑条双向同步）
    var padHexInput by remember {
        mutableStateOf(formatRgbHex(glyphPadColor))
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            editScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val targetSize = 192
                        val boundsOpts = BitmapFactory.Options().apply {
                            inJustDecodeBounds = true
                        }
                        ctx.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, boundsOpts)
                        }
                        val outW = boundsOpts.outWidth
                        val outH = boundsOpts.outHeight
                        if (outW <= 0 || outH <= 0) {
                            return@runCatching null
                        }
                        val minRawEdge = kotlin.math.min(outW, outH)
                        var sampleSize = 1
                        while (minRawEdge / (sampleSize * 2) >= targetSize) {
                            sampleSize *= 2
                        }
                        val decodeOpts = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        val rawBmp = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, decodeOpts)
                        } ?: return@runCatching null
                        if (rawBmp.width <= 0 || rawBmp.height <= 0) {
                            rawBmp.recycle()
                            return@runCatching null
                        }
                        val srcW = rawBmp.width
                        val srcH = rawBmp.height
                        val minEdge = kotlin.math.min(srcW, srcH)
                        val cropX = (srcW - minEdge) / 2
                        val cropY = (srcH - minEdge) / 2
                        val cropped = Bitmap.createBitmap(rawBmp, cropX, cropY, minEdge, minEdge)
                        if (cropped !== rawBmp) {
                            rawBmp.recycle()
                        }
                        val scaled = if (minEdge != targetSize) {
                            Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
                        } else {
                            cropped
                        }
                        if (scaled !== cropped) {
                            cropped.recycle()
                        }
                        val bos = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.PNG, 100, bos)
                        scaled.recycle()
                        Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                    }
                }
                result.onSuccess { b64 ->
                    if (b64 != null) {
                        iconPackage = "${IconGlyphFactory.CUSTOM_IMAGE_PREFIX}$b64"
                        iconGlyph = ""
                        Toast.makeText(ctx, "已成功导入本地自定义图标", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "无法解析所选图片文件", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { e ->
                    Toast.makeText(ctx, "导入图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 以最近一次保存为基准判断是否发生未保存改动
    var savedBaseline by remember { mutableStateOf(initialItem) }
    val isModified = remember(title, subtitle, actionType, actionPayload, iconPackage, iconGlyph, iconColor, glyphPadEnabled, glyphPadColor, glyphPadAlpha, appIconCropMode, enabled, pickedUser, shellAsRoot, actAction, actData, actComponent, actPackage, actExtras, actNewTask, actUseRoot, savedBaseline, followGlobalHintStyle, hintTextColor, hintTextAlpha, hintTextColorSub, hintTextAlphaSub, hintTextShadow, hintTextStroke, hintTextWeight, hintTextLetterSpacing, showHintTitle, showHintSubtitle, childrenRev) {
        val currentDirectPayload = if (actionType == ShortcutItem.ACTION_INTENT_URI) {
            ShortcutItem.syncUserMarker(actionPayload.trim(), pickedUser)
        } else {
            actionPayload.trim()
        }
        val baselineDirectPayload = if (savedBaseline.actionType == ShortcutItem.ACTION_INTENT_URI) {
            ShortcutItem.syncUserMarker(savedBaseline.actionPayload.trim(), savedBaseline.userId)
        } else {
            savedBaseline.actionPayload.trim()
        }
        title != savedBaseline.title ||
        subtitle != savedBaseline.subtitle ||
        actionType != savedBaseline.actionType ||
        (actionType != ShortcutItem.ACTION_FOLDER &&
            actionType != ShortcutItem.ACTION_ACTIVITY &&
            currentDirectPayload != baselineDirectPayload) ||
        iconPackage != savedBaseline.iconPackage ||
        iconGlyph != savedBaseline.iconGlyph ||
        iconColor != normalizeOpaqueColor(savedBaseline.tintColor, 0xFFFFFFFF.toInt()) ||
        glyphPadEnabled != savedBaseline.glyphPadEnabled ||
        glyphPadColor != normalizeOpaqueColor(savedBaseline.glyphPadColor, 0xFF2A82E4.toInt()) ||
        Math.round(glyphPadAlpha * 100f) != Math.round(ShortcutItem.clampPadAlpha(savedBaseline.glyphPadAlpha) * 100f) ||
        appIconCropMode != (if (savedBaseline.appIconCropMode > 0) savedBaseline.appIconCropMode else HyperOpenConfig.CROP_ADAPTIVE_EXPAND) ||
        enabled != savedBaseline.enabled ||
        pickedUser != savedBaseline.userId ||
        shellAsRoot != savedBaseline.shellUseRoot ||
        followGlobalHintStyle != savedBaseline.followGlobalHintStyle ||
        hintTextColor != savedBaseline.hintTextColor ||
        hintTextAlpha != savedBaseline.hintTextAlpha ||
        hintTextColorSub != savedBaseline.hintTextColorSub ||
        hintTextAlphaSub != savedBaseline.hintTextAlphaSub ||
        hintTextShadow.toInt() != savedBaseline.hintTextShadow ||
        Math.round(hintTextStroke) != savedBaseline.hintTextStroke ||
        hintTextWeight != savedBaseline.hintTextWeight ||
        Math.round(hintTextLetterSpacing * 2f) != Math.round(savedBaseline.hintTextLetterSpacing * 2f) ||
        showHintTitle != savedBaseline.showHintTitle ||
        showHintSubtitle != savedBaseline.showHintSubtitle ||
        (actionType == ShortcutItem.ACTION_ACTIVITY &&
            buildActPayload() != ActivityLaunchSpec.fromJson(savedBaseline.actionPayload).toJson()) ||
        // FOLDER 归一化序列化后对比，避免 JSON 字段顺序差异误报
        (actionType == ShortcutItem.ACTION_FOLDER &&
            HyperOpenConfig.serializeShortcutsJson(folderChildren.toList()) !=
                HyperOpenConfig.serializeShortcutsJson(savedBaseline.parseFolderChildren()))
    }

    // 响应顶部返回键或系统返回手势（记录初始 trigger，只有在当前页面内新发生点击时才响应）
    var lastHandledTrigger by remember { mutableIntStateOf(backTrigger) }
    LaunchedEffect(backTrigger) {
        if (backTrigger > lastHandledTrigger) {
            lastHandledTrigger = backTrigger
            if (isModified || isNew) {
                showUnsavedDialog = true
            } else {
                onExitWithoutSave()
            }
        }
    }

    // 实时图标预览与是否为应用图标判定
    val vectorIcon = remember(iconPackage, iconGlyph) {
        if (iconPackage.isBlank()) {
            if (RemixIconRegistry.isRemixIcon(iconGlyph)) {
                RemixIconRegistry.find(iconGlyph)
            } else {
                MiuixIconRegistry.find(iconGlyph)
            }
        } else null
    }
    val rawAppIconDrawable = remember(iconPackage, iconGlyph, actionType, actionPayload) {
        if (vectorIcon != null) {
            null
        } else {
            IconGlyphFactory.resolveRawAppIcon(ctx, iconPackage, iconGlyph, actionType, actionPayload)
        }
    }
    val isAppIcon = rawAppIconDrawable != null

    val previewItem = remember(
        initialItem, title, subtitle, actionType, actionPayload,
        iconPackage, iconGlyph, iconColor, appIconCropMode, glyphPadEnabled, glyphPadColor, glyphPadAlpha,
        childrenRev,
    ) {
        initialItem.copy().apply {
            this.title = title.trim().ifBlank { "快捷方式" }
            this.subtitle = subtitle.trim()
            this.actionType = actionType
            this.actionPayload = when {
                actionType == ShortcutItem.ACTION_ACTIVITY -> buildActPayload()
                actionType == ShortcutItem.ACTION_FOLDER -> HyperOpenConfig.serializeShortcutsJson(folderChildren.toList())
                else -> actionPayload.trim()
            }
            this.iconPackage = iconPackage.trim()
            this.iconGlyph = iconGlyph.trim()
            this.tintColor = iconColor
            this.appIconCropMode = appIconCropMode
            this.glyphPadEnabled = glyphPadEnabled
            this.glyphPadColor = glyphPadColor
            this.glyphPadAlpha = ShortcutItem.clampPadAlpha(glyphPadAlpha)
        }
    }

    val actionOptions = remember(allowFolderAction) {
        buildList {
            add(
                ShortcutItem.ACTION_XIAOAI to DropdownItem(
                    text = "唤醒小爱 (XIAOAI)",
                    summary = "直接唤醒 HyperOS 小爱语音助手",
                )
            )
            add(
                ShortcutItem.ACTION_MUTE to DropdownItem(
                    text = "静音模式 (MUTE)",
                    summary = "快速切换系统全局静音与响铃模式",
                )
            )
            add(
                ShortcutItem.ACTION_DND to DropdownItem(
                    text = "勿扰模式 (DND)",
                    summary = "快速开启或退出静音防打扰模式",
                )
            )
            add(
                ShortcutItem.ACTION_FLASHLIGHT to DropdownItem(
                    text = "开关手电筒 (FLASHLIGHT)",
                    summary = "直接切换手机后置 LED 手电筒",
                )
            )
            add(
                ShortcutItem.ACTION_CAMERA to DropdownItem(
                    text = "街拍相机 (CAMERA)",
                    summary = "极速启动原生系统相机抓拍",
                )
            )
            if (allowFolderAction) {
                add(
                    ShortcutItem.ACTION_FOLDER to DropdownItem(
                        text = "文件夹 / 聚合分组 (FOLDER)",
                        summary = "手指滑到该气泡上悬停就地展开多项子快捷方式，兼顾面板简洁与大容量",
                    )
                )
            }
            add(
                ShortcutItem.ACTION_APP to DropdownItem(
                    text = "打开应用 (APP)",
                    summary = "启动手机安装的目标应用程序",
                )
            )
            add(
                ShortcutItem.ACTION_INTENT_URI to DropdownItem(
                    text = "深度链接 / Intent (INTENT_URI)",
                    summary = "调起扫一扫、付款码等特定 Intent URI",
                )
            )
            add(
                ShortcutItem.ACTION_ACTIVITY to DropdownItem(
                    text = "启动 Activity (ACTIVITY)",
                    summary = "结构化启动任意 Activity",
                )
            )
            add(
                ShortcutItem.ACTION_SHELL to DropdownItem(
                    text = "Shell 指令 (SHELL)",
                    summary = "执行终端 Shell 脚本命令",
                )
            )
            add(
                ShortcutItem.ACTION_BROADCAST to DropdownItem(
                    text = "发送广播 (BROADCAST)",
                    summary = "向系统分发广播 Action",
                )
            )
        }
    }
    val actionDropdownItems = remember(actionOptions) { actionOptions.map { it.second } }
    val selectedActionIdx = actionOptions.indexOfFirst { it.first == actionType }.coerceAtLeast(0)

    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .scrollEndHaptic(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 预览卡片
        item(key = "preview_card") {
            Box(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier.clickable { showIconDialog = true },
                            contentAlignment = Alignment.TopEnd,
                        ) {
                            ShortcutBubbleIcon(
                                item = previewItem,
                                size = 64.dp,
                            )
                            EditBadge()
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.clickable { showTextDialog = true },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = title.ifBlank { "快捷方式名称" },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            EditBadge()
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                text = if (isNew) "确认添加" else "保存修改",
                                onClick = {
                                    val err = validateActionInput()
                                    if (err != null) {
                                        Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                        return@TextButton
                                    }
                                    val newItem = buildSavedItem()
                                    if (isNew) {
                                        // 新建：保存后退出编辑器，回到快捷方式列表
                                        onSave(newItem, true)
                                    } else {
                                        // 编辑：保存后留在编辑界面继续调整（不自动退出）
                                        savedBaseline = newItem
                                        onSave(newItem, false)
                                    }
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                            TextButton(
                                text = "启动测试",
                                onClick = {
                                    if (actionType == ShortcutItem.ACTION_FOLDER) {
                                        Toast.makeText(ctx, "聚合文件夹在锁屏悬停展开子项，不支持直接启动测试", Toast.LENGTH_SHORT).show()
                                        return@TextButton
                                    }
                                    val err = validateActionInput()
                                    if (err != null) {
                                        Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                        return@TextButton
                                    }
                                    val testItem = initialItem.copy().apply {
                                        this.title = title.trim().ifBlank { "测试快捷方式" }
                                        this.actionType = actionType
                                        this.actionPayload = when {
                                            actionType == ShortcutItem.ACTION_ACTIVITY -> buildActPayload()
                                            actionType == ShortcutItem.ACTION_FOLDER -> HyperOpenConfig.serializeShortcutsJson(folderChildren.toList())
                                            else -> actionPayload.trim()
                                        }
                                    }
                                    testItem.userId = pickedUser
                                    testItem.shellUseRoot = shellAsRoot
                                    if (testItem.actionType == ShortcutItem.ACTION_INTENT_URI) {
                                        // 与保存一致：URI 同步写回用户标记，测试的就是最终生效的 payload
                                        testItem.actionPayload = ShortcutItem.syncUserMarker(testItem.actionPayload, pickedUser)
                                    }
                                    testItem.executeAsync(
                                        ctx,
                                        io.github.qmryqmm.hyperopen.log.ShortcutLaunchLogStore.SOURCE_EDIT_TEST,
                                    )
                                },
                            )
                            if (!isNew) {
                                TextButton(
                                    text = "删除此项",
                                    onClick = {
                                        showDeleteDialog = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 启动选项类型选择
        item(key = "action_type_title") {
            CollapsibleSectionTitle(
                title = "启动选项与执行动作",
                expanded = isOpen("action_type"),
                summary = actionOptions[selectedActionIdx].second.text,
            ) { toggle("action_type") }
        }
        if (isOpen("action_type")) {
            item(key = "action_type_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    OverlaySpinnerPreference(
                        title = "执行动作类型",
                        summary = actionOptions[selectedActionIdx].second.summary,
                        items = actionDropdownItems,
                        selectedIndex = selectedActionIdx,
                        dialogButtonString = "取消",
                        onSelectedIndexChange = { actionType = actionOptions[it].first },
                    )
                }
            }
        }

        // 启动用户选择（0=主空间，>0 跨用户启动）
        if (actionType == ShortcutItem.ACTION_APP || actionType == ShortcutItem.ACTION_INTENT_URI ||
            actionType == ShortcutItem.ACTION_ACTIVITY) {
            item(key = "target_user_title") {
                CollapsibleSectionTitle("启动用户（应用双开 / 分身）", isOpen("target_user")) { toggle("target_user") }
            }
            if (isOpen("target_user")) {
                item(key = "target_user_card") {
                    val targetPkg = AndroidUserHelper.resolveTargetPackageFromShortcut(
                        actionType = actionType,
                        actionPayload = actionPayload,
                        actPackage = actPackage,
                        actComponent = actComponent,
                    )
                    TargetUserPickerCard(
                        userOptions = userOptions,
                        pickedUser = pickedUser,
                        customUserMode = customUserMode,
                        customUserText = customUserText,
                        targetPackage = targetPkg,
                        onSelectPresetUser = { uid ->
                            customUserMode = false
                            customUserText = ""
                            pickedUser = uid
                        },
                        onSelectCustomMode = {
                            customUserMode = true
                            pickedUser = customUserText.trim().toIntOrNull()?.takeIf { it in 1..9999 } ?: 0
                        },
                        onCustomTextChange = { text ->
                            val filtered = text.filter { it.isDigit() }.take(4)
                            customUserText = filtered
                            pickedUser = filtered.toIntOrNull()?.takeIf { it in 1..9999 } ?: 0
                        },
                    )
                }
            }
        }

        // 动作参数详情填写
        val isNoPayloadAction = actionType == ShortcutItem.ACTION_FLASHLIGHT ||
            actionType == ShortcutItem.ACTION_XIAOAI ||
            actionType == ShortcutItem.ACTION_MUTE ||
            actionType == ShortcutItem.ACTION_DND ||
            actionType == ShortcutItem.ACTION_CAMERA

        if (!isNoPayloadAction) {
            item(key = "payload_title") {
                CollapsibleSectionTitle(
                    if (actionType == ShortcutItem.ACTION_FOLDER) "子快捷方式列表" else "动作参数详情 (Payload)",
                    isOpen("payload"),
                ) { toggle("payload") }
            }
            if (isOpen("payload")) {
            item(key = "payload_card") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    if (actionType == ShortcutItem.ACTION_ACTIVITY) {
                        // 结构化「启动 Activity」编辑器
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Column {
                                TextField(
                                    value = actComponent,
                                    onValueChange = { actComponent = it },
                                    label = "目标组件（仅类名，可留空）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                TextField(
                                    value = actPackage,
                                    onValueChange = { actPackage = it },
                                    label = "目标包名（组件填类名时需配合填写，也可单独按包名启动，可选）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                TextButton(
                                    text = "从已安装应用选取活动",
                                    onClick = { showActivityPicker = true },
                                    modifier = Modifier.align(Alignment.End),
                                )
                                if (!actUseRoot) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "附加 Action（点预设快速填入，或在下方自定义）",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                ) {
                                    listOf(
                                        "无" to "",
                                        "MAIN" to "android.intent.action.MAIN",
                                        "VIEW" to "android.intent.action.VIEW",
                                        "DIAL" to "android.intent.action.DIAL",
                                        "SEND" to "android.intent.action.SEND",
                                        "EDIT" to "android.intent.action.EDIT",
                                        "PICK" to "android.intent.action.PICK",
                                        "SEARCH" to "android.intent.action.SEARCH",
                                        "SETTINGS" to "android.settings.SETTINGS",
                                    ).forEach { (label, value) ->
                                        TextButton(text = label, onClick = { actAction = value })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                TextField(
                                    value = actAction,
                                    onValueChange = { actAction = it },
                                    label = "自定义 Action 字符串（可留空）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(8.dp))
                                TextField(
                                    value = actData,
                                    onValueChange = { actData = it },
                                    label = "附加 Data URI（可选，例如 https:// / tel: / weixin://）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "附加 Extra（点类型按钮切换 string/int/long/bool/float）",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Spacer(Modifier.height(6.dp))
                                actExtras.forEachIndexed { i, e ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        TextField(
                                            value = e.key,
                                            onValueChange = { v -> actExtras = actExtras.toMutableList().also { it[i] = e.copy(key = v) } },
                                            label = "Key",
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            text = e.type,
                                            onClick = { actExtras = actExtras.toMutableList().also { it[i] = e.copy(type = nextExtraType(e.type)) } },
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        )
                                        TextField(
                                            value = e.value,
                                            onValueChange = { v -> actExtras = actExtras.toMutableList().also { it[i] = e.copy(value = v) } },
                                            label = "Value",
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            text = "✕",
                                            onClick = { actExtras = actExtras.toMutableList().also { it.removeAt(i) } },
                                        )
                                    }
                                }
                                TextButton(
                                    text = "＋ 添加 Extra",
                                    onClick = { actExtras = actExtras + ActivityExtraRow() },
                                )
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SwitchPreference(
                            title = "使用 Root 打开（su）",
                            summary = "经 root（桥接 su）执行 am start -n 拉起，可绕过组件未导出/权限限制，并支持与「启动用户」组合",
                            checked = actUseRoot,
                            onCheckedChange = { actUseRoot = it },
                        )
                        if (actUseRoot) {
                            Text(
                                text = "Root 模式仅使用 目标组件 / 目标包名（am start -n），Action / Data / Extra / NEW_TASK 不参与执行（已填写内容会保留）",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        } else {
                            SwitchPreference(
                                title = "Intent.FLAG_ACTIVITY_NEW_TASK",
                                summary = "在新任务栈中启动 Activity（从指纹面板/SystemUI 启动时通常必须开启）",
                                checked = actNewTask,
                                onCheckedChange = { actNewTask = it },
                            )
                        }
                    } else if (actionType == ShortcutItem.ACTION_FOLDER) {
                        // FOLDER 子快捷方式卡片列表编辑器
                        FolderChildrenEditor(
                            children = folderChildren,
                            existingShortcuts = existingShortcuts.filter { it.id != initialItem.id },
                            onEditChild = { child -> onEditChild?.invoke(buildSavedItem(), child) },
                            onChanged = { childrenRev++ },
                        )
                    } else {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Column {
                            val payloadSingleLine = actionType == ShortcutItem.ACTION_APP || actionType == ShortcutItem.ACTION_BROADCAST
                            // 以 singleLine 作为 key，避免单行/多行切换时 TextField 恢复错配滚动状态闪退
                            key(payloadSingleLine) {
                                TextField(
                                    value = actionPayload,
                                    onValueChange = { actionPayload = it },
                                    label = when (actionType) {
                                        ShortcutItem.ACTION_APP -> "应用包名（例如 com.tencent.mm）"
                                        ShortcutItem.ACTION_INTENT_URI -> "Intent URI 字符串"
                                        ShortcutItem.ACTION_FOLDER -> "子快捷方式 JSON 数据（由预设或批量添加生成）"
                                        ShortcutItem.ACTION_SHELL -> "Shell 脚本命令"
                                        ShortcutItem.ACTION_BROADCAST -> "广播 Action"
                                        else -> "参数详情"
                                    },
                                    singleLine = payloadSingleLine,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (actionType == ShortcutItem.ACTION_APP) {
                                Spacer(Modifier.height(8.dp))
                                TextButton(
                                    text = "从已安装应用选取",
                                    onClick = {
                                        pickAppMode = PickAppMode.PAYLOAD
                                    },
                                    modifier = Modifier.align(Alignment.End),
                                )
                            }
                        }
                    }
                    if (actionType == ShortcutItem.ACTION_SHELL) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        SwitchPreference(
                            title = "以 Root 权限执行（su）",
                            summary = "开启后命令经 su 以 root 身份执行，可写受保护的系统设置；关闭则以普通 shell 身份执行",
                            checked = shellAsRoot,
                            onCheckedChange = { shellAsRoot = it },
                        )
                    }
                    }
                }
            }
            }
        }
        item { Spacer(Modifier.height(30.dp)) }
    }

    // 应用选择弹窗（区分选启动应用与仅选图标来源）
    if (pickAppMode != PickAppMode.NONE) {
        val currentPickMode = pickAppMode
        AppListPickerDialog(
            onDismiss = { pickAppMode = PickAppMode.NONE },
            includeSecondaryUsers = (currentPickMode == PickAppMode.PAYLOAD),
            onSelectApp = { pkg, appName, selectedUserId ->
                when (currentPickMode) {
                    PickAppMode.PAYLOAD -> {
                        actionPayload = pkg
                        pickedUser = selectedUserId
                        customUserMode = false
                        customUserText = ""
                        if (title.isBlank() || title == "新快捷方式" || title == "新子快捷方式") {
                            title = appName
                        }
                        if (!IconGlyphFactory.isCustomImage(iconPackage)) {
                            iconPackage = pkg
                            iconGlyph = ""
                        }
                    }
                    PickAppMode.ICON -> {
                        iconPackage = pkg
                        iconGlyph = ""
                    }
                    PickAppMode.NONE -> {}
                }
                pickAppMode = PickAppMode.NONE
            },
        )
    }

    // Activity 选择弹窗
    if (showActivityPicker) {
        ActivityPickerDialog(
            onDismiss = { showActivityPicker = false },
            onPick = { pkg, cls, appName, selectedUserId ->
                actComponent = cls
                actPackage = pkg
                pickedUser = selectedUserId
                customUserMode = false
                customUserText = ""
                if (title.isBlank() || title == "新快捷方式") {
                    title = appName
                }
                iconPackage = pkg
                iconGlyph = ""
                showActivityPicker = false
            },
        )
    }

    // Miuix 图标选择弹窗
    if (showMiuixIconPicker) {
        MiuixIconPickerDialog(
            currentIconWithWeight = iconGlyph,
            onDismiss = { showMiuixIconPicker = false },
            onSelectIcon = { glyphKey ->
                iconGlyph = glyphKey
                iconPackage = ""
                showMiuixIconPicker = false
            },
        )
    }

    // Remix Icon 图标选择弹窗
    if (showRemixIconPicker) {
        RemixIconPickerDialog(
            currentIconKey = iconGlyph,
            onDismiss = { showRemixIconPicker = false },
            onSelectIcon = { glyphKey ->
                iconGlyph = glyphKey
                iconPackage = ""
                showRemixIconPicker = false
            },
        )
    }

    // 删除二次确认弹窗
    if (showDeleteDialog) {
        Dialog(
            onDismissRequest = { showDeleteDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .padding(vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                ) {
                    Text(
                        text = "确认删除",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "确定要删除「${title.trim().ifBlank { "快捷方式" }}」吗？此操作不可撤销。",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(22.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "取消",
                            onClick = { showDeleteDialog = false },
                        )
                        Spacer(Modifier.width(10.dp))
                        TextButton(
                            text = "删除",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = {
                                showDeleteDialog = false
                                onDelete(initialItem)
                            },
                        )
                    }
                }
            }
        }
    }

    // 退出时未保存确认弹窗
    if (showUnsavedDialog) {
        Dialog(
            onDismissRequest = { showUnsavedDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .padding(vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                ) {
                    Text(
                        text = "保存修改？",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (isNew) "您刚刚创建的快捷方式尚未保存，是否保存并生效？" else "当前快捷方式的参数已发生更改，退出前是否保存？",
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(22.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "放弃",
                            onClick = {
                                showUnsavedDialog = false
                                onExitWithoutSave()
                            },
                        )
                        Spacer(Modifier.width(10.dp))
                        TextButton(
                            text = "保存并退出",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            onClick = {
                                val err = validateActionInput()
                                if (err != null) {
                                    showUnsavedDialog = false
                                    Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                                    return@TextButton
                                }
                                showUnsavedDialog = false
                                // 保存并退出：共用 buildSavedItem()（含 userId/shellUseRoot/ACTIVITY payload/URI 标记同步）
                                onSave(buildSavedItem(), true)
                            },
                        )
                    }
                }
            }
        }
    }

    // 图标设置浮窗
    if (showIconDialog) {
        Dialog(
            onDismissRequest = { showIconDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .imePadding()
                    .padding(vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                ) {
                    Text(
                        text = "图标设置",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    // 实时预览圆
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ShortcutBubbleIcon(
                            item = previewItem,
                            size = 64.dp,
                        )
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 图标来源
                        item(key = "icon_dialog_source") {
                            ArrowPreference(
                                title = "上传本地自定义图片",
                                summary = if (IconGlyphFactory.isCustomImage(iconPackage)) "已使用本地上传的自定义图片" else "从相册或文件管理器选择本地图片作为图标",
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Add,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                },
                                onClick = { imagePickerLauncher.launch("image/*") },
                            )
                            ArrowPreference(
                                title = "选择系统/应用图标",
                                summary = when {
                                    IconGlyphFactory.isCustomImage(iconPackage) -> "未选择"
                                    iconPackage.isNotBlank() -> "当前选择：$iconPackage"
                                    else -> "未选择"
                                },
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Photos,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                },
                                onClick = { pickAppMode = PickAppMode.ICON },
                            )
                            ArrowPreference(
                                title = "选择 Remix Icon 快捷图标(推荐)",
                                summary = if (iconPackage.isBlank() && iconGlyph.isNotBlank() && RemixIconRegistry.isRemixIcon(iconGlyph)) {
                                    val meta = RemixIconRegistry.findMeta(iconGlyph)
                                    "当前选择：${meta?.desc ?: iconGlyph} (${meta?.rawName ?: iconGlyph})"
                                } else "未选择",
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Tune,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                },
                                onClick = { showRemixIconPicker = true },
                            )
                            ArrowPreference(
                                title = "选择 Miuix 矢量图标",
                                summary = if (iconPackage.isBlank() && iconGlyph.isNotBlank() && !RemixIconRegistry.isRemixIcon(iconGlyph) && vectorIcon != null) "当前选择：$iconGlyph" else "未选择",
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Scan,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                },
                                onClick = { showMiuixIconPicker = true },
                            )
                            if (iconPackage.isNotBlank() || iconGlyph.isNotBlank()) {
                                BasicComponent(
                                    title = "清除自定义图标",
                                    summary = "恢复跟随启动应用或默认符号",
                                    onClick = {
                                        iconPackage = ""
                                        iconGlyph = ""
                                    },
                                )
                            }
                        }

                        // 应用图标形状方案（仅应用图标）
                        if (isAppIcon) {
                            item(key = "icon_dialog_crop") {
                                RadioButtonPreference(
                                    title = "自适应外扩满铺",
                                    summary = "分离前景与背景图层并外扩满铺正圆，彻底消除直角白边",
                                    selected = appIconCropMode == HyperOpenConfig.CROP_ADAPTIVE_EXPAND,
                                    onClick = { appIconCropMode = HyperOpenConfig.CROP_ADAPTIVE_EXPAND },
                                )
                                RadioButtonPreference(
                                    title = "标准抗锯齿圆形裁切",
                                    summary = "对完整渲染图标直接进行正圆形 BitmapShader 裁切",
                                    selected = appIconCropMode == HyperOpenConfig.CROP_BITMAP_CIRCLE,
                                    onClick = { appIconCropMode = HyperOpenConfig.CROP_BITMAP_CIRCLE },
                                )
                            }
                        }

                        // 矢量图标前景与底垫独立设置
                        if (!isAppIcon) {
                            item(key = "icon_dialog_style_tabs") {
                                Column {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                    TabRow(
                                        tabs = listOf("图标颜色", "图标底垫"),
                                        selectedTabIndex = iconStyleTab,
                                        onTabSelected = { iconStyleTab = it },
                                        colors = TabRowDefaults.tabRowColors(backgroundColor = Color.Transparent),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            if (iconStyleTab == 0) {
                                item(key = "icon_dialog_icon_color") {
                                    VectorColorEditorSection(
                                        sectionLabel = "矢量图标颜色",
                                        color = iconColor,
                                        hexInput = iconHexInput,
                                        hexLabel = "图标颜色 (#RRGGBB)",
                                        channelPrefix = "图标",
                                        colorSummaryTarget = "矢量图标颜色",
                                        showCustomStar = false,
                                        onColorChange = { iconColor = it },
                                        onHexInputChange = { iconHexInput = it },
                                    )
                                }
                            } else {
                                item(key = "icon_dialog_pad") {
                                    Column {
                                        SwitchPreference(
                                            title = "启用此图标圆形底垫",
                                            summary = "为当前矢量图标添加独立纯色底板",
                                            checked = glyphPadEnabled,
                                            onCheckedChange = { glyphPadEnabled = it },
                                        )

                                        if (glyphPadEnabled) {
                                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                                            val clampedPadAlpha = glyphPadAlpha.coerceIn(
                                                ShortcutItem.MIN_GLYPH_PAD_ALPHA, 1f
                                            )
                                            SliderPreference(
                                                title = "底垫不透明度",
                                                summary = "调节底垫的不透明程度（100% 为饱满纯色，低值呈微透效果）",
                                                valueText = "${Math.round(clampedPadAlpha * 100)}%",
                                                value = clampedPadAlpha,
                                                valueRange = ShortcutItem.MIN_GLYPH_PAD_ALPHA..1f,
                                                hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                                showKeyPoints = true,
                                                keyPoints = listOf(0.25f, 0.5f, ShortcutItem.DEFAULT_GLYPH_PAD_ALPHA, 1f),
                                                onValueChange = {
                                                    glyphPadAlpha = (Math.round(it * 20f) / 20f)
                                                        .coerceIn(ShortcutItem.MIN_GLYPH_PAD_ALPHA, 1f)
                                                },
                                            )

                                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                                            VectorColorEditorSection(
                                                sectionLabel = "底垫颜色",
                                                color = glyphPadColor,
                                                hexInput = padHexInput,
                                                hexLabel = "底垫颜色 (#RRGGBB)",
                                                channelPrefix = "",
                                                colorSummaryTarget = "底垫颜色",
                                                showCustomStar = true,
                                                onColorChange = { glyphPadColor = it },
                                                onHexInputChange = { padHexInput = it },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "完成",
                            onClick = { showIconDialog = false },
                        )
                    }
                }
            }
        }
    }

    // 文字与提示样式浮窗
    if (showTextDialog) {
        Dialog(
            onDismissRequest = { showTextDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .imePadding()
                    .padding(vertical = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                ) {
                    Text(
                        text = "文字与提示",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // 实时预览胶囊（样式回退链与真机一致）
                        item(key = "text_dialog_preview") {
                            val previewDensity = androidx.compose.ui.platform.LocalDensity.current.density
                            val globalCfg = remember(ctx) { HyperOpenConfig.loadFromApp(ctx) }

                            val previewTitleBase = Color(
                                if (followGlobalHintStyle) previewItem.resolveHintTitleColor(globalCfg)
                                else if (hintTextColor != 0) hintTextColor else previewItem.resolveIconPrimaryColor()
                            )
                            val previewTitleAlpha = if (followGlobalHintStyle) 1.0f else hintTextAlpha.coerceIn(0.05f, 1f)
                            val previewSubAlphaEffective = previewTitleAlpha * 0.82f
                            val previewSubBase = Color(
                                if (followGlobalHintStyle) previewItem.resolveHintSubtitleColor(globalCfg)
                                else if (hintTextColorSub != 0) hintTextColorSub else (if (hintTextColor != 0) hintTextColor else previewItem.resolveIconPrimaryColor())
                            )
                            val previewSubAlpha =
                                if (followGlobalHintStyle) 0.82f
                                else if (hintTextAlphaSub >= 0f) hintTextAlphaSub.coerceIn(0.05f, 1f) else previewSubAlphaEffective

                            val effectiveShadow = if (followGlobalHintStyle) globalCfg.defaultHintTextShadow.toFloat() else hintTextShadow
                            val previewShadow = if (effectiveShadow >= 0.5f) {
                                Shadow(
                                    color = Color(0x99000000),
                                    blurRadius = effectiveShadow / 20f * 4f * previewDensity,
                                )
                            } else null

                            val effectiveWeight = if (followGlobalHintStyle) globalCfg.defaultHintTextWeight else hintTextWeight
                            val previewWeight = when (effectiveWeight) {
                                0 -> FontWeight.Light
                                2 -> FontWeight.Medium
                                3 -> FontWeight.Bold
                                else -> FontWeight.Normal
                            }

                            val effectiveSpacing = if (followGlobalHintStyle) globalCfg.defaultHintTextLetterSpacing else hintTextLetterSpacing
                            val effectiveShowTitle = if (followGlobalHintStyle) globalCfg.defaultShowHintTitle else showHintTitle
                            val effectiveShowSubtitle = if (followGlobalHintStyle) globalCfg.defaultShowHintSubtitle else showHintSubtitle

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x33FFFFFF))
                                        .padding(horizontal = 18.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    if (effectiveShowTitle) {
                                        Text(
                                            text = title.trim().ifBlank { "快捷方式" },
                                            fontSize = 15.sp,
                                            fontWeight = previewWeight,
                                            letterSpacing = (15f * effectiveSpacing * 0.05f).sp,
                                            color = previewTitleBase.copy(alpha = previewTitleBase.alpha * previewTitleAlpha),
                                            style = TextStyle(shadow = previewShadow),
                                        )
                                    }
                                    if (effectiveShowSubtitle) {
                                        Text(
                                            text = subtitle.trim().ifEmpty { "移至目标图标后松手直接打开" },
                                            fontSize = 11.sp,
                                            letterSpacing = (11f * effectiveSpacing * 0.05f).sp,
                                            color = previewSubBase.copy(alpha = previewSubBase.alpha * previewSubAlpha),
                                            style = TextStyle(shadow = previewShadow),
                                        )
                                    }
                                }
                            }
                        }

                        // 标题 / 副标题内容
                        item(key = "text_dialog_title") {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                TextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    label = "快捷方式标题",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        item(key = "text_dialog_subtitle") {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                TextField(
                                    value = subtitle,
                                    onValueChange = { subtitle = it },
                                    label = "副标题 / 功能描述（可选）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        item(key = "text_dialog_follow_global") {
                            SwitchPreference(
                                title = "提示文字样式跟随全局配置",
                                summary = "开启后文字显隐、描边、投影柔光、字重、字间距与颜色均统一跟随全局设置，避免重复调整",
                                checked = followGlobalHintStyle,
                                onCheckedChange = { followGlobalHintStyle = it },
                            )
                        }

                        if (!followGlobalHintStyle) {
                            item(key = "text_dialog_content") {
                                Column {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                    Text(
                                        text = "文字内容",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                                    )
                                    SwitchPreference(
                                        title = "显示提示标题",
                                        summary = "选中图标时胶囊内显示主标题（快捷方式标题）",
                                        checked = showHintTitle,
                                        onCheckedChange = { showHintTitle = it },
                                    )
                                    SwitchPreference(
                                        title = "显示提示副标题",
                                        summary = "选中图标时胶囊内显示副标题描述",
                                        checked = showHintSubtitle,
                                        onCheckedChange = { showHintSubtitle = it },
                                    )
                                }
                            }

                            item(key = "text_dialog_color") {
                                Column {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                    Text(
                                        text = "颜色与透明度",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                                    )
                                    SwitchPreference(
                                        title = "标题颜色跟随图标底色（推荐）",
                                        summary = "开启 = 智能提取该图标底垫色或主题色，关闭可自定义单项覆盖色",
                                        checked = hintTextColor == 0,
                                        onCheckedChange = { follow ->
                                            hintTextColor = if (follow) 0
                                            else parseHexColor(hintHexInput) ?: (previewItem.resolveIconPrimaryColor() or 0xFF000000.toInt())
                                        },
                                    )
                                    if (hintTextColor != 0) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(hintTextColor)),
                                            )
                                            TextField(
                                                value = hintHexInput,
                                                onValueChange = { s ->
                                                    hintHexInput = s
                                                    parseHexColor(s)?.let { hintTextColor = it }
                                                },
                                                label = "标题颜色 十六进制 (#RRGGBB)",
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        SliderPreference(
                                            title = "标题红色分量",
                                            summary = "提示标题颜色的红色通道 (R)",
                                            valueText = "${(hintTextColor shr 16) and 0xFF}",
                                            value = ((hintTextColor shr 16) and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { r ->
                                                hintTextColor = composePadColor(r.toInt(), (hintTextColor shr 8) and 0xFF, hintTextColor and 0xFF)
                                                hintHexInput = String.format("#%06X", hintTextColor and 0xFFFFFF)
                                            },
                                        )
                                        SliderPreference(
                                            title = "绿色分量",
                                            summary = "提示标题颜色的绿色通道 (G)",
                                            valueText = "${(hintTextColor shr 8) and 0xFF}",
                                            value = ((hintTextColor shr 8) and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { g ->
                                                hintTextColor = composePadColor((hintTextColor shr 16) and 0xFF, g.toInt(), hintTextColor and 0xFF)
                                                hintHexInput = String.format("#%06X", hintTextColor and 0xFFFFFF)
                                            },
                                        )
                                        SliderPreference(
                                            title = "蓝色分量",
                                            summary = "提示标题颜色的蓝色通道 (B)",
                                            valueText = "${hintTextColor and 0xFF}",
                                            value = (hintTextColor and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { b ->
                                                hintTextColor = composePadColor((hintTextColor shr 16) and 0xFF, (hintTextColor shr 8) and 0xFF, b.toInt())
                                                hintHexInput = String.format("#%06X", hintTextColor and 0xFFFFFF)
                                            },
                                        )
                                    }
                                    SliderPreference(
                                        title = "标题透明度",
                                        summary = "提示标题不透明度 5%~100%",
                                        valueText = "${Math.round(hintTextAlpha.coerceIn(0.05f, 1f) * 100)}%",
                                        value = hintTextAlpha.coerceIn(0.05f, 1f),
                                        valueRange = 0.05f..1f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0.25f, 0.5f, 0.75f, 1f),
                                        onValueChange = { hintTextAlpha = (Math.round(it * 20f) / 20f).coerceIn(0.05f, 1f) },
                                    )
                                    SwitchPreference(
                                        title = "副标题颜色跟随标题",
                                        summary = "开启 = 与标题同色；关闭可自定义副标题独立颜色",
                                        checked = hintTextColorSub == 0,
                                        onCheckedChange = { follow ->
                                            hintTextColorSub = if (follow) 0
                                            else parseHexColor(hintHexSubInput)
                                                ?: (if (hintTextColor != 0) hintTextColor else previewItem.resolveIconPrimaryColor())
                                        },
                                    )
                                    if (hintTextColorSub != 0) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(hintTextColorSub)),
                                            )
                                            TextField(
                                                value = hintHexSubInput,
                                                onValueChange = { s ->
                                                    hintHexSubInput = s
                                                    parseHexColor(s)?.let { hintTextColorSub = it }
                                                },
                                                label = "副标题颜色 十六进制 (#RRGGBB)",
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        SliderPreference(
                                            title = "副标题红色分量",
                                            summary = "提示副标题颜色的红色通道 (R)",
                                            valueText = "${(hintTextColorSub shr 16) and 0xFF}",
                                            value = ((hintTextColorSub shr 16) and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { r ->
                                                hintTextColorSub = composePadColor(r.toInt(), (hintTextColorSub shr 8) and 0xFF, hintTextColorSub and 0xFF)
                                                hintHexSubInput = String.format("#%06X", hintTextColorSub and 0xFFFFFF)
                                            },
                                        )
                                        SliderPreference(
                                            title = "副标题绿色分量",
                                            summary = "提示副标题颜色的绿色通道 (G)",
                                            valueText = "${(hintTextColorSub shr 8) and 0xFF}",
                                            value = ((hintTextColorSub shr 8) and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { g ->
                                                hintTextColorSub = composePadColor((hintTextColorSub shr 16) and 0xFF, g.toInt(), hintTextColorSub and 0xFF)
                                                hintHexSubInput = String.format("#%06X", hintTextColorSub and 0xFFFFFF)
                                            },
                                        )
                                        SliderPreference(
                                            title = "副标题蓝色分量",
                                            summary = "提示副标题颜色的蓝色通道 (B)",
                                            valueText = "${hintTextColorSub and 0xFF}",
                                            value = (hintTextColorSub and 0xFF).toFloat(),
                                            valueRange = 0f..255f,
                                            onValueChange = { b ->
                                                hintTextColorSub = composePadColor((hintTextColorSub shr 16) and 0xFF, (hintTextColorSub shr 8) and 0xFF, b.toInt())
                                                hintHexSubInput = String.format("#%06X", hintTextColorSub and 0xFFFFFF)
                                            },
                                        )
                                    }
                                    SwitchPreference(
                                        title = "副标题透明度跟随标题",
                                        summary = "开启 = 标题透明度 ×82%，关闭可独立调节",
                                        checked = hintTextAlphaSub < 0f,
                                        onCheckedChange = { follow ->
                                            hintTextAlphaSub = if (follow) -1f else hintTextAlpha.coerceIn(0.05f, 1f) * 0.82f
                                        },
                                    )
                                    if (hintTextAlphaSub >= 0f) {
                                        SliderPreference(
                                            title = "副标题透明度",
                                            summary = "提示副标题不透明度 5%~100%",
                                            valueText = "${Math.round(hintTextAlphaSub.coerceIn(0.05f, 1f) * 100)}%",
                                            value = hintTextAlphaSub.coerceIn(0.05f, 1f),
                                            valueRange = 0.05f..1f,
                                            hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                            showKeyPoints = true,
                                            keyPoints = listOf(0.25f, 0.5f, 0.75f, 1f),
                                            onValueChange = { hintTextAlphaSub = (Math.round(it * 20f) / 20f).coerceIn(0.05f, 1f) },
                                        )
                                    }
                                }
                            }

                            item(key = "text_dialog_style") {
                                Column {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                    Text(
                                        text = "质感与排版",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                                    )
                                    SliderPreference(
                                        title = "文字描边",
                                        summary = "深色对比描边，任意壁纸下都清晰；1dp 步进",
                                        valueText = if (Math.round(hintTextStroke) == 0) "关闭" else "${Math.round(hintTextStroke)}dp",
                                        value = Math.round(hintTextStroke).coerceIn(0, 4).toFloat(),
                                        valueRange = 0f..4f,
                                        steps = 3,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        onValueChange = { hintTextStroke = Math.round(it).coerceIn(0, 4).toFloat() },
                                    )
                                    SliderPreference(
                                        title = "文字阴影",
                                        summary = "黑色柔光投影，弱壁纸背景下提升可读性；半径 = 强度/20×4px",
                                        valueText = if (hintTextShadow < 0.5f) "关闭" else "${hintTextShadow.toInt()}",
                                        value = hintTextShadow,
                                        valueRange = 0f..100f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0f, 25f, 50f, 75f, 100f),
                                        onValueChange = { hintTextShadow = (Math.round(it / 5f) * 5f).coerceIn(0f, 100f) },
                                    )
                                    SliderPreference(
                                        title = "标题字重",
                                        summary = when (hintTextWeight) {
                                            0 -> "细体 (Light)"
                                            1 -> "常规 (Regular)"
                                            2 -> "中粗 (Medium)"
                                            else -> "粗体 (Bold)"
                                        },
                                        valueText = when (hintTextWeight) {
                                            0 -> "Light"
                                            1 -> "Regular"
                                            2 -> "Medium"
                                            else -> "Bold"
                                        },
                                        value = hintTextWeight.toFloat().coerceIn(0f, 3f),
                                        valueRange = 0f..3f,
                                        steps = 2,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        onValueChange = { hintTextWeight = kotlin.math.round(it).toInt().coerceIn(0, 3) },
                                    )
                                    SliderPreference(
                                        title = "字间距",
                                        summary = "提示文字字间距 -2~+6（×0.05em），字母文案调宽更精致",
                                        valueText = java.lang.String.format(java.util.Locale.US, "%+.2f em", hintTextLetterSpacing * 0.05f),
                                        value = hintTextLetterSpacing,
                                        valueRange = -2f..6f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                        showKeyPoints = true,
                                        keyPoints = listOf(-2f, 0f, 2f, 4f, 6f),
                                        onValueChange = { hintTextLetterSpacing = (Math.round(it * 2f) / 2f).coerceIn(-2f, 6f) },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            text = "完成",
                            onClick = { showTextDialog = false },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 聚合文件夹子快捷方式列表编辑器：支持点击编辑、拖拽排序、多选复制/删除及多渠道添加子项。
 */
@Composable
private fun FolderChildrenEditor(
    children: androidx.compose.runtime.snapshots.SnapshotStateList<ShortcutItem>,
    existingShortcuts: List<ShortcutItem>,
    onEditChild: (ShortcutItem) -> Unit,
    onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val state = remember { ShortcutListInteractionState() }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showExistingPicker by remember { mutableStateOf(false) }

    fun childNodes(): List<ShortcutRowNode> {
        val seen = HashSet<String>()
        return children.mapIndexed { idx, it ->
            var k = "c:${it.id}"
            if (!seen.add(k)) {
                k = "c:${it.id}#$idx"
                seen.add(k)
            }
            ShortcutRowNode(k, "children", it, 1, null)
        }
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        // 头部标题与排序提示
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "子快捷方式 (${children.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "长按拖拽排序",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }

        // 添加子项入口按钮组
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChildAddActionButton(
                title = "从已有添加",
                icon = MiuixIcons.Copy,
                modifier = Modifier.weight(1f),
                onClick = { showExistingPicker = true },
            )
            ChildAddActionButton(
                title = "从预设添加",
                icon = MiuixIcons.Tune,
                modifier = Modifier.weight(1f),
                onClick = { showPresetDialog = true },
            )
            ChildAddActionButton(
                title = "空白子项",
                icon = MiuixIcons.Add,
                modifier = Modifier.weight(1f),
                onClick = {
                    children.add(newBlankChildShortcut())
                    onChanged()
                },
            )
        }

        // 多选操作条
        if (state.multiSelect) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "已选 ${state.selection.size} 项",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    text = "复制 (${state.selection.size})",
                    onClick = {
                        val selected = children.filter { "c:${it.id}" in state.selection }
                        for (item in selected.asReversed()) {
                            val i = children.indexOfFirst { it.id == item.id }
                            if (i >= 0) children.add(i + 1, duplicateShortcut(item))
                        }
                        onChanged()
                        state.clearSelection()
                        android.widget.Toast.makeText(ctx, "已复制 ${selected.size} 个子快捷方式", android.widget.Toast.LENGTH_SHORT).show()
                    },
                )
                Spacer(modifier = Modifier.width(4.dp))
                TextButton(
                    text = "删除 (${state.selection.size})",
                    onClick = {
                        val n = state.selection.size
                        children.removeAll { "c:${it.id}" in state.selection }
                        onChanged()
                        state.clearSelection()
                        android.widget.Toast.makeText(ctx, "已删除 $n 个子快捷方式", android.widget.Toast.LENGTH_SHORT).show()
                    },
                )
                Spacer(modifier = Modifier.width(4.dp))
                TextButton(text = "取消", onClick = { state.clearSelection() })
            }
        }

        if (children.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "暂无子快捷方式。点击「从已有添加」复制列表里的快捷方式进来，或「从预设添加」/「空白子项」创建；卡片轻触编辑参数，长按拖拽排序，长按不动多选后可复制 / 删除。",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Spacer(Modifier.height(8.dp))
            val nodes = childNodes()
            children.forEachIndexed { index, child ->
                val node = nodes[index]
                key(node.key) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .onGloballyPositioned { coordinates ->
                                val topY = coordinates.positionInParent().y
                                val h = coordinates.size.height.toFloat()
                                state.rowBounds[node.key] = topY to h
                                state.rowHeights[node.key] = h
                                state.rowWindowY[node.key] = coordinates.positionInWindow().y
                            }
                            .shortcutRowGestures(
                                state = state,
                                nodeKey = node.key,
                                getNodes = ::childNodes,
                                move = { n, dir ->
                                    val i = children.indexOfFirst { it.id == n.item.id }
                                    val j = i + dir
                                    if (i >= 0 && j in children.indices) {
                                        val tmp = children[i]
                                        children[i] = children[j]
                                        children[j] = tmp
                                        onChanged()
                                    }
                                },
                                onLongPressNoMove = { state.toggleSelection(node.key) },
                            )
                            .dragRowVisuals(state, node, nodes, enableSwapAnimation = true),
                    ) {
                        ShortcutCard(
                            item = child,
                            selected = node.key in state.selection,
                            endActions = {
                                Switch(
                                    checked = child.enabled,
                                    onCheckedChange = { on ->
                                        if (!state.clickSuppressed()) {
                                            // 必须整体替换元素触发重组，不能原地改 Java 字段
                                            children[index] = child.copy().also { it.enabled = on }
                                            onChanged()
                                        }
                                    },
                                )
                            },
                            onClick = {
                                if (!state.clickSuppressed()) {
                                    if (state.multiSelect) {
                                        state.toggleSelection(node.key)
                                    } else {
                                        onEditChild(child)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showPresetDialog) {
        PresetActionPickerDialog(
            onDismiss = { showPresetDialog = false },
            onSelect = { preset ->
                val child = ShortcutItem(
                    java.util.UUID.randomUUID().toString(),
                    preset.title,
                    preset.subtitle,
                    preset.actionType,
                    preset.actionPayload,
                    preset.iconPackage,
                    preset.iconGlyph,
                    preset.tintColor,
                    true,
                    preset.glyphPadEnabled,
                    preset.glyphPadColor,
                    preset.glyphPadAlpha,
                )
                child.userId = preset.userId
                child.shellUseRoot = preset.shellUseRoot
                if (child.actionType == ShortcutItem.ACTION_INTENT_URI) {
                    child.actionPayload = ShortcutItem.syncUserMarker(child.actionPayload, preset.userId)
                }
                children.add(child)
                onChanged()
                showPresetDialog = false
            },
            filter = { it.actionType != ShortcutItem.ACTION_FOLDER },
        )
    }

    // 从已有快捷方式添加弹窗（排除聚合文件夹与已在子列表的项）
    if (showExistingPicker) {
        val candidates = existingShortcuts.filter {
            it.actionType != ShortcutItem.ACTION_FOLDER && children.none { c -> c.id == it.id }
        }
        Dialog(
            onDismissRequest = { showExistingPicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Card(modifier = Modifier.fillMaxWidth(0.92f)) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "从已有快捷方式添加（复制为子项）",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    if (candidates.isEmpty()) {
                        Text(
                            text = "没有可添加的快捷方式。已在子列表中的项和聚合文件夹不可添加。",
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            lineHeight = 19.sp,
                            modifier = Modifier
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 16.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .height(360.dp)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            items(candidates.size) { i ->
                                val item = candidates[i]
                                ShortcutCard(
                                    item = item,
                                    summaryOverride = item.subtitle.ifBlank { "轻触右侧按钮添加为子项" },
                                    endActions = {
                                        TextButton(
                                            text = "添加",
                                            onClick = {
                                                val copy = item.copy().also { it.id = java.util.UUID.randomUUID().toString() }
                                                children.add(copy)
                                                onChanged()
                                                showExistingPicker = false
                                                android.widget.Toast.makeText(ctx, "已添加「${item.title}」", android.widget.Toast.LENGTH_SHORT).show()
                                            },
                                        )
                                    },
                                    onClick = {
                                        val copy = item.copy().also { it.id = java.util.UUID.randomUUID().toString() }
                                        children.add(copy)
                                        onChanged()
                                        showExistingPicker = false
                                        android.widget.Toast.makeText(ctx, "已添加「${item.title}」", android.widget.Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(text = "关闭", onClick = { showExistingPicker = false })
                    }
                }
            }
        }
    }
}

/** 聚合文件夹子项添加操作按钮。 */
@Composable
private fun ChildAddActionButton(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/**
 * 启动用户（应用双开/分身）芯片选择器，并在 IO 线程探测目标应用在各空间的安装状态。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetUserPickerCard(
    userOptions: List<AndroidUserOption>,
    pickedUser: Int,
    customUserMode: Boolean,
    customUserText: String,
    targetPackage: String?,
    onSelectPresetUser: (Int) -> Unit,
    onSelectCustomMode: () -> Unit,
    onCustomTextChange: (String) -> Unit,
) {
    val ctx = LocalContext.current
    var installedByUser by remember { mutableStateOf<Map<Int, Boolean?>>(emptyMap()) }

    LaunchedEffect(targetPackage, userOptions) {
        val pkg = targetPackage?.trim().orEmpty()
        if (pkg.isEmpty()) {
            installedByUser = emptyMap()
        } else {
            installedByUser = withContext(Dispatchers.IO) {
                AndroidUserHelper.inspectPackageInstalledByUser(
                    ctx = ctx,
                    packageName = pkg,
                    userIds = userOptions.map { it.id },
                )
            }
        }
    }

    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 主空间 (0)
                val mainSelected = !customUserMode && pickedUser <= 0
                UserOptionChip(
                    label = "主空间 (0)",
                    selected = mainSelected,
                    installStatus = installedByUser[0],
                    onClick = { onSelectPresetUser(0) },
                )

                // 其他探测到的空间
                userOptions.filter { it.id > 0 }.forEach { opt ->
                    val label = when {
                        opt.id == 999 -> "应用双开 (999)"
                        !opt.isProfile -> "${opt.name} (${opt.id}) · 分身"
                        else -> "${opt.name} (${opt.id})"
                    }
                    UserOptionChip(
                        label = label,
                        selected = !customUserMode && pickedUser == opt.id,
                        installStatus = installedByUser[opt.id],
                        onClick = { onSelectPresetUser(opt.id) },
                    )
                }

                // 自定义用户 ID
                UserOptionChip(
                    label = "自定义",
                    selected = customUserMode,
                    installStatus = null,
                    onClick = onSelectCustomMode,
                )
            }

            if (customUserMode) {
                TextField(
                    value = customUserText,
                    onValueChange = onCustomTextChange,
                    label = "目标用户 ID（1~9999，例如 10）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 选中空间的安装状态或分身限制提示
            val selectedOpt = if (customUserMode) null else userOptions.firstOrNull { it.id == pickedUser }
            val selectedLabel = when {
                customUserMode -> if (pickedUser in 1..9999) "自定义用户 ($pickedUser)" else "自定义用户"
                pickedUser <= 0 -> "主空间 (0)"
                selectedOpt?.id == 999 -> "应用双开 (999)"
                selectedOpt != null -> "${selectedOpt.name} (${selectedOpt.id})"
                else -> "用户 ($pickedUser)"
            }
            val currentStatus = if (customUserMode) null else installedByUser[pickedUser]
            val pkgTrimmed = targetPackage?.trim().orEmpty()

            when {
                customUserMode -> {
                    Text(
                        text = "请输入 1~9999 的 Android 用户 ID，启动时将按指定身份跨用户拉起。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                selectedOpt != null && !selectedOpt.isProfile -> {
                    Text(
                        text = "ℹ 「$selectedLabel」为独立分身用户：系统不允许免 Root 检测安装状态，且无法与主空间同屏运行。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                pkgTrimmed.isNotEmpty() && currentStatus == true -> {
                    Text(
                        text = "✓ 已在「$selectedLabel」检测到目标应用 ($pkgTrimmed)",
                        fontSize = 12.sp,
                        color = Color(0xFF07C160),
                    )
                }
                pkgTrimmed.isNotEmpty() && currentStatus == false -> {
                    Text(
                        text = "⚠ 未在「$selectedLabel」检测到目标应用 ($pkgTrimmed)，启动可能失败",
                        fontSize = 12.sp,
                        color = Color(0xFFFF6900),
                    )
                }
                else -> {
                    Text(
                        text = "当前将在「$selectedLabel」中启动目标动作。",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun UserOptionChip(
    label: String,
    selected: Boolean,
    installStatus: Boolean?,
    onClick: () -> Unit,
) {
    val bgColor = if (selected) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val borderColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }
    val textColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (installStatus == true) {
            Text(
                text = "✓",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF07C160),
            )
        } else if (installStatus == false) {
            Text(
                text = "!",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF6900),
            )
        }
    }
}
