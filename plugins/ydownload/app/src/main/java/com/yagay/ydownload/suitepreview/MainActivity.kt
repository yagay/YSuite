package com.yagay.ydownload.suitepreview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yagay.ysuite.embedded.TrustedEmbeddedPluginActivity
import com.yagay.ysuite.feature.ydownload.YDownloadEnvironmentFactory
import com.yagay.ysuite.feature.ydownload.YDownloadFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.ysuite.platform.api.BindableHookGateway

class MainActivity : TrustedEmbeddedPluginActivity() {
    @Composable
    override fun PluginContent() {
        val logger = remember { FeatureAndroidLogger("YDownload") }
        val environment = remember { YDownloadEnvironmentFactory.create(applicationContext, logger, BindableHookGateway()) }
        YDownloadFeatureScreen(environment = environment, logger = logger)
    }
}
