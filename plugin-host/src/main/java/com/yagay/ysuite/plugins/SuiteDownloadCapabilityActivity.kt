package com.yagay.ysuite.plugins

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.yagay.common.sdk.locale.YLocaleManager
import com.yagay.ysuite.feature.ydownload.YDownloadEnvironmentFactory
import com.yagay.ysuite.feature.ydownload.YDownloadFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.ysuite.platform.api.BindableHookGateway
import com.yagay.ysuite.ui.LocalYSuiteHostNavigation
import com.yagay.ysuite.ui.YSuiteHostNavigationIcon
import com.yagay.ysuite.ui.YSuiteHostNavigationState
import com.yagay.yui.YComposeActivity

/** Route into the original download workspace; no second queue or imported standalone APK. */
class SuiteDownloadCapabilityActivity : YComposeActivity() {
    override fun attachBaseContext(newBase: Context) =
        super.attachBaseContext(YLocaleManager(newBase).wrap(newBase))

    override fun onBeforeYContent(savedInstanceState: Bundle?) {
        if (!available()) finish()
    }

    override fun onResume() {
        super.onResume()
        if (!available()) finish()
    }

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

    private fun available() = SuiteCapabilityPacks.installed(this, SuiteCapabilityPacks.DOWNLOAD) != null
}
