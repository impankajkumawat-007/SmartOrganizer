package com.smartorganizer.agent.runtime

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.smartorganizer.agent.data.AppDatabase
import com.smartorganizer.agent.data.FailedFile
import com.smartorganizer.agent.data.OrganizedFile
import com.smartorganizer.agent.data.OrganizerFolder
import com.smartorganizer.agent.data.TrainingExample
import com.smartorganizer.agent.data.TrainingExporter
import com.smartorganizer.agent.data.UserPreferences
import com.smartorganizer.agent.files.DocumentPreview
import com.smartorganizer.agent.files.FileOrganizer
import com.smartorganizer.agent.files.InboxScanner
import com.smartorganizer.agent.files.NoTextFallback
import com.smartorganizer.agent.llm.DownloadStatus
import com.smartorganizer.agent.llm.GemmaClassifier
import com.smartorganizer.agent.llm.ModelCatalog
import com.smartorganizer.agent.llm.ModelDownloader
import com.smartorganizer.agent.llm.OrganizerModel
import com.smartorganizer.agent.bridge.BridgeService
import com.smartorganizer.agent.bridge.HttpBridgeConfig
import com.smartorganizer.agent.service.OrganizerService
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class OrganizerRuntime(private val app: Application) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val llmExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "gemma-llm").apply { isDaemon = true }
    }
    private val llmDispatcher = llmExecutor.asCoroutineDispatcher()
    private val llmScope = CoroutineScope(SupervisorJob() + llmDispatcher)
    private val llmMutex = Mutex()

    private val preferences = UserPreferences(app)
    private val database = AppDatabase.create(app)
    private val downloader = ModelDownloader(app)
    private val classifier = GemmaClassifier()
    private val previewer = DocumentPreview(app)
    private val scanner = InboxScanner(app)
    private val organizer = FileOrganizer(app)
    private val skippedUris = ConcurrentHashMap.newKeySet<String>()
    private val processingUris = ConcurrentHashMap.newKeySet<String>()
    private val watchGeneration = AtomicInteger(0)
    private var watchJob: Job? = null

    private val _uiState = MutableStateFlow(OrganizerUiState())
    val uiState: StateFlow<OrganizerUiState> = _uiState.asStateFlow()

    init {
        ioScope.launch {
            preferences.selectedModelId.collect { id ->
                val model = ModelCatalog.byId(id)
                _uiState.update { it.copy(selectedModel = model, downloadTotal = model.expectedBytes) }
                refreshModelStatus()
            }
        }
        ioScope.launch {
            preferences.watchFolderUri.collect { uri ->
                val name = uri?.let { DocumentFile.fromTreeUri(app, Uri.parse(it))?.name }
                _uiState.update { it.copy(watchFolderUri = uri, watchFolderName = name) }
            }
        }
        ioScope.launch {
            preferences.huggingFaceToken.collect { token ->
                _uiState.update { it.copy(huggingFaceToken = token) }
            }
        }
        ioScope.launch {
            preferences.folders.collect { folders ->
                _uiState.update { it.copy(folders = folders) }
            }
        }
        ioScope.launch {
            database.organizedFileDao().observeAll().collect { files ->
                _uiState.update { it.copy(recentFiles = files) }
            }
        }
        ioScope.launch {
            database.trainingExampleDao().observeCount().collect { count ->
                _uiState.update { it.copy(trainingExampleCount = count) }
            }
        }
        ioScope.launch {
            preferences.httpBridgeEnabled.collect { enabled ->
                _uiState.update { it.copy(httpBridgeEnabled = enabled) }
            }
        }
        ioScope.launch {
            preferences.httpBridgeAllowLan.collect { allowLan ->
                _uiState.update { it.copy(httpBridgeAllowLan = allowLan) }
            }
        }
        ioScope.launch {
            preferences.httpBridgeToken.collect { token ->
                _uiState.update { it.copy(httpBridgeToken = token) }
            }
        }
    }

    fun startHttpBridgeIfEnabled() {
        ioScope.launch {
            if (preferences.httpBridgeEnabled.first()) {
                BridgeService.start(app)
            }
        }
    }

    fun refreshModelStatus() {
        val model = _uiState.value.selectedModel
        when (val status = downloader.currentStatus(model)) {
            is DownloadStatus.Ready -> _uiState.update {
                it.copy(
                    modelReady = true,
                    statusMessage = "${model.displayName} is on this phone. Start watching to load it.",
                )
            }
            else -> _uiState.update {
                it.copy(
                    modelReady = false,
                    engineReady = false,
                    statusMessage = "Download ${model.displayName} once (${model.displaySize}). ML Kit reads text; the model picks the folder.",
                )
            }
        }
    }

    fun setSelectedModel(model: OrganizerModel) {
        if (_uiState.value.downloading) return
        if (_uiState.value.watching) {
            recordFailure("Stop watching before switching models.")
            return
        }
        ioScope.launch {
            withContext(llmDispatcher) {
                llmMutex.withLock { classifier.close() }
            }
            preferences.setSelectedModelId(model.id)
            _uiState.update {
                it.copy(
                    selectedModel = model,
                    engineReady = false,
                    downloadTotal = model.expectedBytes,
                    errorMessage = null,
                )
            }
            refreshModelStatus()
        }
    }

    fun setHuggingFaceToken(token: String) {
        ioScope.launch { preferences.setHuggingFaceToken(token) }
        _uiState.update { it.copy(huggingFaceToken = token) }
    }

    fun setWatchFolder(uri: Uri) {
        ioScope.launch { preferences.setWatchFolderUri(uri.toString()) }
    }

    fun addFolder(name: String, description: String = "") {
        ioScope.launch {
            preferences.addFolder(name, description)
            _uiState.update {
                it.copy(statusMessage = "Folder “${OrganizerFolder.sanitize(name)}” added to the classifier list.")
            }
        }
    }

    fun removeFolder(name: String) {
        ioScope.launch {
            preferences.removeFolder(name)
            _uiState.update { it.copy(statusMessage = "Removed folder “$name” from the classifier list.") }
        }
    }

    fun resetFolders() {
        ioScope.launch {
            preferences.resetFoldersToDefaults()
            _uiState.update { it.copy(statusMessage = "Folders reset to defaults (includes Grocery and Application).") }
        }
    }

    fun correctFolder(fileId: Long, newFolder: String) {
        ioScope.launch {
            runCatching {
                moveSortedFile(fileId, newFolder, description = null, source = "correction")
            }.onFailure { error ->
                recordFailure("Could not correct folder", error)
            }
        }
    }

    fun createCategoryFromSorted(fileId: Long, folderName: String, hint: String) {
        ioScope.launch {
            runCatching {
                val record = database.organizedFileDao().getById(fileId)
                    ?: error("Sorted file not found.")
                val description = describeSample(hint, record.ocrSnippet, record.originalName)
                moveSortedFile(fileId, folderName, description, source = "new_category")
            }.onFailure { error ->
                recordFailure("Could not add category", error)
            }
        }
    }

    fun createCategoryFromSample(uri: Uri, folderName: String, hint: String) {
        ioScope.launch {
            var preview: com.smartorganizer.agent.files.FilePreview? = null
            runCatching {
                val treeUri = _uiState.value.watchFolderUri
                    ?: error("Pick the inbox folder first.")
                val root = scanner.root(Uri.parse(treeUri))
                    ?: error("Could not open the inbox folder.")
                val source = DocumentFile.fromSingleUri(app, uri)
                    ?: error("Could not open the sample file.")
                if (!source.exists() || !source.isFile) error("Pick a file, not a folder.")
                val fileName = source.name ?: "sample"
                _uiState.update { it.copy(statusMessage = "Reading $fileName…", errorMessage = null) }
                val currentPreview = withContext(Dispatchers.IO) { previewer.prepare(source) }
                preview = currentPreview
                val description = describeSample(hint, currentPreview.extractedText, currentPreview.displayName)
                val safeFolder = preferences.ensureFolder(folderName, description)
                val placed = withContext(Dispatchers.IO) {
                    organizer.importIntoFolder(root, source, safeFolder)
                }
                val reason = "New category $safeFolder from sample ${currentPreview.displayName}"
                val existing = database.organizedFileDao().findByUri(uri.toString())
                if (existing != null) {
                    database.organizedFileDao().updateCorrection(
                        id = existing.id,
                        destinationUri = placed.file.uri.toString(),
                        destinationFolder = safeFolder,
                        category = categoryKey(safeFolder),
                        reason = reason,
                        confidence = 1f,
                        organizedAt = System.currentTimeMillis(),
                    )
                } else {
                    database.organizedFileDao().insert(
                        OrganizedFile(
                            originalName = currentPreview.displayName,
                            originalUri = uri.toString(),
                            destinationUri = placed.file.uri.toString(),
                            destinationFolder = safeFolder,
                            category = categoryKey(safeFolder),
                            mimeType = currentPreview.mimeType,
                            confidence = 1f,
                            reason = reason,
                            ocrSnippet = currentPreview.extractedText.take(500),
                            organizedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                database.trainingExampleDao().insert(
                    TrainingExample(
                        originalName = currentPreview.displayName,
                        folder = safeFolder,
                        previousFolder = existing?.destinationFolder ?: "",
                        ocrSnippet = currentPreview.extractedText.take(500),
                        mimeType = currentPreview.mimeType,
                        reason = reason,
                        source = "sample",
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                val moved = if (placed.removedOriginal) "moved" else "copied"
                val leftover = if (placed.removedOriginal) "" else " The original file was left in place."
                _uiState.update {
                    it.copy(
                        statusMessage = "${currentPreview.displayName} $moved into $safeFolder.$leftover",
                        errorMessage = null,
                    )
                }
            }.onFailure { error ->
                recordFailure("Could not create category from sample", error)
            }
            preview?.cleanup()
        }
    }

    private suspend fun moveSortedFile(
        fileId: Long,
        newFolder: String,
        description: String?,
        source: String,
    ) {
        val record = database.organizedFileDao().getById(fileId)
            ?: error("Sorted file not found.")
        val treeUri = _uiState.value.watchFolderUri
            ?: error("Pick the inbox folder first.")
        val root = scanner.root(Uri.parse(treeUri))
            ?: error("Could not open the inbox folder.")
        val safeFolder = if (description != null) {
            preferences.ensureFolder(newFolder, description)
        } else {
            OrganizerFolder.sanitize(newFolder).also { name ->
                if (_uiState.value.folders.none { it.name.equals(name, ignoreCase = true) } &&
                    !name.equals(OrganizerFolder.REVIEW, ignoreCase = true)
                ) {
                    preferences.addFolder(name)
                }
            }
        }
        val destination = if (record.destinationFolder.equals(safeFolder, ignoreCase = true)) {
            DocumentFile.fromSingleUri(app, Uri.parse(record.destinationUri))
                ?: error("Could not open the sorted file.")
        } else {
            organizer.relocate(root, record.destinationUri, safeFolder)
        }
        val reason = if (source == "new_category") {
            "New category $safeFolder from ${record.originalName} (was ${record.destinationFolder})"
        } else {
            "Corrected to $safeFolder (was ${record.destinationFolder})"
        }
        database.organizedFileDao().updateCorrection(
            id = fileId,
            destinationUri = destination.uri.toString(),
            destinationFolder = safeFolder,
            category = categoryKey(safeFolder),
            reason = reason,
            confidence = 1f,
            organizedAt = System.currentTimeMillis(),
        )
        database.trainingExampleDao().insert(
            TrainingExample(
                originalName = record.originalName,
                folder = safeFolder,
                previousFolder = record.destinationFolder,
                ocrSnippet = record.ocrSnippet.take(500),
                mimeType = record.mimeType,
                reason = reason,
                source = source,
                createdAt = System.currentTimeMillis(),
            ),
        )
        _uiState.update {
            it.copy(
                statusMessage = "${record.originalName} moved to $safeFolder",
                errorMessage = null,
            )
        }
    }

    /**
     * A file sitting in the inbox is unsorted work. Skip it only when this watch already
     * failed on it, or when the sorted copy is still in place and the inbox file was not
     * dropped again after that sort.
     */
    private suspend fun inboxFileNeedsSort(file: DocumentFile): Boolean {
        val uri = file.uri.toString()
        if (uri in skippedUris) return false
        val existing = database.organizedFileDao().findByUri(uri) ?: return true
        val destination = DocumentFile.fromSingleUri(app, Uri.parse(existing.destinationUri))
        if (destination?.exists() != true) return true
        val modified = file.lastModified()
        return modified > existing.organizedAt
    }

    private fun describeSample(hint: String, ocr: String, fileName: String): String {
        val typed = hint.trim()
        if (typed.isNotBlank()) return typed.take(180)
        val snippet = ocr.trim().replace(Regex("\\s+"), " ").take(140)
        return if (snippet.length >= 12) "like: $snippet" else "files similar to $fileName"
    }

    private fun categoryKey(folder: String): String = folder.uppercase().replace(' ', '_')

    fun exportTrainingData() {
        ioScope.launch {
            runCatching {
                val examples = database.trainingExampleDao().all()
                if (examples.isEmpty()) error("No corrections yet. Fix a folder in Recently sorted first.")
                val file = TrainingExporter.writeJsonl(app, examples)
                _uiState.update {
                    it.copy(
                        lastExportPath = file.absolutePath,
                        statusMessage = "Exported ${examples.size} training rows to ${file.name}",
                        errorMessage = null,
                    )
                }
            }.onFailure { error ->
                recordFailure("Could not export training data", error)
            }
        }
    }

    fun startDownload() {
        if (_uiState.value.downloading) return
        val model = _uiState.value.selectedModel
        _uiState.update {
            it.copy(
                downloading = true,
                errorMessage = null,
                downloadTotal = model.expectedBytes,
                statusMessage = "Downloading ${model.displayName}…",
            )
        }
        ioScope.launch {
            downloader.download(model, _uiState.value.huggingFaceToken).collect { status ->
                handleDownloadStatus(model, status)
            }
        }
    }

    fun importModel(uri: Uri) {
        if (_uiState.value.downloading) return
        val model = _uiState.value.selectedModel
        _uiState.update {
            it.copy(
                downloading = true,
                errorMessage = null,
                downloadTotal = model.expectedBytes,
                statusMessage = "Copying ${model.displayName} onto the phone…",
            )
        }
        ioScope.launch {
            runCatching {
                downloader.importFrom(model, uri).collect { status -> handleDownloadStatus(model, status) }
            }.onFailure { error ->
                _uiState.update { it.copy(downloading = false) }
                recordFailure("Could not import ${model.displayName}", error)
            }
        }
    }

    fun cancelDownload() {
        downloader.cancel()
    }

    fun setHttpBridgeEnabled(enabled: Boolean) {
        ioScope.launch {
            if (enabled) {
                val token = preferences.ensureHttpBridgeToken()
                preferences.setHttpBridgeEnabled(true)
                _uiState.update {
                    it.copy(
                        httpBridgeEnabled = true,
                        httpBridgeToken = token,
                        errorMessage = null,
                        statusMessage = "HTTP bridge is on. Use the token from this phone.",
                    )
                }
                BridgeService.start(app)
            } else {
                preferences.setHttpBridgeEnabled(false)
                _uiState.update {
                    it.copy(
                        httpBridgeEnabled = false,
                        httpBridgeListening = null,
                        statusMessage = "HTTP bridge is off.",
                    )
                }
                BridgeService.stop(app)
            }
        }
    }

    fun setHttpBridgeAllowLan(allow: Boolean) {
        ioScope.launch {
            preferences.setHttpBridgeAllowLan(allow)
            _uiState.update { it.copy(httpBridgeAllowLan = allow) }
            if (_uiState.value.httpBridgeEnabled) {
                BridgeService.start(app)
            }
        }
    }

    fun rotateHttpBridgeToken() {
        ioScope.launch {
            val token = preferences.rotateHttpBridgeToken()
            _uiState.update {
                it.copy(
                    httpBridgeToken = token,
                    statusMessage = "HTTP bridge token replaced. Update Cursor or the other app.",
                )
            }
            if (_uiState.value.httpBridgeEnabled) {
                BridgeService.start(app)
            }
        }
    }

    fun markHttpBridgeTokenCopied() {
        _uiState.update { it.copy(statusMessage = "HTTP bridge token copied.") }
    }

    fun markHttpBridgeListening(where: String?) {
        _uiState.update { it.copy(httpBridgeListening = where) }
    }

    suspend fun awaitHttpBridgeConfig(): HttpBridgeConfig {
        return HttpBridgeConfig(
            enabled = preferences.httpBridgeEnabled.first(),
            allowLan = preferences.httpBridgeAllowLan.first(),
            token = preferences.httpBridgeToken.first(),
            port = HttpBridgeConfig.DEFAULT_PORT,
        )
    }

    fun startWatching() {
        val state = _uiState.value
        if (!state.modelReady) {
            recordFailure("Download ${state.selectedModel.displayName} first.")
            return
        }
        if (state.watchFolderUri.isNullOrBlank()) {
            recordFailure("Pick the inbox folder to watch.")
            return
        }
        skippedUris.clear()
        _uiState.update {
            it.copy(
                watching = true,
                errorMessage = null,
                statusMessage = "Checking the inbox for new files…",
            )
        }
        ensureEngineLoaded()
        ensureWatchLoop()
        OrganizerService.start(app)
    }

    fun startWatchingOrThrow() {
        val state = _uiState.value
        if (!state.modelReady) throw ModelNotReadyException()
        if (state.watchFolderUri.isNullOrBlank()) throw MissingInboxFolderException()
        startWatching()
    }

    fun stopWatching() {
        stopWatchLoop(watchGeneration.get())
        OrganizerService.stop(app)
        _uiState.update { it.copy(watching = false, processingName = null, statusMessage = "Watching paused.") }
    }

    /** Starts a scan loop if one is not already running. Returns the generation the service should stop. */
    fun ensureWatchLoop(): Int {
        val running = watchJob
        if (running?.isActive == true && _uiState.value.watching) return watchGeneration.get()
        val generation = watchGeneration.incrementAndGet()
        watchJob?.cancel()
        watchJob = ioScope.launch {
            while (isActive && watchGeneration.get() == generation) {
                try {
                    processInboxOnce(maxFiles = 0)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    recordFailure("Inbox watch stopped on this pass", error)
                }
                delay(WATCH_POLL_MS)
            }
        }
        return generation
    }

    fun stopWatchLoop(generation: Int) {
        if (watchGeneration.get() != generation) return
        watchGeneration.incrementAndGet()
        watchJob?.cancel()
        watchJob = null
    }

    fun setWatchingFromService(watching: Boolean) {
        _uiState.update { it.copy(watching = watching) }
    }

    fun recordFailure(message: String, error: Throwable? = null) {
        val detail = buildString {
            append(message)
            val cause = error?.message?.trim().orEmpty()
            if (cause.isNotBlank() && !message.contains(cause)) {
                append(" — ")
                append(cause)
            }
        }
        _uiState.update {
            it.copy(
                engineBusy = false,
                processingName = null,
                errorMessage = detail,
            )
        }
    }

    private suspend fun skipFailedFile(uri: String, fileName: String, error: Throwable) {
        skippedUris.add(uri)
        runCatching {
            database.failedFileDao().upsert(
                FailedFile(
                    uri = uri,
                    fileName = fileName,
                    error = error.message.orEmpty(),
                    failedAt = System.currentTimeMillis(),
                ),
            )
        }
        recordFailure("Could not organize $fileName", error)
    }

    /**
     * Lists unsorted files in the inbox folder already chosen in the app.
     * Does not pick a new folder and does not move files.
     */
    suspend fun getInboxStatus(): InboxStatusSnapshot {
        hydrateFromPreferences()
        return buildInboxStatusUnlocked()
    }

    /**
     * Scans the already selected inbox folder and returns pending files.
     */
    suspend fun scanSelectedInbox(): InboxStatusSnapshot {
        val status = getInboxStatus()
        if (!status.folderSelected) throw MissingInboxFolderException()
        return status
    }

    /**
     * Scans the already selected inbox folder and files pending documents into category folders.
     * [maxFiles] of 0 means organize every pending file.
     */
    suspend fun organizeSelectedInbox(maxFiles: Int = 0): OrganizePassSnapshot {
        val status = getInboxStatus()
        if (!status.folderSelected) throw MissingInboxFolderException()
        if (!status.modelReady) throw ModelNotReadyException()
        ensureEngineLoadedAndWait()
        return processInboxOnce(maxFiles)
    }

    fun ensureEngineLoaded() {
        llmScope.launch {
            runCatching { ensureEngineLoadedAndWait() }
        }
    }

    suspend fun ensureEngineLoadedAndWait() {
        withContext(llmDispatcher) {
            llmMutex.withLock { loadEngineLocked() }
        }
    }

    private suspend fun loadEngineLocked() {
        val model = _uiState.value.selectedModel
        val path = downloader.modelFile(model).absolutePath
        if (classifier.isLoaded(path)) {
            _uiState.update { it.copy(engineReady = true) }
            return
        }
        _uiState.update {
            it.copy(engineBusy = true, statusMessage = "Loading ${model.displayName} into memory…")
        }
        try {
            classifier.load(model, path, app.cacheDir.path)
            _uiState.update {
                it.copy(
                    engineReady = true,
                    engineBusy = false,
                    statusMessage = "${model.displayName} is ready. New inbox files will be sorted by meaning.",
                    errorMessage = null,
                )
            }
        } catch (error: Exception) {
            _uiState.update {
                it.copy(engineReady = false, engineBusy = false)
            }
            recordFailure("Could not load ${model.displayName}", error)
            throw error
        }
    }

    suspend fun processInboxOnce(maxFiles: Int = 0): OrganizePassSnapshot {
        return processInboxOnceUnlocked(maxFiles)
    }

    private suspend fun hydrateFromPreferences() {
        val model = ModelCatalog.byId(preferences.selectedModelId.first())
        val uri = preferences.watchFolderUri.first()
        val folders = preferences.folders.first()
        val name = uri?.let { DocumentFile.fromTreeUri(app, Uri.parse(it))?.name }
        val modelReady = downloader.currentStatus(model) is DownloadStatus.Ready
        _uiState.update {
            it.copy(
                selectedModel = model,
                downloadTotal = model.expectedBytes,
                watchFolderUri = uri,
                watchFolderName = name,
                folders = folders,
                modelReady = modelReady,
            )
        }
    }

    private suspend fun buildInboxStatusUnlocked(): InboxStatusSnapshot {
        val state = _uiState.value
        val folderUri = state.watchFolderUri
        val folders = state.folders
        val categoryNames = folders.map { it.name }
        if (folderUri.isNullOrBlank()) {
            return InboxStatusSnapshot(
                folderSelected = false,
                folderName = "",
                pendingFileCount = 0,
                pendingFiles = emptyList(),
                categoryFolders = categoryNames,
                modelReady = state.modelReady,
                modelName = state.selectedModel.displayName,
                watching = state.watching,
                message = "No inbox folder is selected. Open Smart Organizer and choose a folder first.",
            )
        }
        val tree = Uri.parse(folderUri)
        val root = withContext(Dispatchers.IO) { scanner.root(tree) }
        if (root == null) {
            return InboxStatusSnapshot(
                folderSelected = false,
                folderName = state.watchFolderName.orEmpty(),
                pendingFileCount = 0,
                pendingFiles = emptyList(),
                categoryFolders = categoryNames,
                modelReady = state.modelReady,
                modelName = state.selectedModel.displayName,
                watching = state.watching,
                message = "Could not open the inbox folder. Open Smart Organizer and choose it again.",
            )
        }
        val listed = withContext(Dispatchers.IO) { scanner.listInbox(tree, categoryNames) }
        val pending = listed.filter { inboxFileNeedsSort(it) }
        val files = pending.map { file ->
            InboxFileSnapshot(
                name = file.name ?: "unnamed file",
                mimeType = file.type ?: "application/octet-stream",
                sizeBytes = file.length(),
            )
        }
        val folderName = root.name ?: state.watchFolderName ?: "inbox"
        val nextStep = when {
            !state.modelReady -> "The inbox has ${files.size} unsorted file(s). Download ${state.selectedModel.displayName} in Smart Organizer, then organize."
            files.isEmpty() -> "Inbox “$folderName” has no unsorted files."
            else -> "Inbox “$folderName” has ${files.size} unsorted file(s) ready to organize."
        }
        return InboxStatusSnapshot(
            folderSelected = true,
            folderName = folderName,
            pendingFileCount = files.size,
            pendingFiles = files,
            categoryFolders = categoryNames,
            modelReady = state.modelReady,
            modelName = state.selectedModel.displayName,
            watching = state.watching,
            message = nextStep,
        )
    }

    private suspend fun processInboxOnceUnlocked(maxFiles: Int): OrganizePassSnapshot {
        val folderUri = _uiState.value.watchFolderUri
        val folderName = _uiState.value.watchFolderName.orEmpty()
        if (folderUri.isNullOrBlank()) {
            return OrganizePassSnapshot(
                folderName = folderName,
                processedCount = 0,
                moved = emptyList(),
                failed = emptyList(),
                remainingCount = 0,
                message = "No inbox folder is selected.",
            )
        }
        return try {
            val tree = Uri.parse(folderUri)
            val root = withContext(Dispatchers.IO) { scanner.root(tree) }
                ?: run {
                    recordFailure("Could not open the inbox folder. Pick it again.")
                    return OrganizePassSnapshot(
                        folderName = folderName,
                        processedCount = 0,
                        moved = emptyList(),
                        failed = listOf("Could not open the inbox folder."),
                        remainingCount = 0,
                        message = "Could not open the inbox folder. Pick it again.",
                    )
                }
            val displayName = root.name ?: folderName.ifBlank { "inbox" }
            val folderNames = _uiState.value.folders.map { it.name }
            val listed = withContext(Dispatchers.IO) { scanner.listInbox(tree, folderNames) }
            val files = buildList {
                for (file in listed) {
                    if (inboxFileNeedsSort(file)) add(file)
                }
            }
            val limit = if (maxFiles > 0) maxFiles else files.size
            val toProcess = files.take(limit)
            val moved = mutableListOf<OrganizedFileSnapshot>()
            val failed = mutableListOf<String>()
            for (file in toProcess) {
                when (val result = processDocument(root, file)) {
                    is DocumentProcessResult.Moved -> moved += result.snapshot
                    is DocumentProcessResult.Failed -> failed += "${result.fileName}: ${result.error}"
                    DocumentProcessResult.Skipped -> Unit
                }
            }
            val remaining = (files.size - toProcess.size).coerceAtLeast(0)
            val message = when {
                toProcess.isEmpty() -> "No unsorted files in $displayName."
                failed.isEmpty() && remaining == 0 -> "Organized ${moved.size} file(s) in $displayName."
                failed.isEmpty() -> "Organized ${moved.size} file(s) in $displayName. $remaining still waiting."
                else -> "Organized ${moved.size} file(s) in $displayName. ${failed.size} failed."
            }
            OrganizePassSnapshot(
                folderName = displayName,
                processedCount = toProcess.size,
                moved = moved,
                failed = failed,
                remainingCount = remaining,
                message = message,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            recordFailure("Could not scan the inbox folder", error)
            OrganizePassSnapshot(
                folderName = folderName,
                processedCount = 0,
                moved = emptyList(),
                failed = listOf(error.message ?: "Could not scan the inbox folder"),
                remainingCount = 0,
                message = "Could not scan the inbox folder.",
            )
        }
    }

    private suspend fun processDocument(
        root: DocumentFile,
        file: DocumentFile,
    ): DocumentProcessResult {
        val fileUri = file.uri.toString()
        if (!processingUris.add(fileUri)) return DocumentProcessResult.Skipped
        if (!inboxFileNeedsSort(file)) {
            processingUris.remove(fileUri)
            return DocumentProcessResult.Skipped
        }

        val fileName = file.name ?: "unnamed file"
        _uiState.update { it.copy(processingName = fileName, statusMessage = "Reading $fileName…") }
        var preview: com.smartorganizer.agent.files.FilePreview? = null
        try {
            preview = withContext(Dispatchers.IO) { previewer.prepare(file) }
            val currentPreview = preview
            val model = _uiState.value.selectedModel
            val folders = _uiState.value.folders
            val classification = if (
                !model.supportsVision && currentPreview.extractedText.trim().length < MIN_OCR_CHARS
            ) {
                NoTextFallback.classify(currentPreview.displayName, currentPreview.mimeType, folders)
            } else {
                withContext(llmDispatcher) {
                    llmMutex.withLock {
                        val path = downloader.modelFile(model).absolutePath
                        if (!classifier.isLoaded(path)) {
                            classifier.load(model, path, app.cacheDir.path)
                            _uiState.update { it.copy(engineReady = true) }
                        }
                        _uiState.update {
                            it.copy(
                                engineBusy = true,
                                statusMessage = "${model.displayName} is classifying ${currentPreview.displayName}…",
                            )
                        }
                        classifier.classify(
                            fileName = currentPreview.displayName,
                            mimeType = currentPreview.mimeType,
                            imagePaths = currentPreview.imagePaths,
                            extractedText = currentPreview.extractedText,
                            folders = folders,
                        )
                    }
                }
            }
            val destination = withContext(Dispatchers.IO) {
                organizer.moveToFolder(root, file, classification.folder)
            }
            val organizedAt = System.currentTimeMillis()
            val existing = database.organizedFileDao().findByUri(fileUri)
            if (existing != null) {
                database.organizedFileDao().updateCorrection(
                    id = existing.id,
                    destinationUri = destination.uri.toString(),
                    destinationFolder = classification.folder,
                    category = categoryKey(classification.folder),
                    reason = classification.reason,
                    confidence = classification.confidence,
                    organizedAt = organizedAt,
                )
            } else {
                database.organizedFileDao().insert(
                    OrganizedFile(
                        originalName = currentPreview.displayName,
                        originalUri = fileUri,
                        destinationUri = destination.uri.toString(),
                        destinationFolder = classification.folder,
                        category = categoryKey(classification.folder),
                        mimeType = currentPreview.mimeType,
                        confidence = classification.confidence,
                        reason = classification.reason,
                        ocrSnippet = currentPreview.extractedText.take(500),
                        organizedAt = organizedAt,
                    ),
                )
            }
            _uiState.update {
                it.copy(
                    engineBusy = false,
                    processingName = null,
                    statusMessage = "${currentPreview.displayName} → ${classification.folder}",
                )
            }
            return DocumentProcessResult.Moved(
                OrganizedFileSnapshot(
                    fileName = currentPreview.displayName,
                    destinationFolder = classification.folder,
                    reason = classification.reason,
                    confidence = classification.confidence,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            skipFailedFile(fileUri, fileName, error)
            return DocumentProcessResult.Failed(fileName, error.message.orEmpty())
        } finally {
            preview?.cleanup()
            processingUris.remove(fileUri)
        }
    }

    private fun handleDownloadStatus(model: OrganizerModel, status: DownloadStatus) {
        when (status) {
            DownloadStatus.Idle -> Unit
            is DownloadStatus.Progress -> _uiState.update {
                it.copy(
                    downloading = true,
                    downloadBytes = status.bytes,
                    downloadTotal = status.total,
                    statusMessage = "Downloading ${model.displayName}… ${formatBytes(status.bytes)} / ${formatBytes(status.total)}",
                )
            }
            is DownloadStatus.Ready -> _uiState.update {
                it.copy(
                    downloading = false,
                    modelReady = true,
                    downloadBytes = status.path.let { path -> java.io.File(path).length() },
                    downloadTotal = model.expectedBytes,
                    statusMessage = "${model.displayName} is saved on this phone. You can use it offline now.",
                    errorMessage = null,
                )
            }
            is DownloadStatus.Failed -> {
                _uiState.update { it.copy(downloading = false) }
                recordFailure(status.message)
            }
        }
    }

    private fun formatBytes(value: Long): String {
        if (value < 1_000_000L) return "${value / 1024} KB"
        val mb = value / 1_000_000.0
        return if (mb >= 1000) String.format("%.2f GB", mb / 1000.0) else String.format("%.0f MB", mb)
    }

    companion object {
        private const val MIN_OCR_CHARS = 12
        private const val WATCH_POLL_MS = 6_000L
    }
}
