# ==============================================================================
# 1. Xposed / LSPosed 入口与模块自检（由 xposed_init 与 MainHook 字符串反射查找）
# ==============================================================================
-keep class io.github.qmryqmm.hyperopen.MainHook {
    public <init>();
    public void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage$LoadPackageParam);
}

# MainHook 通过 XposedHelpers.findAndHookMethod("...ModuleStatus", ..., "isModuleActivated", ...)
# 对自身进程做 LSPosed 激活自检；严格保留类与静态方法（禁止删改、内联或常量折叠）
-keep class io.github.qmryqmm.hyperopen.safety.ModuleStatus {
    public static boolean isModuleActivated();
}

# ==============================================================================
# 2. SafetyGuard 崩溃归因与防重入保护（不阻止收缩与优化，仅保留关键包前缀与类名）
# ==============================================================================
# SafetyGuard.HOOK_SIGNATURES 通过异常堆栈是否包含 "io.github.qmryqmm.hyperopen" 识别本模块崩溃；
# 保留包名前缀的同时允许 R8 正常收缩无用代码、内联方法、合并 Lambda 与压缩成员名。
-keeppackagenames io.github.qmryqmm.hyperopen,io.github.qmryqmm.hyperopen.**

# SafetyGuard.installDefaultHandlerSentinel 通过 arg.getClass().getName().contains("SafetyGuard")
# 防止重复包装；HOOK_SIGNATURES 显式匹配以下核心自定义视图类名。
-keepnames class io.github.qmryqmm.hyperopen.safety.SafetyGuard
-keepnames class io.github.qmryqmm.hyperopen.safety.SafetyGuard$*
-keepnames class io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer
-keepnames class io.github.qmryqmm.hyperopen.view.CircularBubbleView
-keepnames class io.github.qmryqmm.hyperopen.view.CircularRegionBackdropView

# ==============================================================================
# 3. MiuixIconRegistry 反射加载的 Miuix 扩展图标（5 档字重）
# ==============================================================================
# MiuixIconRegistry.find() 仅通过 Class.forName("top.yukonga.miuix.kmp.icon.extended.${name}Kt")
# 与 getMethod("get${name}", MiuixIcons.<Weight>::class.java) 反射加载 125 个已注册图标；
# 使用 Th?Kt / Th??Kt 精确排除未注册的 31 个日历日期图标 Th1Kt..Th31Kt（不影响 ThemeKt），
# 不再强制保留 basic.*、未直接引用的默认字重重载及私有缓存字段。
-keep class top.yukonga.miuix.kmp.icon.MiuixIcons$Light { *; }
-keep class top.yukonga.miuix.kmp.icon.MiuixIcons$Normal { *; }
-keep class top.yukonga.miuix.kmp.icon.MiuixIcons$Regular { *; }
-keep class top.yukonga.miuix.kmp.icon.MiuixIcons$Medium { *; }
-keep class top.yukonga.miuix.kmp.icon.MiuixIcons$Demibold { *; }
-keep class !top.yukonga.miuix.kmp.icon.extended.Th?Kt,!top.yukonga.miuix.kmp.icon.extended.Th??Kt,top.yukonga.miuix.kmp.icon.extended.*Kt {
    public static androidx.compose.ui.graphics.vector.ImageVector get*(top.yukonga.miuix.kmp.icon.MiuixIcons$Light);
    public static androidx.compose.ui.graphics.vector.ImageVector get*(top.yukonga.miuix.kmp.icon.MiuixIcons$Normal);
    public static androidx.compose.ui.graphics.vector.ImageVector get*(top.yukonga.miuix.kmp.icon.MiuixIcons$Regular);
    public static androidx.compose.ui.graphics.vector.ImageVector get*(top.yukonga.miuix.kmp.icon.MiuixIcons$Medium);
    public static androidx.compose.ui.graphics.vector.ImageVector get*(top.yukonga.miuix.kmp.icon.MiuixIcons$Demibold);
}

# ==============================================================================
# 4. 注解、崩溃行号与 Xposed compileOnly 依赖
# ==============================================================================
# 保留注解与行号表，确保 Compose 运行时与 SafetyGuard.describe() 崩溃上报行号可用
-keepattributes *Annotation*,LineNumberTable
-dontwarn de.robv.android.xposed.**
