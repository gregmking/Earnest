package com.gregmking.earnest.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gregmking.earnest.R
import com.gregmking.earnest.core.ui.LocalSnackbarHostState
import com.gregmking.earnest.core.ui.formatNumber

/** Import and export through Android's file picker, with the outcome in a snackbar. */
@Stable
class OpmlActions(val importing: Boolean, val import: () -> Unit, val export: () -> Unit)

@Composable
fun rememberOpmlActions(onImported: () -> Unit = {}, vm: OpmlViewModel = hiltViewModel()): OpmlActions {
    val importing by vm.importing.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbarHostState.current
    val resources = LocalResources.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::import) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri -> uri?.let(vm::export) }
    LaunchedEffect(vm) {
        vm.resultFlow.collect { result ->
            val message = when (result) {
                is OpmlResult.Imported -> {
                    onImported()
                    buildString {
                        append(resources.getQuantityString(R.plurals.opml_imported, result.followed, formatNumber(result.followed)))
                        if (result.failed > 0) append(". ").append(resources.getQuantityString(R.plurals.opml_some_failed, result.failed, formatNumber(result.failed)))
                    }
                }
                OpmlResult.Empty -> resources.getString(R.string.opml_empty)
                OpmlResult.Unreadable -> resources.getString(R.string.opml_unreadable)
                OpmlResult.Exported -> resources.getString(R.string.opml_exported)
                OpmlResult.ExportFailed -> resources.getString(R.string.opml_export_failed)
            }
            snackbar.showSnackbar(message)
        }
    }
    return remember(importing) {
        OpmlActions(
            importing = importing,
            // Other apps label OPML files every way there is; let the person pick any file.
            import = { open.launch(arrayOf("text/x-opml", "text/xml", "application/xml", "application/octet-stream", "*/*")) },
            export = { save.launch("earnest-subscriptions.opml") },
        )
    }
}
