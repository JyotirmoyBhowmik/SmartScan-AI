package com.example.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.error.Failure
import com.example.core.ocr.OcrEngine
import com.example.core.network.GeminiService
import com.example.core.security.AuthManager
import com.example.core.security.EncryptionService
import com.example.core.storage.AppDatabase
import com.example.core.storage.Document
import com.example.core.storage.SyncJob
import com.example.core.utils.Either
import com.example.core.utils.ImageUtils
import com.example.core.utils.Validators
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class DecryptedDocument(
    val id: Int,
    val title: String,
    val originalFilePath: String,
    val extractedText: String,
    val summary: String?,
    val category: String,
    val tags: List<String>,
    val timestamp: Long
)

sealed interface SecurityUiState {
    object Unconfigured : SecurityUiState
    object Locked : SecurityUiState
    object Unlocked : SecurityUiState
    data class Error(val message: String) : SecurityUiState
}

sealed interface ScanUiState {
    object Idle : ScanUiState
    object ProcessingOCR : ScanUiState
    data class OcrSuccess(val originalBitmap: Bitmap, val extractedText: String) : ScanUiState
    data class Error(val message: String) : ScanUiState
}

sealed interface AnalyzeUiState {
    object Idle : AnalyzeUiState
    object Loading : AnalyzeUiState
    data class SummarySuccess(val summaryJsonString: String) : AnalyzeUiState
    data class QaSuccess(val qaHistory: List<Pair<String, String>>) : AnalyzeUiState
    data class ClassifySuccess(val label: String, val confidence: Double, val reason: String) : AnalyzeUiState
    data class Error(val message: String) : AnalyzeUiState
}

class MainViewModel(private val context: Context) : ViewModel() {

    private val db = AppDatabase.getDatabase(context)
    private val dao = db.scanDao()

    // --- State Flows ---
    private val _securityState = MutableStateFlow<SecurityUiState>(SecurityUiState.Locked)
    val securityState: StateFlow<SecurityUiState> = _securityState.asStateFlow()

    private val _scanState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val scanState: StateFlow<ScanUiState> = _scanState.asStateFlow()

    private val _analyzeState = MutableStateFlow<AnalyzeUiState>(AnalyzeUiState.Idle)
    val analyzeState: StateFlow<AnalyzeUiState> = _analyzeState.asStateFlow()

    // Decrypted live list of documents
    private val _decryptedDocuments = MutableStateFlow<List<DecryptedDocument>>(emptyList())
    val decryptedDocuments: StateFlow<List<DecryptedDocument>> = _decryptedDocuments.asStateFlow()

    // Active document selection
    private val _selectedDocument = MutableStateFlow<DecryptedDocument?>(null)
    val selectedDocument: StateFlow<DecryptedDocument?> = _selectedDocument.asStateFlow()

    // Gemini QA lists for active document: Question -> Answer
    private val _qaHistory = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val qaHistory: StateFlow<List<Pair<String, String>>> = _qaHistory.asStateFlow()

    // Connectivity Flag
    private val _isOnline = MutableStateFlow(false)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    // Pending offline jobs count
    private val _pendingSyncCount = MutableStateFlow(0)
    val pendingSyncCount: StateFlow<Int> = _pendingSyncCount.asStateFlow()

    init {
        checkSecurityInitialization()
        checkConnectivity()
        observeStoredDocuments()
        updatePendingSyncJobsCount()
    }

    // ==========================================
    // SECURITY HANDLERS
    // ==========================================
    
    fun checkSecurityInitialization() {
        if (!AuthManager.isPinSet(context)) {
            // No PIN set yet, default to Unconfigured so user can set one up if they wish
            AuthManager.unlockWithoutPin()
            _securityState.value = SecurityUiState.Unconfigured
        } else {
            if (AuthManager.isLocked()) {
                _securityState.value = SecurityUiState.Locked
            } else {
                _securityState.value = SecurityUiState.Unlocked
            }
        }
    }

    fun setupPIN(pin: String) {
        val validation = Validators.validatePIN(pin)
        if (validation is Either.Left) {
            _securityState.value = SecurityUiState.Error(validation.value)
            return
        }
        
        val success = AuthManager.setPin(context, pin)
        if (success) {
            _securityState.value = SecurityUiState.Unlocked
            decryptAndPropagateList()
        } else {
            _securityState.value = SecurityUiState.Error("Failed to set PIN. Please choose exactly 6 digits.")
        }
    }

