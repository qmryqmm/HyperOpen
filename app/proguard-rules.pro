# 1. Xposed / LSPosed 入口与模块自检（由 xposed_init 与 MainHook 反射查找）
-keep class io.github.qmryqmm.hyperopen.MainHook {
    public <init>();
    public void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage$LoadPackageParam);
}

# MainHook 通过反射 Hook isModuleActivated() 检测激活状态，禁止删改或内联
-keep class io.github.qmryqmm.hyperopen.safety.ModuleStatus {
    public static boolean isModuleActivated();
}

# 2. SafetyGuard 崩溃归因与防重入保护（保留包前缀与类名，允许正常收缩优化）
# 堆栈包含本包前缀用于归因，但不阻止 R8 收缩无用代码与压缩成员名
-keeppackagenames io.github.qmryqmm.hyperopen,io.github.qmryqmm.hyperopen.**

# 防止重复包装默认异常处理器，并匹配以下核心视图类名进行崩溃归因
-keepnames class io.github.qmryqmm.hyperopen.safety.SafetyGuard
-keepnames class io.github.qmryqmm.hyperopen.safety.SafetyGuard$*
-keepnames class io.github.qmryqmm.hyperopen.view.CustomHyperOpenContainer
-keepnames class io.github.qmryqmm.hyperopen.view.CircularBubbleView
-keepnames class io.github.qmryqmm.hyperopen.view.CircularRegionBackdropView
-keepnames class io.github.qmryqmm.hyperopen.hook.FodIconHook
-keepnames class io.github.qmryqmm.hyperopen.hook.FodIconHook$*

# 3. MiuixIconRegistry 反射加载的 Miuix 扩展图标（5 档字重）
# 仅保留已注册图标，用 Th?Kt / Th??Kt 排除未使用的日历日期图标 Th1Kt..Th31Kt（不影响 ThemeKt）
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

# 4. 注解、崩溃行号与 Xposed compileOnly 依赖
# 保留注解与行号表，保证 Compose 运行时与崩溃上报行号可用
-keepattributes *Annotation*,LineNumberTable
-dontwarn de.robv.android.xposed.**
