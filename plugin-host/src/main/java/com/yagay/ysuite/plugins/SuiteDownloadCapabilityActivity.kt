package com.yagay.ysuite.plugins

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.yagay.ysuite.feature.ydownload.YDownloadEnvironmentFactory
import com.yagay.ysuite.feature.ydownload.YDownloadFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.ysuite.platform.api.BindableHookGateway
import com.yagay.ysuite.ui.LocalYSuiteHostNavigation
import com.yagay.ysuite.ui.YSuiteHostNavigationIcon
import com.yagay.ysuite.ui.YSuiteHostNavigationState

/** Route into the original download workspace; no second queue or imported standalone APK. */
class SuiteDownloadCapabilityActivity : SuiteCapabilityActivity() {
    override val capability get() = SuiteCapabilityPacks.DOWNLOAD

    @Composable
    override fun YContent() {
        if (isFinishing || !available()) return
        val logger = remember { FeatureAndroidLogger("YDownload") }
        val environment = remember {
            YDownloadEnvironmentFactory.create(applicationContext, logger, BindableHookGateway())
        }
        val navigation = remember {
            YSuiteHostNavigationState(YSuiteHostNavigationIcon.Back, onClick = { finish() })
        }
        CompositionLocalProvider(LocalYSuiteHostNavigation provides navigation) {
            YDownloadFeatureScreen(environment = environment, logger = logger)
        }
    }
}
