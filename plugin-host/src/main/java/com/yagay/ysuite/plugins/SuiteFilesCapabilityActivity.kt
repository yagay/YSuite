package com.yagay.ysuite.plugins

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.yagay.ysuite.feature.yfiles.YFilesEnvironmentFactory
import com.yagay.ysuite.feature.yfiles.YFilesFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.ysuite.ui.LocalYSuiteHostNavigation
import com.yagay.ysuite.ui.YSuiteHostNavigationIcon
import com.yagay.ysuite.ui.YSuiteHostNavigationState

/** Host entry only: workflow, settings, queue and rendering belong to the original YFiles module. */
class SuiteFilesCapabilityActivity : SuiteCapabilityActivity() {
    override val capability get() = SuiteCapabilityPacks.FILES

    @Composable
    override fun YContent() {
        if (isFinishing || !available()) return
        val logger = remember { FeatureAndroidLogger("YFiles") }
        // The real feature factory inherits Suite's Android context and persisted SAF grants.
        // No terminal shell, Shizuku session or Hook broker is assigned to this candidate.
        val environment = remember { YFilesEnvironmentFactory.createWithoutRoot(this) }
        val navigation = remember {
            YSuiteHostNavigationState(YSuiteHostNavigationIcon.Back, onClick = { finish() })
        }
        CompositionLocalProvider(LocalYSuiteHostNavigation provides navigation) {
            YFilesFeatureScreen(environment = environment, logger = logger)
        }
    }
}
