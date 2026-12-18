package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.SolveUiState
import com.example.data.createTempCameraImageUri
import com.example.ui.components.ProblemInputCard
import com.example.ui.components.SolutionCard
import com.example.ui.theme.CanvasTint
import com.example.ui.theme.IndigoContainer
import com.example.ui.theme.IndigoHairline
import com.example.ui.theme.IndigoSoftSurface

@Composable
fun NovaMindScreen(
    modifier: Modifier = Modifier,
    solverViewModel: MathSolverViewModel = viewModel(),
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()

    val inputState by solverViewModel.inputState.collectAsStateWithLifecycle()
    val solveState by solverViewModel.solveState.collectAsStateWithLifecycle()

    val imageLoadError = stringResource(R.string.error_image_load)
    val cameraPermissionError = stringResource(R.string.error_camera_permission)
    val cameraUnavailableError = stringResource(R.string.error_camera_unavailable)
    val noInputError = stringResource(R.string.error_no_input)

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            solverViewModel.attachImageFromUri(context, uri, imageLoadError)
        }
    }

    // Camera capture via FileProvider URI
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            solverViewModel.attachImageFromUri(context, uri, imageLoadError)
        }
        pendingCameraUri = null
    }

    fun launchCameraCapture() {
        try {
            val uri = createTempCameraImageUri(context)
            pendingCameraUri = uri
            cameraCaptureLauncher.launch(uri)
        } catch (_: Exception) {
            pendingCameraUri = null
            solverViewModel.showNotice(cameraUnavailableError)
        }
    }

    // Runtime camera permission launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            solverViewModel.showNotice(cameraPermissionError)
        }
    }

    // Gently scroll down when a solution finishes so students see the steps clearly
    LaunchedEffect(solveState) {
        if (solveState is SolveUiState.Success) {
            scrollState.animateScrollTo(scrollState.maxValue.coerceAtLeast(0))
        }
    }

    val isSolving = solveState is SolveUiState.Loading

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = CanvasTint,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            IndigoSoftSurface,
                            CanvasTint,
                            CanvasTint,
                        ),
                    ),
                )
                .drawBehind {
                    // Subtle academic dot grid across top header wash
                    val step = 28.dp.toPx()
                    val maxY = size.height * 0.28f
                    var y = step
                    while (y < maxY) {
                        val fade = (1f - (y / maxY)).coerceIn(0f, 1f)
                        var x = step
                        while (x < size.width) {
                            drawCircle(
                                color = IndigoHairline.copy(alpha = 0.42f * fade),
                                radius = 1.6.dp.toPx(),
                                center = Offset(x, y),
                            )
                            x += step
                        }
                        y += step
                    }
                }
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                NovaMindHeader()

                ProblemInputCard(
                    inputState = inputState,
                    isSolving = isSolving,
                    onTakePhotoClick = {
                        keyboardController?.hide()
                        val hasPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPermission) {
                            launchCameraCapture()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onUploadImageClick = {
                        keyboardController?.hide()
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onRemovePhotoClick = {
                        solverViewModel.removePhoto()
                    },
                    onToggleManualInput = {
                        solverViewModel.toggleManualInput()
                    },
                    onManualQuestionChange = { text ->
                        solverViewModel.updateManualQuestion(text)
                    },
                    onClearManualQuestion = {
                        solverViewModel.clearManualQuestion()
                    },
                    onSolveClick = {
                        keyboardController?.hide()
                        solverViewModel.solveStepByStep(noInputError)
                    },
                )

                SolutionCard(
                    solveState = solveState,
                    onRetryClick = {
                        keyboardController?.hide()
                        solverViewModel.solveStepByStep(noInputError)
                    },
                    onStartNewClick = {
                        solverViewModel.startNewProblem()
                    },
                )

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun NovaMindHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(IndigoContainer),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_novamind_icon),
                contentDescription = stringResource(R.string.cd_app_logo),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.app_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