    fun loginWithPIN(pin: String): Boolean {
        val success = AuthManager.verifyPin(context, pin)
        if (success) {
            _securityState.value = SecurityUiState.Unlocked
            decryptAndPropagateList()
            return true
        } else {
            _securityState.value = SecurityUiState.Error("Incorrect PIN entered. Please try again.")
            return false
        }
    }

    fun lockClient() {
        AuthManager.lock()
        _securityState.value = SecurityUiState.Locked
        // Clear in-memory sensitive data instantly
        _decryptedDocuments.value = emptyList()
        _selectedDocument.value = null
        _qaHistory.value = emptyList()
    }

    // ==========================================
    // DOCUMENT SCANNING & OCR
    // ==========================================

    fun processCapturedImage(bitmap: Bitmap) {
        _scanState.value = ScanUiState.ProcessingOCR
        viewModelScope.launch(Dispatchers.Default) {
            // Pre-process & format rotation fixes if any
            val ocrResult = OcrEngine.extractText(bitmap)
            if (ocrResult.isSuccess) {
                val text = ocrResult.getOrThrow()
                _scanState.value = ScanUiState.OcrSuccess(bitmap, text)
            } else {
                val errorMsg = ocrResult.exceptionOrNull()?.localizedMessage ?: "Failed to read text"
                _scanState.value = ScanUiState.Error(errorMsg)
            }
        }
    }

