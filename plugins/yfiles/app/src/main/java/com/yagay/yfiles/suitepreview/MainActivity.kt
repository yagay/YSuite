package com.yagay.yfiles.suitepreview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yagay.ysuite.embedded.TrustedEmbeddedPluginActivity
import com.yagay.ysuite.feature.yfiles.YFilesEnvironmentFactory
import com.yagay.ysuite.feature.yfiles.YFilesFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger

class MainActivity : TrustedEmbeddedPluginActivity() {
    @Composable
    override fun PluginContent() {
        val logger = remember { FeatureAndroidLogger("YFiles") }
        val environment = remember { YFilesEnvironmentFactory.createWithoutRoot(this) }
        YFilesFeatureScreen(environment = environment, logger = logger)
    }
}
