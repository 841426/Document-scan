package com.example.scanner

import android.app.Activity
import android.content.IntentSender
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning

object MlKitDocumentScannerHelper {

    const val MAX_PAGE_LIMIT = 50

    fun createScannerClient(): GmsDocumentScanner {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(MAX_PAGE_LIMIT)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        return GmsDocumentScanning.getClient(options)
    }

    fun requestScanIntent(
        activity: Activity,
        onIntentReady: (IntentSender) -> Unit,
        onFailure: (Exception) -> Unit,
    ) {
        val client = createScannerClient()
        client.getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                onIntentReady(intentSender)
            }
            .addOnFailureListener { exception ->
                onFailure(exception)
            }
    }
}
