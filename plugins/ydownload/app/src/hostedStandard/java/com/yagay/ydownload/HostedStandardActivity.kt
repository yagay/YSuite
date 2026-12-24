package com.yagay.ydownload

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.yui.YComposeActivity
import com.yagay.ysuite.feature.ydownload.YDownloadEnvironmentFactory
import com.yagay.ysuite.feature.ydownload.YDownloadFeatureScreen
import com.yagay.ysuite.platform.api.BindableHookGateway

class HostedStandardActivity : YComposeActivity() {
    @Composable
    override fun YContent() {
        val logger = remember { FeatureAndroidLogger("YDownload") }
        val environment = remember {
            YDownloadEnvironmentFactory.create(applicationContext, logger, BindableHookGateway())
        }
        YDownloadFeatureScreen(environment = environment, logger = logger)
    }
}
