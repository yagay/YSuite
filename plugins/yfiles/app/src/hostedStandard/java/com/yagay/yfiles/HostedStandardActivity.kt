package com.yagay.yfiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.yui.YComposeActivity
import com.yagay.ysuite.feature.yfiles.YFilesEnvironmentFactory
import com.yagay.ysuite.feature.yfiles.YFilesFeatureScreen

class HostedStandardActivity : YComposeActivity() {
    @Composable
    override fun YContent() {
        val logger = remember { FeatureAndroidLogger("YFiles") }
        val environment = remember { YFilesEnvironmentFactory.createWithoutRoot(applicationContext) }
        YFilesFeatureScreen(environment = environment, logger = logger)
    }
}
