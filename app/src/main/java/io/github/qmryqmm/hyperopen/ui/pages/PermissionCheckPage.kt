package io.github.qmryqmm.hyperopen.ui.pages

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.qmryqmm.hyperopen.ui.components.APP_PULL_TO_REFRESH_TEXTS
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Scan
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 运行权限自检二级页面。
 * 检测 Root、应用列表、勿扰策略与所有文件访问权限并引导授权（LSPosed 状态由设置页独立检测）。
 */
@Composable
fun PermissionCheckPage(
    contentPadding: PaddingValues,
    lazyListState: LazyListState,
    topAppBarScrollBehavior: ScrollBehavior? = null,
) {
    val ctx = LocalContext.current
    var detectTick by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(true) }
    var pullRefreshing by remember { mutableStateOf(false) }
    val status = remember { androidx.compose.runtime.mutableStateMapOf<String, Pair<Boolean?, String>>() }
    val items = remember {
        listOf(
            Triple("root", "Root 权限", "用途：重启系统界面、SHELL/root 启动动作、跨用户启动兜底、锁屏壁纸读取兜底。建议授权。"),
            Triple("packages", "应用列表", "用途：快捷方式「从已安装应用选取」列表、应用图标获取与图标裁切缓存、APP 动作启动目标解析。"),
            Triple("dnd", "勿扰策略访问", "用途：快捷动作切换勿扰与响铃模式。本项仅反映本应用自身授权状态，有root无需授权"),
            Triple("storage", "所有文件访问", "用途：直接读取本地图片作为自定义图标；经系统相册 / 文件选择器选图时无需此权限。"),
        )
    }

    val permScope = androidx.compose.runtime.rememberCoroutineScope()
    // 从系统授权页返回后整页复检
    val permSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { detectTick++ }

    fun refreshKey(key: String) {
        permScope.launch {
            status[key] = withContext(Dispatchers.IO) {
                when (key) {
                    "root" -> detectRootAccess()
                    "packages" -> detectPackageVisibility(ctx)
                    "dnd" -> detectDndAccess(ctx)
                    else -> detectStorageAccess()
                }
            }
        }
    }

    // 点击「未满足」卡片时尝试申请对应权限
    fun tryRequestPermission(key: String) {
        when (key) {
            "root" -> {
                status[key] = null to "正在请求 Root 授权…"
                Toast.makeText(ctx, "已唤起 Root 授权请求，请在弹窗中允许", Toast.LENGTH_SHORT).show()
                refreshKey("root")
            }
            "packages" -> Toast.makeText(
                ctx,
                "该权限随安装包声明授予，无法运行时申请；若应用列表偏少属系统限制",
                Toast.LENGTH_SHORT
            ).show()
            "dnd" -> runCatching {
                permSettingsLauncher.launch(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }.onFailure {
                Toast.makeText(ctx, "未找到勿扰授权设置页", Toast.LENGTH_SHORT).show()
            }
            "storage" -> {
                val intent = runCatching {
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:${ctx.packageName}")
                    )
                }.getOrElse { Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION) }
                runCatching { permSettingsLauncher.launch(intent) }.onFailure {
                    Toast.makeText(ctx, "未找到文件访问授权设置页", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(detectTick) {
        running = true
        status.clear()
        items.forEach { (key, _, _) -> status[key] = null to "检测中…" }
        val root = withContext(Dispatchers.IO) { detectRootAccess() }
        status["root"] = root
        status["packages"] = withContext(Dispatchers.IO) { detectPackageVisibility(ctx) }
        status["dnd"] = withContext(Dispatchers.IO) { detectDndAccess(ctx) }
        status["storage"] = withContext(Dispatchers.IO) { detectStorageAccess() }
        running = false
        pullRefreshing = false
    }

    PullToRefresh(
        isRefreshing = pullRefreshing,
        onRefresh = {
            if (!running) {
                pullRefreshing = true
                detectTick++
            }
        },
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        topAppBarScrollBehavior = topAppBarScrollBehavior,
        refreshTexts = APP_PULL_TO_REFRESH_TEXTS,
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "perm_header") { SmallTitle("权限检测") }
            item(key = "perm_overview") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        if (running) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                InfiniteProgressIndicator(size = 16.dp)
                                Text(
                                    text = "正在检测…（共 ${items.size} 项）",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        } else {
                            val ok = items.count { status[it.first]?.first == true }
                            val no = items.count { status[it.first]?.first == false }
                            Text(
                                text = "共 ${items.size} 项：已满足 $ok 项 · 未满足 $no 项",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "绿色 ✓ 已满足 · 红色 ✗ 未满足（点击可尝试申请） · 黄色 … 检测中",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            item(key = "perm_refresh") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
                ) {
                    BasicComponent(
                        title = "重新检测",
                        summary = "重新扫描全部权限状态",
                        startAction = {
                            Icon(
                                imageVector = MiuixIcons.Scan,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        },
                        onClick = { detectTick++ },
                    )
                }
            }
            items.forEach { (key, itemTitle, purpose) ->
                item(key = "perm_$key") {
                    val st = status[key]
                    val color = when (st?.first) {
                        true -> Color(0xFF07C160)
                        false -> Color(0xFFE94634)
                        null -> Color(0xFFFF9933)
                    }
                    val label = when (st?.first) {
                        true -> "✓ 已满足"
                        false -> "✗ 未满足 · 点击申请"
                        null -> "… 检测中"
                    }
                    Card(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .fillMaxWidth(),
                        pressFeedbackType = if (st?.first == false) PressFeedbackType.Sink else PressFeedbackType.None,
                        showIndication = st?.first == false,
                        onClick = if (st?.first == false) ({ tryRequestPermission(key) }) else null,
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = itemTitle,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = color,
                                )
                            }
                            Text(
                                text = purpose,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                text = st?.second ?: "检测中…",
                                fontSize = 12.sp,
                                color = color.copy(alpha = 0.9f),
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

// 权限检测执行器（IO 线程）：返回 (是否满足 / null=待确认, 说明文字)

private fun detectRootAccess(): Pair<Boolean?, String> {
    var process: Process? = null
    return try {
        process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
        process.outputStream.close()
        val finished = process.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            false to "检测超时：首次使用需在弹窗中允许 Root，授权后点「重新检测」"
        } else {
            val out = process.inputStream.bufferedReader().readText().trim()
            if (process.exitValue() == 0 && out.contains("uid=0")) {
                true to out.lineSequence().first().trim()
            } else {
                val err = process.errorStream.bufferedReader().readText().trim()
                false to (err.ifBlank { "su 未授权或系统未 Root" }).lineSequence().first().take(70)
            }
        }
    } catch (e: Exception) {
        false to (e.message ?: "未找到 su（系统未 Root）")
    } finally {
        process?.destroy()
    }
}

private fun detectPackageVisibility(ctx: android.content.Context): Pair<Boolean?, String> {
    val declared = ctx.checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") == PackageManager.PERMISSION_GRANTED
    val count = try {
        ctx.packageManager.getInstalledApplications(0).size
    } catch (e: Exception) {
        -1
    }
    return when {
        count < 0 -> false to "无法读取应用列表（查询异常或受系统拦截）"
        declared && count >= 50 -> true to "已声明并授予；当前可见 $count 个应用"
        declared -> true to "已声明并授予；可见 $count 个应用（偏少，可能受系统限制）"
        count in 0..49 -> false to "未授权；仅可见 $count 个应用，应用选择器与图标加载会不全"
        else -> true to "可见 $count 个应用"
    }
}


private fun detectDndAccess(ctx: android.content.Context): Pair<Boolean?, String> {
    return try {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) {
            true to "已授予勿扰策略访问"
        } else {
            false to "未授予勿扰策略访问（本项仅供参考，有root无需授权）"
        }
    } catch (e: Exception) {
        null to "检测失败：${e.message}"
    }
}

private fun detectStorageAccess(): Pair<Boolean?, String> {
    return try {
        if (android.os.Environment.isExternalStorageManager()) {
            true to "已授予所有文件访问权限"
        } else {
            false to "未授予（可选：经系统相册 / 文件选择器选图时不需要）"
        }
    } catch (e: Exception) {
        false to "检测失败：${e.message}"
    }
}
