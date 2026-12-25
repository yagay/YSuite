package com.yagay.YNFC

import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import com.yagay.yui.YUiSurface as Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.yagay.YNFC.nfc.NfcReaderController
import com.yagay.YNFC.system.NfcSystemService
import com.yagay.YNFC.system.RootShell
import com.yagay.YNFC.ui.NfcAppScreen
import com.yagay.yui.YComposeActivity
import java.util.concurrent.Executors

class MainActivity : YComposeActivity() {
    companion object { private const val EXPECTED_HOOK_BUILD = BuildConfig.HOOK_BUILD }

    private lateinit var nfcReader: NfcReaderController
    private lateinit var cardRepository: CardRepository
    private lateinit var nfcSystemService: NfcSystemService
    private lateinit var runtimeRepository: RuntimeStatusRepository
    private lateinit var configClient: ConfigClient
    private lateinit var diagnosticsCollector: DiagnosticsCollector
    private lateinit var diagnosticExporter: DiagnosticExporter
    private lateinit var simulationCoordinator: SimulationCoordinator
    private val nciTraceCaptureExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var lastLifecycleCaptureScheduledAt = 0L
    private var scannedCardState by mutableStateOf<CardModel?>(null)
    private var savedCardsState by mutableStateOf<List<CardModel>>(emptyList())
    private var readModeEnabled by mutableStateOf(false)
    private var pollingDisabled by mutableStateOf(false)
    override fun onBeforeYContent(savedInstanceState: Bundle?) {
        nfcReader = NfcReaderController(this)
        cardRepository = CardRepository(this)
        val rootShell = RootShell(this)
        nfcSystemService = NfcSystemService(rootShell)
        runtimeRepository = RuntimeStatusRepository(this, nfcSystemService)
        configClient = ConfigClient(contentResolver)
        diagnosticsCollector = DiagnosticsCollector(this, rootShell, nfcSystemService, runtimeRepository, cardRepository)
        diagnosticExporter = DiagnosticExporter(this, diagnosticsCollector)
        simulationCoordinator = SimulationCoordinator(
            configClient, runtimeRepository, nfcSystemService, EXPECTED_HOOK_BUILD
        )
        savedCardsState = cardRepository.load()
        val provider = readProviderMap()
        pollingDisabled = provider[ConfigProvider.KEY_POLLING_DISABLED]?.toBoolean() ?: false
        AppLogger.i("NFC controller started; LSPosed in-process command engine enabled")
    }

