package com.study.pwjarvis

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Owned by Documents. New scans supersede earlier ones without queuing obsolete tree walks. */
internal class PdfScanScope {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scan: Job? = null

    fun execute(work: Runnable) {
        scan?.cancel()
        scan = scope.launch {
            runInterruptible { work.run() }
        }
    }

    fun close() = scope.cancel()
}
