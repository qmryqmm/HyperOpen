package io.github.qmryqmm.hyperopen.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.qmryqmm.hyperopen.config.HyperOpenConfig
import io.github.qmryqmm.hyperopen.util.DePrefs

/**
 * 模块主设置入口 Activity。
 * 负责开机加密锁定期 DE 数据迁移、隐藏 API 豁免及加载持久化配置启动 Compose 界面。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 隐藏 API 豁免：允许 App 进程反射系统硬件毛玻璃接口（必须在任何反射前调用）
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("L")
        } catch (_: Throwable) {}
        // Direct Boot：入口补一次幂等 CE→DE 数据迁移
        try {
            DePrefs.migrateCeToDe(this, HyperOpenConfig.PREF_NAME)
        } catch (_: Throwable) {}
        val config = HyperOpenConfig.loadFromApp(this)
        setContent {
            HyperOpenApp(activity = this, initialConfig = config)
        }
    }

}