    @Composable
    override fun YContent() {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            NfcAppContent()
        }
    }

    override fun onResume() { super.onResume(); if (readModeEnabled) enableReadDispatch() }
    override fun onPause() { disableReadDispatch(); super.onPause() }
    override fun onDestroy() {
        disableReadDispatch()
        simulationCoordinator.close()
        nciTraceCaptureExecutor.shutdownNow()
        diagnosticExporter.close()
        super.onDestroy()
    }

    private fun enableReadDispatch() {
        if (!readModeEnabled) return
        nfcReader.enable { card ->
            if (!readModeEnabled || getSimulationEnabled()) return@enable
            scannedCardState = card
            AppLogger.i("CARD: READ uid=${card.uid} sak=${card.sak} atqa=${card.atqa}")
            stopReadMode("card_read_complete")
        }
            .onSuccess { AppLogger.i("READ_MODE: reader mode enabled") }
            .onFailure { AppLogger.i("READ_MODE: enable reader mode failed ${it.javaClass.simpleName}: ${it.message}") }
    }

    private fun disableReadDispatch() { nfcReader.disable() }

    private fun startReadMode() {
        val simulationEnabled = getSimulationEnabled()
        if (!NfcControlPolicy.canRead(NfcControlPolicy.mode(pollingDisabled), simulationEnabled)) {
            Toast.makeText(
                this,
                if (pollingDisabled) R.string.ynfc_polling_blocked_read
                else R.string.ynfc_stop_sim_before_read,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        scannedCardState = null
        readModeEnabled = true
        enableReadDispatch()
        AppLogger.i("READ_MODE: STARTED")
    }

    private fun stopReadMode(reason: String = "manual") {
        if (readModeEnabled) AppLogger.i("READ_MODE: STOPPED reason=$reason")
        readModeEnabled = false
        disableReadDispatch()
    }

    private fun saveScannedCard(card: CardModel) {
        if (savedCardsState.any { it.uid.equals(card.uid, true) }) {
            Toast.makeText(this, R.string.ynfc_card_already_saved, Toast.LENGTH_SHORT).show()
            return
        }
        savedCardsState = savedCardsState + card
        cardRepository.save(savedCardsState)
        AppLogger.i("CARD: SAVED uid=${card.uid} sak=${card.sak} atqa=${card.atqa}")
        Toast.makeText(this, R.string.ynfc_card_saved, Toast.LENGTH_SHORT).show()
    }

    @Composable
    private fun NfcAppContent() {
        val initialLogsEnabled = remember { getDiagnosticLoggingEnabled() }
        NfcAppScreen(
            cards = savedCardsState,
            scannedCard = scannedCardState,
            readModeEnabled = readModeEnabled,
            pollingDisabled = pollingDisabled,
            initialLogsEnabled = initialLogsEnabled,
            initialBackend = remember { readProviderMap()[ConfigProvider.KEY_BACKEND] ?: ConfigProvider.BACKEND_RF },
            onBackendChanged = configClient::setBackend,
            diagnosticsCollector = diagnosticsCollector,
            readRuntimeStatus = { readRuntimeStatus(includeRootPid = false) },
            buildStatusSummary = ::buildStatusSummary,
            onLoggingChanged = configClient::setDiagnosticLogging,
            onPollingDisabledChange = { disabled ->
                val saved = configClient.setPollingDisabled(disabled)
                if (saved) {
                    if (disabled) stopReadMode("persistent_polling_guard")
                    pollingDisabled = disabled
                    AppLogger.i("POLLING_GUARD desired=$disabled; runtime confirmation pending")
                } else {
                    Toast.makeText(this, R.string.ynfc_polling_save_failed, Toast.LENGTH_SHORT).show()
                }
                saved
            },
            onStartRead = ::startReadMode,
            onStopRead = { stopReadMode() },
            onSaveCard = ::saveScannedCard,
            onClearScanned = { scannedCardState = null },
            onSimulate = { card, onMessage ->
                simulateCard(card) { _, message -> runOnUiThread { onMessage(message) } }
            },
            onStopSimulation = { onMessage ->
                stopSimulation { _, message -> runOnUiThread { onMessage(message) } }
            },
            onDeleteCard = { card, active ->
                if (active) stopSimulation { _, _ -> }
                savedCardsState = savedCardsState.filterNot { it.uid.equals(card.uid, true) }
                cardRepository.save(savedCardsState)
            },
            onReloadNfcHook = { onMessage ->
                simulationCoordinator.reloadNfcHook { _, message ->
                    runOnUiThread { onMessage(message) }
                }
            },
            onPowerOffCapture = { phase, onMessage ->
                diagnosticExporter.exportPowerOffCapture(phase) { result ->
                    runOnUiThread {
                        onMessage(result.fold(
                            onSuccess = { file -> getString(R.string.ynfc_poweroff_saved, file) },
                            onFailure = { error -> getString(
                                R.string.ynfc_poweroff_failed,
                                error.message ?: error.javaClass.simpleName
                            ) }
                        ))
                    }
                }
            },
            onPowerOffRecordUid = { source, uid, onMessage ->
                diagnosticExporter.exportPowerOffReaderResult(source, uid) { result ->
                    runOnUiThread {
                        onMessage(result.fold(
                            onSuccess = { file -> getString(R.string.ynfc_poweroff_saved, file) },
                            onFailure = { error -> getString(
                                R.string.ynfc_poweroff_failed,
                                error.message ?: error.javaClass.simpleName
                            ) }
                        ))
                    }
                }
            },
            onExportLogs = ::saveDiagnosticWithoutSharing,
        )
    }

    private fun simulateCard(card: CardModel, onDone: (RuntimeStatus, String) -> Unit) {
        stopReadMode("simulation_start")
        simulationCoordinator.simulate(card) { state, message ->
            if (state.commandGeneration > 0L && state.commandAction == "APPLY") {
                // Native NCI packets can disappear from small Android logcat
                // buffers before the user exports diagnostics. Capture a
                // read-only, payload-free summary on a separate worker so UI
                // feedback is not delayed by a Root shell command.
                runCatching {
                    nciTraceCaptureExecutor.execute {
                        runCatching {
                            val generation = state.commandGeneration
                            diagnosticsCollector.captureNativeNciAfterApply(generation)
                            // Immediate capture shows the config write, but a
                            // ~60ms snapshot cannot reveal later RF routing.
                            // Continue passively on this worker, never on UI.
                            Thread.sleep(1_800L)
                            diagnosticsCollector.captureNativeNciDelayedAfterApply(generation)
                        }.onFailure {
                            AppLogger.e("NCI_TRACE_SNAPSHOT failed", it)
                        }
                    }
                }.onFailure { AppLogger.e("NCI_TRACE_SNAPSHOT unavailable", it) }
            }
            onDone(state, message)
        }
    }

    private fun stopSimulation(onDone: (RuntimeStatus, String) -> Unit) {
        stopReadMode("simulation_stop")
        simulationCoordinator.stop(onDone)
    }

    private fun getSimulationEnabled(): Boolean = runtimeRepository.simulationEnabled()

    private fun getDiagnosticLoggingEnabled(): Boolean =
        readProviderMap()[ConfigProvider.KEY_DIAGNOSTIC_LOGGING_ENABLED]?.toBooleanStrictOrNull() ?: false

    private fun readProviderMap(): Map<String, String> = runtimeRepository.readProviderMap()

    private fun readRuntimeStatus(includeRootPid: Boolean = false): RuntimeStatus {
        val status = runtimeRepository.read(includeRootPid)
        scheduleLifecycleTraceIfNew()
        return status
    }

    /**
     * UI diagnostic refresh observes the Provider's read-only lifecycle
     * request. Capture NXP NCI frames while logcat still retains them.
     * Never invokes the NFC service, changes routing, or retries the write.
     */
    private fun scheduleLifecycleTraceIfNew() {
        val values = runtimeRepository.readProviderMap()
        val eventAt = values["own_nci_lifecycle_at"]?.toLongOrNull() ?: 0L
        val generation = values["own_nci_lifecycle_generation"]?.toLongOrNull() ?: 0L
        val stage = values["own_nci_lifecycle_stage"].orEmpty()
        if (stage != "WRITE_REQUESTED_RF_UNVERIFIED" ||
            eventAt <= 0L || generation <= 0L ||
            System.currentTimeMillis() - eventAt !in 0L..20_000L) return
        synchronized(this) {
            if (eventAt <= lastLifecycleCaptureScheduledAt) return
            lastLifecycleCaptureScheduledAt = eventAt
        }
        runCatching {
            nciTraceCaptureExecutor.execute {
                runCatching {
                    diagnosticsCollector.captureNativeNciAfterLifecycle(generation, eventAt, false)
                    Thread.sleep(1_200L)
                    diagnosticsCollector.captureNativeNciAfterLifecycle(generation, eventAt, true)
                }.onFailure { AppLogger.e("NCI_LIFECYCLE_TRACE failed", it) }
            }
        }.onFailure { AppLogger.e("NCI_LIFECYCLE_TRACE unavailable", it) }
    }

    private fun buildStatusSummary(s: RuntimeStatus): String =
        RuntimeText.statusSummary(s, EXPECTED_HOOK_BUILD, readModeEnabled)

    private fun saveHalConfigProbe(onDone: (String) -> Unit) {
        diagnosticExporter.exportHalConfigReadProbe { result ->
            runOnUiThread {
                val message = result.fold(
                    onSuccess = { file -> getString(R.string.ynfc_hal_probe_saved, file) },
                    onFailure = { error ->
                        getString(R.string.ynfc_hal_probe_failed,
                            error.message ?: error.javaClass.simpleName)
                    },
                )
                onDone(message)
            }
        }
    }

    private fun saveDiagnosticWithoutSharing(onDone: () -> Unit) {
        stopReadMode("diagnostic_save")
        if (com.yagay.yui.YUiCommonBridge.exportDiagnostics(this)) {
            onDone()
            return
        }
        diagnosticExporter.export(::buildStatusSummary) { result ->
            runOnUiThread {
                onDone()
                result.onSuccess { fileName ->
                    Toast.makeText(this, getString(R.string.ynfc_logs_saved, fileName), Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    Toast.makeText(this, getString(R.string.ynfc_diagnostic_failed, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
