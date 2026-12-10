package com.example.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.R

object PdfIntentHelper {

    fun sharePdf(
        context: Context,
        fileProviderUri: Uri,
        displayName: String,
    ): Boolean {
        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, fileProviderUri)
                putExtra(Intent.EXTRA_SUBJECT, displayName)
                putExtra(Intent.EXTRA_TITLE, displayName)
                clipData = ClipData.newRawUri(displayName, fileProviderUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(
                sendIntent,
                context.getString(R.string.share_chooser_title),
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openPdfExternally(
        context: Context,
        fileProviderUri: Uri,
    ): Boolean {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileProviderUri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val canHandle = viewIntent.resolveActivity(context.packageManager) != null
        if (!canHandle) return false

        return runCatching {
            val chooser = Intent.createChooser(
                viewIntent,
                context.getString(R.string.open_chooser_title),
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
