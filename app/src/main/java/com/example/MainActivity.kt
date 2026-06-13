package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.core.security.AuthManager
import com.example.core.utils.PdfExporter
import com.example.ui.*
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        viewModel = MainViewModel(applicationContext)

        setContent {
            MyApplicationTheme {
                AppNavigator(viewModel = viewModel)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Lock the client automatically when backgrounded for enterprise security
        viewModel.lockClient()
    }
}

@Composable
fun AppNavigator(viewModel: MainViewModel) {
    val securityState by viewModel.securityState.collectAsState()
    val currentContext = LocalContext.current
    val scanState by viewModel.scanState.collectAsState()
    val rawDocuments by viewModel.decryptedDocuments.collectAsState()
    val selectedDoc by viewModel.selectedDocument.collectAsState()

    // Internal simple routing: "VAULT", "CAMERA", "DETAIL"
    var currentScreen by remember { mutableStateOf("VAULT") }

    // Synchronize currentScreen based on selectedDoc
    LaunchedEffect(selectedDoc) {
        if (selectedDoc != null) {
            currentScreen = "DETAIL"
        } else if (currentScreen == "DETAIL") {
            currentScreen = "VAULT"
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when (securityState) {
            is SecurityUiState.Unconfigured -> {
                LockScreen(
                    title = "Set Up Your Encryption PIN",
                    subtitle = "Enter a 6-digit PIN to establish your secure local document vault.",
                    isSetup = true,
                    onPinEntered = { pin -> viewModel.setupPIN(pin) }
                )
            }
            is SecurityUiState.Locked -> {
                LockScreen(
                    title = "Vault Locked",
                    subtitle = "Enter your 6-digit passcode to decrypt documents.",
                    isSetup = false,
                    onPinEntered = { pin -> viewModel.loginWithPIN(pin) }
                )
            }
            is SecurityUiState.Error -> {
                LockScreen(
                    title = "Authentication Failure",
                    subtitle = (securityState as SecurityUiState.Error).message,
                    isSetup = !AuthManager.isPinSet(currentContext),
                    onPinEntered = { pin -> 
                        if (AuthManager.isPinSet(currentContext)) {
                            viewModel.loginWithPIN(pin)
                        } else {
                            viewModel.setupPIN(pin)
                        }
                    },
                    errorMessage = (securityState as SecurityUiState.Error).message
                )
            }
            is SecurityUiState.Unlocked -> {
                AnimatedContent(
                    targetState = currentScreen,
                    transitionSpec = {
                        slideInHorizontally { it } + fadeIn() togetherWith
                                slideOutHorizontally { -it } + fadeOut()
                    },
                    label = "NavigationTransition"
                ) { screen ->
                    when (screen) {
                        "VAULT" -> {
                            VaultDashboard(
                                viewModel = viewModel,
                                onNavigateToScan = { currentScreen = "CAMERA" }
                            )
                        }
                        "CAMERA" -> {
                            CameraScreen(
                                viewModel = viewModel,
                                onBack = { currentScreen = "VAULT" }
                            )
                        }
                        "DETAIL" -> {
                            DocumentDetailScreen(
                                viewModel = viewModel,
                                onBack = {
                                    viewModel.selectDocument(null)
                                    currentScreen = "VAULT"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// SCREEN 1: SECURITY GATE (LOCK SCREEN)
// ==========================================

@Composable
fun LockScreen(
    title: String,
    subtitle: String,
    isSetup: Boolean,
    onPinEntered: (String) -> Unit,
    errorMessage: String? = null
) {
    var pinValue by remember { mutableStateOf("") }
    val maxPinLength = 6
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(modifier = Modifier.height(40.dp))
        
        // Header Logo icon
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "Lock Shield Logo",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(38.dp)
            )
        }
        
        Spacer(modifier = Modifier.height(28.dp))
        
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        
        Spacer(modifier = Modifier.height(10.dp))
        
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = if (errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        
        Spacer(modifier = Modifier.height(36.dp))
        
        // PIN Visual dots indication indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until maxPinLength) {
                val filled = i < pinValue.length
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (filled) MaterialTheme.colorScheme.primary 
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            shape = CircleShape
                        )
                )
            }
        }
        
        Spacer(modifier = Modifier.height(48.dp))
        
        // 3x4 Grid Keyboard numerical Keypad
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val keys = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("Clear", "0", "OK")
            )
            
            for (row in keys) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    for (key in row) {
                        Button(
                            onClick = {
                                if (key == "Clear") {
                                    if (pinValue.isNotEmpty()) {
                                        pinValue = pinValue.dropLast(1)
                                    }
                                } else if (key == "OK") {
                                    if (pinValue.length == maxPinLength) {
                                        onPinEntered(pinValue)
                                        pinValue = ""
                                    } else {
                                        Toast.makeText(context, "PIN must be exactly 6 digits.", Toast.LENGTH_SHORT).show()
                                    }
                                } else {
                                    if (pinValue.length < maxPinLength) {
                                        pinValue += key
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (key == "OK") MaterialTheme.colorScheme.primary 
                                                else if (key == "Clear") MaterialTheme.colorScheme.errorContainer
                                                else MaterialTheme.colorScheme.surface,
                                contentColor = if (key == "OK") MaterialTheme.colorScheme.onPrimary 
                                                else if (key == "Clear") MaterialTheme.colorScheme.onErrorContainer
                                                else MaterialTheme.colorScheme.onSurface
                            ),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(76.dp)
                                .border(
                                    width = 1.dp,
                                    color = if (key == "OK" || key == "Clear") Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                )
                                .testTag("keypad_${key.lowercase()}")
                        ) {
                            Text(
                                text = key,
                                fontSize = if (key.length > 1) 12.sp else 22.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(30.dp))
    }
}

// ==========================================
// SCREEN 2: VAULT DASHBOARD
// ==========================================

@Composable
fun VaultDashboard(
    viewModel: MainViewModel,
    onNavigateToScan: () -> Unit
) {
    val documents by viewModel.decryptedDocuments.collectAsState()
    val isOnline by viewModel.isOnline.collectAsState()
    val pendingSyncCount by viewModel.pendingSyncCount.collectAsState()
    
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    
    val categories = listOf("All", "Receipt", "Invoice", "Legal", "Business", "Other")

    val filteredDocs = documents.filter { doc ->
        val matchesSearch = doc.title.contains(searchQuery, ignoreCase = true) || 
                            doc.tags.any { it.contains(searchQuery, ignoreCase = true) }
        val matchesCategory = selectedCategory == "All" || doc.category.equals(selectedCategory, ignoreCase = true)
        matchesSearch && matchesCategory
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNavigateToScan,
                icon = { Icon(Icons.Filled.AddAPhoto, contentDescription = "Camera Icon") },
                text = { Text("Smart Scan") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .testTag("scan_floating_button")
                    .padding(8.dp)
            )
        },
        bottomBar = {
            // Subtle, luxurious brand branding mark
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Shield",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "AES-256 Vault Active",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { viewModel.lockClient() },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = "Lock icon", modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Lock Vault", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Enterprise Offline Banner Bar
            if (!isOnline || pendingSyncCount > 0) {
                Surface(
                    color = if (!isOnline) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = if (!isOnline) Icons.Filled.CloudOff else Icons.Filled.Sync,
                                contentDescription = "Sync state",
                                tint = if (!isOnline) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (!isOnline) "Offline Mode. Gemini analysis queued." 
                                       else "$pendingSyncCount analyzer tasks pending sync...",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!isOnline) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (isOnline) {
                            TextButton(
                                onClick = { viewModel.triggerBackgroundSync() },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            ) {
                                Text("Sync Now", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Top Header App branding Panel
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "SmartScan AI",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Gemini Powered Documents Vault",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Search Bar Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search title, tags, index...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search Icon") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("search_field"),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Horizontal Categories slider pills
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(categories) { cat ->
                    val selected = selectedCategory == cat
                    FilterChip(
                        selected = selected,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Live Vault listing
            if (filteredDocs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = "Empty folder",
                            tint = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(80.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (searchQuery.isNotEmpty()) "No Matching Documents" else "Vault is Empty",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (searchQuery.isNotEmpty()) "Try checking the spelling or query tags." 
                                   else "Tap 'Smart Scan' below to extract and analyze documents.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        )
                        if (searchQuery.isEmpty()) {
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(onClick = onNavigateToScan) {
                                Icon(Icons.Filled.Camera, contentDescription = "Camera Icon")
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Scan First Document")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredDocs, key = { it.id }) { doc ->
                        DocumentCard(doc = doc, onClick = { viewModel.selectDocument(doc) })
                    }
                }
            }
        }
    }
}

@Composable
fun DocumentCard(
    doc: DecryptedDocument,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("document_card_${doc.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Local physical image thumbnail fallback representation
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                val file = File(doc.originalFilePath)
                if (file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = "Doc thumbnail",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Description,
                        contentDescription = "Fallback Doc Icon",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(12.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = doc.title,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = doc.category,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(4.dp))
                
                Text(
                    text = doc.extractedText.replace("\n", " "),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    overflow = TextOverflow.Ellipsis
                )
                
                Spacer(modifier = Modifier.height(6.dp))
                val dateStr = SimpleDateFormat("MMM d, yyyy · H:mm", Locale.getDefault()).format(Date(doc.timestamp))
                
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = dateStr,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                    
                    if (doc.summary != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "AI Ready info flag",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("AI Analyzed", fontSize = 9.sp, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// SCREEN 3: HIGH-FIDELITY CAMERA SCREEN (WITH MOCK SCAN FALLBACK)
// ==========================================

@Composable
fun CameraScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val scanState by viewModel.scanState.collectAsState()
    val context = LocalContext.current
    
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Modal state for confirmation before saving DB
    var showConfirmationDialog by remember { mutableStateOf(false) }
    var detectedText by remember { mutableStateOf("") }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Dialog state controllers
    var formTitle by remember { mutableStateOf("") }
    var formCategory by remember { mutableStateOf("Receipt") }
    var formTags by remember { mutableStateOf("") }

    LaunchedEffect(scanState) {
        if (scanState is ScanUiState.OcrSuccess) {
            val success = scanState as ScanUiState.OcrSuccess
            capturedBitmap = success.originalBitmap
            detectedText = success.extractedText
            
            // Smart pre-fill template properties
            formTitle = "Doc_${System.currentTimeMillis().toString().takeLast(6)}"
            if (detectedText.contains("coffee", ignoreCase = true) || detectedText.contains("subtotal", ignoreCase = true)) {
                formCategory = "Receipt"
                formTags = "dining, receipts"
            } else if (detectedText.contains("invoice", ignoreCase = true) || detectedText.contains("due", ignoreCase = true)) {
                formCategory = "Invoice"
                formTags = "business, finances"
            } else {
                formCategory = "Legal"
                formTags = "agreement, nda"
            }
            showConfirmationDialog = true
        }
    }

    Scaffold { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            // Document Scanner sweeping overlay laser simulation animation
            var sweepYOffset by remember { mutableStateOf(0f) }
            val pulseTransition = rememberInfiniteTransition(label = "pulse")
            val animatedPosition by pulseTransition.animateFloat(
                initialValue = 0.15f,
                targetValue = 0.85f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2800, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "scanner_sweep"
            )

            // High aesthetic Mock Scanner overlay card/view (highly robust for environments / denials!)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().statusBarsPadding(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.DarkGray)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back icon button", tint = Color.White)
                    }
                    Text("Secure Document Capture", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Box(modifier = Modifier.size(48.dp)) // Equalizer space
                }

                // Centered dynamic document overlay laser beam target box container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(350.dp)
                        .border(width = 2.dp, color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(16.dp))
                        .padding(4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.DocumentScanner,
                            contentDescription = "Scanner design",
                            tint = Color.White,
                            modifier = Modifier.size(54.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Align Document inside Frame", color = Color.LightGray, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (scanState is ScanUiState.ProcessingOCR) {
                            Text("Processing OCR...", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    // Simulated Laser Sweeper Beam
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .fillMaxHeight(0.015f)
                            .align(
                                Alignment.TopCenter
                            )
                            .offset(y = (320 * animatedPosition).dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0xFF03DAC6), Color.Transparent)
                                )
                            )
                    )
                }

                // Bottom Simulated Templates Selection row (enabling OCR/Gemini features 100% of cases!)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                ) {
                    Text(
                        text = "Or, simulation mock scanning presets (No hardware camera required):",
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val receiptMockText = """
                                    COFFEE HOUSE
                                    123 MAIN STREET
                                    
                                    1x LATTE        ${'$'}4.50
                                    1x CROISSANT    ${'$'}3.75
                                    
                                    SUBTOTAL:       ${'$'}8.25
                                    TAX (8%):       ${'$'}0.66
                                    TOTAL:          ${'$'}8.91
                                    
                                    THANK YOU FOR VISITING!
                                    Email: customer@coffeehouse.com
                                    Phone: 555-019-2834
                                """.trimIndent()
                                // Generate mock small blank bitmap to satisfy signature
                                val bm = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                                viewModel.processCapturedImage(bm)
                                // Pre-fill text with templates directly
                                viewModel.saveScannedDocument(
                                    "Coffee Receipt",
                                    receiptMockText,
                                    "Receipt",
                                    "coffee, dining",
                                    bm
                                )
                                Toast.makeText(context, "Scanned Receipt Mock document saved successfully!", Toast.LENGTH_SHORT).show()
                                onBack()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f).testTag("scan_preset_receipt"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("Coffee Receipt", fontSize = 10.sp, maxLines = 1)
                        }

                        Button(
                            onClick = {
                                val invoiceMockText = """
                                    ACME INDUSTRIAL CORP INVOICE
                                    Invoice #: INV-2026-004
                                    Issue Date: June 13, 2026
                                    Due Date: July 13, 2026
                                    
                                    Description:
                                    Cloud Storage Consulting - 10 hrs @ ${'$'}150/hr
                                    Total Amount Due: ${'$'}1,500.00
                                    
                                    Please send bank wire.
                                    support@acmeconsulting.com
                                    Contact: +1-415-555-2671
                                """.trimIndent()
                                val bm = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                                viewModel.processCapturedImage(bm)
                                viewModel.saveScannedDocument(
                                    "Acme invoice",
                                    invoiceMockText,
                                    "Invoice",
                                    "acme, cloud",
                                    bm
                                )
                                Toast.makeText(context, "Scanned Invoice Mock document saved successfully!", Toast.LENGTH_SHORT).show()
                                onBack()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f).testTag("scan_preset_invoice"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("Acme Invoice", fontSize = 10.sp, maxLines = 1)
                        }

                        Button(
                            onClick = {
                                val ndaMockText = """
                                    MUTUAL NON-DISCLOSURE AGREEMENT
                                    This NDA is made on 2026-06-13 by Disclosing Party (SmartScan AI) and Receiving Party (John Doe).
                                    
                                    Recipient agrees to safeguard all technical, business, and source code disclosures shared during consulting talks.
                                    
                                    Signatures:
                                    SmartScan CEO
                                    John Doe (j.doe@workplace.com)
                                """.trimIndent()
                                val bm = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                                viewModel.processCapturedImage(bm)
                                viewModel.saveScannedDocument(
                                    "Company NDA",
                                    ndaMockText,
                                    "Legal",
                                    "legal, consulting",
                                    bm
                                )
                                Toast.makeText(context, "Scanned Legal NDA document saved successfully!", Toast.LENGTH_SHORT).show()
                                onBack()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.weight(1f).testTag("scan_preset_nda"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("Mutual NDA", fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }

            // OCR Extracted confirmation overlay dialog
            if (showConfirmationDialog) {
                AlertDialog(
                    onDismissRequest = { showConfirmationDialog = false },
                    title = { Text("Confirm Scanned Text", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        ) {
                            OutlinedTextField(
                                value = formTitle,
                                onValueChange = { formTitle = it },
                                label = { Text("Document Title") }
                            )

                            // Quick Category Selector dropdown spinner simulations
                            Text("Select Category", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val itemsList = listOf("Receipt", "Invoice", "Legal", "Business", "Other")
                                itemsList.forEach { cat ->
                                    val checked = formCategory == cat
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { formCategory = cat }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = cat,
                                            fontSize = 10.sp,
                                            color = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = formTags,
                                onValueChange = { formTags = it },
                                label = { Text("Comma Tags (comma separated)") },
                                placeholder = { Text("invoice, cloud, taxes") }
                            )

                            Text("Detected Text Preview:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Surface(
                                tonalElevation = 3.dp,
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth().height(120.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                ScrollableColumn {
                                    Text(
                                        text = detectedText,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                if (capturedBitmap != null) {
                                    viewModel.saveScannedDocument(
                                        formTitle,
                                        detectedText,
                                        formCategory,
                                        formTags,
                                        capturedBitmap!!
                                    )
                                }
                                showConfirmationDialog = false
                                viewModel.resetScanState()
                                onBack()
                            }
                        ) {
                            Text("Save Encrypted")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                showConfirmationDialog = false
                                viewModel.resetScanState()
                            }
                        ) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

// ==========================================
// SCREEN 4: DETAILED SMART RESULTS COMPONENT
// ==========================================

@Composable
fun DocumentDetailScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val doc by viewModel.selectedDocument.collectAsState()
    val isOnline by viewModel.isOnline.collectAsState()
    val analyzeState by viewModel.analyzeState.collectAsState()
    val qaHistory by viewModel.qaHistory.collectAsState()
    val context = LocalContext.current

    val document = doc ?: return

    var activeTab by remember { mutableStateOf("TEXT") } // "TEXT", "GEMINI"
    var questionText by remember { mutableStateOf("") }
    var currentClassifyLabel by remember { mutableStateOf<String?>(null) }
    var showClassifyResult by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back icon button")
                    }
                    Text(
                        text = document.title,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    )
                    IconButton(
                        onClick = {
                            viewModel.deleteDocument(document)
                            Toast.makeText(context, "Document Deleted", Toast.LENGTH_SHORT).show()
                            onBack()
                        },
                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete document")
                    }
                }
            }
        },
        bottomBar = {
            // Document actions panel
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            // Copy text to clipboard
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("Extracted Text", document.extractedText)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Extracted text copied to clipboard!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CopyAll, contentDescription = "Copy")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy Text", fontSize = 11.sp)
                    }

                    Button(
                        onClick = {
                            // Generate & Share PDF
                            PdfExporter.exportAndShare(
                                context,
                                document.title,
                                document.extractedText,
                                document.summary
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f).testTag("pdf_export_button")
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = "PDF icon")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pdf Share", fontSize = 11.sp)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Secondary tag identifiers rows
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = document.category,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                
                document.tags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Tab Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                    .padding(4.dp)
            ) {
                val tabs = listOf(
                    "TEXT" to "Extracted OCR text" to Icons.Filled.Description,
                    "GEMINI" to "Google Gemini AI" to Icons.Filled.AutoAwesome
                )
                for (tabItem in tabs) {
                    val id = tabItem.first.first
                    val label = tabItem.first.second
                    val icon = tabItem.second
                    val active = activeTab == id
                    
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { activeTab = id }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Body Display View switcher
            if (activeTab == "TEXT") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(12.dp)
                ) {
                    ScrollableColumn {
                        Text(
                            text = document.extractedText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().testTag("extracted_text_field")
                        )
                    }
                }
            } else {
                // GEMINI SPACE
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // SUMMARY CARD section
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth().testTag("ai_summary_card"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = "Gemini Spark Indicator",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Gemini Document Summary",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    
                                    if (analyzeState is AnalyzeUiState.Loading) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    }
                                }

                                Divider(modifier = Modifier.padding(vertical = 12.dp))

                                if (document.summary != null) {
                                    // Parse Markdown summary simulation beautifully
                                    Text(
                                        text = document.summary ?: "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "No Summary analysis generated yet.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Button(
                                            onClick = { viewModel.analyzeDocumentDirectly() },
                                            enabled = isOnline,
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                                        ) {
                                            Icon(Icons.Filled.Psychology, contentDescription = "AI summarize")
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Summarize with Gemini AI")
                                        }
                                        if (!isOnline) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text("No Internet connection. Sync is queued.", fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Smart interactive categorization
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Trigger Smart AI Category Refinement", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            viewModel.classifyDocument(listOf("Receipt", "Invoice", "NDA", "Legal contract", "Medical record", "ID Verification"))
                                        },
                                        enabled = isOnline,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Filled.LabelImportant, contentDescription = "Classify")
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Re-Assess Category with AI")
                                    }
                                }
                                
                                when (analyzeState) {
                                    is AnalyzeUiState.ClassifySuccess -> {
                                        val c = analyzeState as AnalyzeUiState.ClassifySuccess
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Column {
                                            Row {
                                                Text("Matched: ", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                Text("${c.label} (${(c.confidence*100).toInt()}% confidence)", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                            }
                                            Text("Reason: ${c.reason}", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                                        }
                                    }
                                    else -> {}
                                }
                            }
                        }
                    }

                    // ASK QUESTIONS FEED (CONVERSATION HUB)
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Ask a Question About This Doc",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text("Ask Gemini detailed lookup variables in the text, legal anomalies, sums, etc.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                
                                Spacer(modifier = Modifier.height(12.dp))

                                // Q&A conversation items column
                                if (qaHistory.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(80.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "No questions asked. Ask below!",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                    }
                                } else {
                                    qaHistory.forEach { qa ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp)
                                        ) {
                                            // User Question
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                                        .padding(10.dp)
                                                ) {
                                                    Text(qa.first, fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            // Gemini Answer
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                                        .padding(10.dp)
                                                ) {
                                                    Text(qa.second, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(10.dp))
                                        }
                                    }
                                }

                                Divider(modifier = Modifier.padding(vertical = 8.dp))

                                // Ask Question input bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = questionText,
                                        onValueChange = { questionText = it },
                                        placeholder = { Text("Does this receipt have coffee?...", fontSize = 11.sp) },
                                        modifier = Modifier.weight(1f).testTag("qa_input_field"),
                                        shape = RoundedCornerShape(50.dp),
                                        maxLines = 1,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = {
                                            if (questionText.isNotEmpty()) {
                                                viewModel.askQuestion(questionText)
                                                questionText = ""
                                            }
                                        })
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        onClick = {
                                            if (questionText.isNotEmpty()) {
                                                viewModel.askQuestion(questionText)
                                                questionText = ""
                                            }
                                        },
                                        enabled = isOnline,
                                        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                                        modifier = Modifier.size(48.dp).clip(CircleShape)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Query Gemini submit")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// CUSTOM SCROLLABLE COLUMN UTILS
// ==========================================

@Composable
fun ScrollableColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        content = content
    )
}
