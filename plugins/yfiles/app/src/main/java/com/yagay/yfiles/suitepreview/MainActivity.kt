package com.yagay.yfiles.suitepreview

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.window.embedding.ActivityEmbeddingController
import com.yagay.ysuite.feature.yfiles.YFilesEnvironmentFactory
import com.yagay.ysuite.feature.yfiles.YFilesFeatureScreen
import com.yagay.ysuite.logging.android.FeatureAndroidLogger
import com.yagay.ysuite.ui.LocalYSuiteHostNavigation
import com.yagay.ysuite.ui.YSuiteHostNavigationIcon
import com.yagay.ysuite.ui.YSuiteHostNavigationState
import com.yagay.yui.YComposeActivity

class MainActivity : YComposeActivity() {
    private var admitted by mutableStateOf(false)

    override fun onBeforeYContent(savedInstanceState: Bundle?) {
        if (!trustedCaller()) finish()
    }

    override fun onResume() {
        super.onResume()
        if (!trustedEmbedded()) {
            admitted = false
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        admitted = true
        setResult(RESULT_OK)
    }

    private fun trustedCaller(): Boolean =
        Build.VERSION.SDK_INT >= 33 && callingPackage == HOST &&
            packageManager.checkSignatures(HOST, packageName) == PackageManager.SIGNATURE_MATCH

    private fun trustedEmbedded(): Boolean = trustedCaller() &&
        runCatching { ActivityEmbeddingController.getInstance(this).isActivityEmbedded(this) }
            .getOrDefault(false)

    @Composable
    override fun YContent() {
        if (!trustedEmbedded()) return
        if (!admitted || isFinishing) return
        val logger = remember { FeatureAndroidLogger("YFiles") }
        val environment = remember { YFilesEnvironmentFactory.createWithoutRoot(this) }
        val navigation = remember {
            YSuiteHostNavigationState(YSuiteHostNavigationIcon.Back, onClick = { finish() })
        }
        CompositionLocalProvider(LocalYSuiteHostNavigation provides navigation) {
            YFilesFeatureScreen(environment = environment, logger = logger)
        }
    }

    private companion object {
        const val HOST = "com.yagay.YSuite.plugins.embeddedpreview"
    }
}
