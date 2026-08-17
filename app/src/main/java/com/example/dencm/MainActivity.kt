package com.example.dencm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import com.example.dencm.decrypt.DecryptViewModel
import com.example.dencm.decrypt.TempFiles
import com.example.dencm.ui.NcmScreen
import com.example.dencm.ui.theme.DeNCMTheme

/**
 * 单 Activity 入口（唯一界面 = Ncm Screen）。
 * - 零运行时权限：源文件走 SAF、输出走 MediaStore/SAF，minSdk 36 下无需任何存储权限
 * - edge-to-edge + 动态取色主题（Android 12+ 壁纸取色）
 * - 启动时后台清理上次遗留的任务缓存（cache/ncm），不阻塞首帧
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 启动时清掉上次遗留的临时缓存（后台线程，不阻塞 UI）
        Thread { TempFiles.cleanupAll(applicationContext) }.start()

        val viewModel = ViewModelProvider(this)[DecryptViewModel::class.java]

        setContent {
            DeNCMTheme {
                NcmScreen(viewModel)
            }
        }
    }
}