    fun saveScannedDocument(
        titleInput: String,
        extractedText: String,
        category: String,
        tagsInput: String,
        bitmap: Bitmap
    ) {
        val nameValidation = Validators.validateDocName(titleInput)
        if (nameValidation is Either.Left) {
            _scanState.value = ScanUiState.Error(nameValidation.value)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Compress & Save original image files to local encrypted storage location
                val fileName = "doc_${System.currentTimeMillis()}"
                val savedPath = ImageUtils.saveBitmapToFile(context, bitmap, fileName)
                
                // Secure Master Key
                val secretKey = AuthManager.getSecretKey()
                
                // Encrypt payload contents before insertion!
                val encryptedText = EncryptionService.encrypt(extractedText, secretKey)
                
                val newDoc = Document(
                    title = titleInput,
                    originalFilePath = savedPath,
                    extractedTextEncrypted = encryptedText,
                    summaryEncrypted = null, // To be fetched by Gemini
                    category = category,
                    tags = tagsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
                )
                
                val docId = dao.insertDocument(newDoc).toInt()
                
                // Add to offline sync task queue for automatic Gemini Analyzer execution!
                queueOfflineAnalysis(docId, titleInput)
                
                _scanState.value = ScanUiState.Idle
                decryptAndPropagateList()
            } catch (e: Exception) {
                _scanState.value = ScanUiState.Error("Failed to save secure document: ${e.localizedMessage}")
            }
        }
    }

    fun resetScanState() {
        _scanState.value = ScanUiState.Idle
    }

    // ==========================================
    // OFFLINE QUEUE AND SYNC ENGINE
    // ==========================================

    private suspend fun queueOfflineAnalysis(docId: Int, title: String) {
        val varsJson = JSONObject()
        varsJson.put("documentType", "Document")
        varsJson.put("language", "English")
        varsJson.put("maxPoints", "5")
        varsJson.put("schema", """{"title": "string", "date": "string", "keyPoints": "array of strings", "actionItems": "array of strings"}""")
        
        val job = SyncJob(
            documentId = docId,
            promptKey = "summarize",
            variablesJson = varsJson.toString()
        )
        dao.insertSyncJob(job)
        updatePendingSyncJobsCount()
        
        // If online, immediately trigger background sync!
        if (_isOnline.value) {
            triggerBackgroundSync()
        }
    }

    fun triggerBackgroundSync() {
        viewModelScope.launch(Dispatchers.IO) {
            val pending = dao.getPendingSyncJobs()
            if (pending.isEmpty()) return@launch
            
            for (job in pending) {
                val doc = dao.getDocumentById(job.documentId)
                if (doc != null) {
                    val secretKey = AuthManager.getSecretKey()
                    val decryptedText = try {
                        EncryptionService.decrypt(doc.extractedTextEncrypted, secretKey)
                    } catch (e: Exception) {
                        ""
                    }
                    
                    if (decryptedText.isNotEmpty()) {
                        // Load image bytes for multimodal context
                        val bitmap = BitmapFactory.decodeFile(doc.originalFilePath)
                        val imageBytes = if (bitmap != null) ImageUtils.compressImageToBytes(bitmap) else null
                        
                        val vars = mutableMapOf<String, String>()
                        val json = JSONObject(job.variablesJson)
                        json.keys().forEach { key ->
                            vars[key] = json.getString(key)
                        }
                        
                        // Execute Call
                        val result = GeminiService.analyze(
                            promptKey = job.promptKey,
                            variables = vars,
                            imageBytes = imageBytes
                        )
                        
                        if (result is Either.Right) {
                            val encryptedSummary = EncryptionService.encrypt(result.value, secretKey)
                            val updatedDoc = doc.copy(summaryEncrypted = encryptedSummary)
                            dao.updateDocument(updatedDoc)
                            dao.deleteSyncJobById(job.id)
                        } else {
                            // If failed, mark retry increment or skip to avoid looping
                            Log.e("SyncJob", "Failed sync task: ${(result as Either.Left).value.message}")
                            val updatedJob = job.copy(retryCount = job.retryCount + 1, status = "FAILED")
                            dao.updateSyncJob(updatedJob)
                        }
                    } else {
                        // Orphaned, clean up
                        dao.deleteSyncJobById(job.id)
                    }
                } else {
                    // Orphaned, clean up
                    dao.deleteSyncJobById(job.id)
                }
            }
            updatePendingSyncJobsCount()
            decryptAndPropagateList()
        }
    }

    private fun updatePendingSyncJobsCount() {
        viewModelScope.launch(Dispatchers.IO) {
            val pending = dao.getPendingSyncJobs()
            _pendingSyncCount.value = pending.size
        }
    }

    // ==========================================
    // GEMINI ANALYZER (SUITE)
    // ==========================================

    fun selectDocument(doc: DecryptedDocument?) {
        _selectedDocument.value = doc
        _qaHistory.value = emptyList()
        _analyzeState.value = AnalyzeUiState.Idle
    }

    fun analyzeDocumentDirectly() {
        val doc = _selectedDocument.value ?: return
        _analyzeState.value = AnalyzeUiState.Loading
        
        viewModelScope.launch(Dispatchers.IO) {
            val bitmap = BitmapFactory.decodeFile(doc.originalFilePath)
            val imageBytes = if (bitmap != null) ImageUtils.compressImageToBytes(bitmap) else null
            
            val vars = mapOf(
                "documentType" to doc.category,
                "language" to "English",
                "maxPoints" to "5",
                "schema" to """{"title": "string", "date": "string", "keyPoints": "array of strings", "actionItems": "array of strings"}"""
            )
            
            val result = GeminiService.analyze(
                promptKey = "summarize",
                variables = vars,
                imageBytes = imageBytes
            )
            
            when (result) {
                is Either.Right -> {
                    val summaryText = result.value
                    // Encrypt & Save to Room!
                    val secretKey = AuthManager.getSecretKey()
                    val encryptedSummary = EncryptionService.encrypt(summaryText, secretKey)
                    
                    val dbDoc = dao.getDocumentById(doc.id)
                    if (dbDoc != null) {
                        dao.updateDocument(dbDoc.copy(summaryEncrypted = encryptedSummary))
                    }
                    
                    _analyzeState.value = AnalyzeUiState.SummarySuccess(summaryText)
                    decryptAndPropagateList()
                    // Update active selected reference
                    val updatedSel = _decryptedDocuments.value.find { it.id == doc.id }
                    if (updatedSel != null) {
                        _selectedDocument.value = updatedSel
                    }
                }
                is Either.Left -> {
                    _analyzeState.value = AnalyzeUiState.Error(result.value.message)
                }
            }
        }
    }

    fun askQuestion(question: String) {
        val doc = _selectedDocument.value ?: return
        if (question.trim().isEmpty()) return
        
        // Append question to history immediately with loading indicator
        val currentHistory = _qaHistory.value.toMutableList()
        currentHistory.add(question to "Typing...")
        _qaHistory.value = currentHistory
        _analyzeState.value = AnalyzeUiState.Loading
        
        viewModelScope.launch(Dispatchers.IO) {
            val vars = mapOf(
                "extractedText" to doc.extractedText,
                "question" to question,
                "language" to "English"
            )
            
            val result = GeminiService.analyze(
                promptKey = "qa",
                variables = vars
            )
            
            val updatedHistory = _qaHistory.value.toMutableList()
            updatedHistory.removeLast() // Remove Typing indicator
            
            when (result) {
                is Either.Right -> {
                    updatedHistory.add(question to result.value)
                    _qaHistory.value = updatedHistory
                    _analyzeState.value = AnalyzeUiState.QaSuccess(updatedHistory)
                }
                is Either.Left -> {
                    updatedHistory.add(question to "Error: ${result.value.message}")
                    _qaHistory.value = updatedHistory
                    _analyzeState.value = AnalyzeUiState.Error(result.value.message)
                }
            }
        }
    }

    fun classifyDocument(categories: List<String>) {
        val doc = _selectedDocument.value ?: return
        _analyzeState.value = AnalyzeUiState.Loading
        
        viewModelScope.launch(Dispatchers.IO) {
            val vars = mapOf(
                "categories" to categories.joinToString(", ")
            )
            
            val result = GeminiService.analyze(
                promptKey = "classify",
                variables = vars
            )
            
            when (result) {
                is Either.Right -> {
                    try {
                        val json = JSONObject(result.value)
                        val label = json.optString("label", doc.category)
                        val confidence = json.optDouble("confidence", 0.0)
                        val reason = json.optString("reason", "No reason provided.")
                        
                        // Overwrite document category
                        val dbDoc = dao.getDocumentById(doc.id)
                        if (dbDoc != null) {
                            dao.updateDocument(dbDoc.copy(category = label))
                        }
                        
                        _analyzeState.value = AnalyzeUiState.ClassifySuccess(label, confidence, reason)
                        decryptAndPropagateList()
                        val updatedSel = _decryptedDocuments.value.find { it.id == doc.id }
                        if (updatedSel != null) {
                            _selectedDocument.value = updatedSel
                        }
                    } catch (e: Exception) {
                        _analyzeState.value = AnalyzeUiState.Error("Response was not raw JSON: ${result.value}")
                    }
                }
                is Either.Left -> {
                    _analyzeState.value = AnalyzeUiState.Error(result.value.message)
                }
            }
        }
    }

    // ==========================================
    // VAULT UTILITIES (CRUD + EXPORTS)
    // ==========================================

    private fun observeStoredDocuments() {
        viewModelScope.launch {
            dao.getAllDocuments().collect { docs ->
                decryptAndPropagateList(docs)
            }
        }
    }

    fun decryptAndPropagateList() {
        viewModelScope.launch(Dispatchers.IO) {
            val rawList = dao.getDocumentById(0) // Warm up
            val docs = AppDatabase.getDatabase(context).scanDao().getPendingSyncJobs() // Sync
            checkConnectivity() // Quick ping
            dao.getAllDocuments().collect { originalDocs ->
                decryptAndPropagateList(originalDocs)
            }
        }
    }

    private fun decryptAndPropagateList(docs: List<Document>) {
        viewModelScope.launch(Dispatchers.Default) {
            if (AuthManager.isLocked() && AuthManager.isPinSet(context)) {
                _decryptedDocuments.value = emptyList()
                return@launch
            }
            
            val secretKey = AuthManager.getSecretKey()
            val list = docs.map { doc ->
                val text = try {
                    EncryptionService.decrypt(doc.extractedTextEncrypted, secretKey)
                } catch (e: Exception) {
                    "[Encryption Failure: Unable to decrypt content]"
                }
                val summary = doc.summaryEncrypted?.let {
                    try {
                        EncryptionService.decrypt(it, secretKey)
                    } catch (e: Exception) {
                        "[Decryption Failure]"
                    }
                }
                
                DecryptedDocument(
                    id = doc.id,
                    title = doc.title,
                    originalFilePath = doc.originalFilePath,
                    extractedText = text,
                    summary = summary,
                    category = doc.category,
                    tags = if (doc.tags.isEmpty()) emptyList() else doc.tags.split(","),
                    timestamp = doc.timestamp
                )
            }
            _decryptedDocuments.value = list
            
            // Sync active selected document reference
            _selectedDocument.value?.let { current ->
                val updated = list.find { it.id == current.id }
                _selectedDocument.value = updated
            }
        }
    }

    fun deleteDocument(doc: DecryptedDocument) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Delete local image file first to prevent storage leakage
                val file = File(doc.originalFilePath)
                if (file.exists()) {
                    file.delete()
                }
                dao.deleteDocumentById(doc.id)
                _selectedDocument.value = null
                decryptAndPropagateList()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to delete file: ${e.localizedMessage}")
            }
        }
    }

    // ==========================================
    // SYSTEM INTEGRATION HELPERS
    // ==========================================

    @SuppressLint("MissingPermission")
    private fun checkConnectivity() {
        try {
            val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = connectivityManager.activeNetwork
            val capabilities = connectivityManager.getNetworkCapabilities(network)
            val hasInternet = capabilities != null && (
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            )
            _isOnline.value = hasInternet
            if (hasInternet) {
                triggerBackgroundSync()
            }
        } catch (e: Exception) {
            _isOnline.value = true // Safe fallback if permission is missing in testing contexts
        }
    }
}
