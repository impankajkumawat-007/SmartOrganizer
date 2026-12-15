package com.smartorganizer.agent.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.smartorganizer.agent.SmartOrganizerApp
import com.smartorganizer.agent.llm.OrganizerModel
import com.smartorganizer.agent.runtime.OrganizerRuntime

class OrganizerViewModel(application: Application) : AndroidViewModel(application) {
    private val runtime: OrganizerRuntime = (application as SmartOrganizerApp).runtime
    val uiState = runtime.uiState

    fun setSelectedModel(model: OrganizerModel) = runtime.setSelectedModel(model)
    fun setHuggingFaceToken(token: String) = runtime.setHuggingFaceToken(token)
    fun setWatchFolder(uri: Uri) = runtime.setWatchFolder(uri)
    fun startDownload() = runtime.startDownload()
    fun importModel(uri: Uri) = runtime.importModel(uri)
    fun cancelDownload() = runtime.cancelDownload()
    fun startWatching() = runtime.startWatching()
    fun stopWatching() = runtime.stopWatching()
    fun setHttpBridgeEnabled(enabled: Boolean) = runtime.setHttpBridgeEnabled(enabled)
    fun setHttpBridgeAllowLan(allow: Boolean) = runtime.setHttpBridgeAllowLan(allow)
    fun rotateHttpBridgeToken() = runtime.rotateHttpBridgeToken()
    fun markHttpBridgeTokenCopied() = runtime.markHttpBridgeTokenCopied()
    fun refreshModel() = runtime.refreshModelStatus()
    fun addFolder(name: String, description: String = "") = runtime.addFolder(name, description)
    fun removeFolder(name: String) = runtime.removeFolder(name)
    fun resetFolders() = runtime.resetFolders()
    fun correctFolder(fileId: Long, newFolder: String) = runtime.correctFolder(fileId, newFolder)
    fun createCategoryFromSorted(fileId: Long, folderName: String, hint: String) =
        runtime.createCategoryFromSorted(fileId, folderName, hint)
    fun createCategoryFromSample(uri: Uri, folderName: String, hint: String) =
        runtime.createCategoryFromSample(uri, folderName, hint)
    fun exportTrainingData() = runtime.exportTrainingData()
}
