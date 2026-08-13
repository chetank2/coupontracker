package com.example.coupontracker.ui.fragment

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.bumptech.glide.Glide
import com.example.coupontracker.R
import com.example.coupontracker.data.model.Coupon
import com.example.coupontracker.databinding.FragmentAddBinding
import com.example.coupontracker.ui.viewmodel.AddCouponViewModel
import com.example.coupontracker.extraction.rules.CouponInfo
import com.example.coupontracker.util.CouponInputManager
import com.example.coupontracker.util.ExtractionLogBuffer
import com.example.coupontracker.util.SecurePreferencesManager
import com.example.coupontracker.data.preferences.SecureWriteResult
import com.example.coupontracker.data.util.DescriptionUtils
import com.example.coupontracker.util.ApiType
import com.example.coupontracker.llm.ModelDownloadManager
import com.example.coupontracker.llm.DownloadProgress
import com.example.coupontracker.llm.DownloadResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.datepicker.MaterialDatePicker
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.example.coupontracker.ui.modelsettings.ModelImportViewModel

@AndroidEntryPoint
class AddFragment : Fragment() {

    private var _binding: FragmentAddBinding? = null
    private val binding get() = _binding!!
    private val viewModel: AddCouponViewModel by viewModels()
    private var cameraExecutor: ExecutorService? = null
    private var imageUri: Uri? = null
    private var imageCapture: ImageCapture? = null
    @Inject lateinit var imageProcessor: com.example.coupontracker.util.ImageProcessor
    @Inject lateinit var couponInputManager: CouponInputManager
    private lateinit var sharedPreferences: SharedPreferences
    @Inject lateinit var securePreferencesManager: SecurePreferencesManager
    @Inject lateinit var modelDownloadManager: ModelDownloadManager
    private var modelStatusJob: Job? = null
    private val args: AddFragmentArgs by navArgs()
    private var isEditMode: Boolean = false
    private var hasBoundEditCoupon: Boolean = false

    companion object {
        private const val TAG = "AddFragment"
        private const val PREFS_NAME = "CouponTrackerPrefs"
        private const val DEFAULT_REMINDER_INDEX = 2
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startCamera()
        } else {
            ExtractionLogBuffer.appendWarning(TAG, "Camera permission denied")
            Toast.makeText(requireContext(), "Camera permission is required", Toast.LENGTH_SHORT).show()
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            imageUri = it
            ExtractionLogBuffer.appendInfo(TAG, "Gallery image selected: $it")
            viewModel.setImageUri(it)
            displaySelectedImage(it)
            processImageForCouponInfo(it)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAddBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        sharedPreferences = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // modelDownloadManager = ModelDownloadManager(requireContext()) // This line is removed as it's now injected
        val couponIdArg = args.couponId
        isEditMode = couponIdArg > 0

        if (isEditMode) {
            binding.toolbar.title = getString(R.string.edit_coupon)
            binding.saveButton.text = getString(R.string.update_coupon)
            binding.viewFinder.visibility = View.GONE
            binding.selectedImageView.visibility = View.INVISIBLE
            viewModel.loadCouponForEdit(couponIdArg)
        } else {
            setupCamera()
        }
        setupClickListeners()
        setupMistralApiSwitch()
        setupLlmOcrControls()
        setupReminderControls()
        observeViewModel()

        // Handle arguments from scanner
        args.couponInfo?.let { couponInfo ->
            populateFormWithCouponInfo(couponInfo)
        }

        args.imageUri?.let { uriString ->
            if (uriString.isNotEmpty()) {
                val uri = Uri.parse(uriString)
                imageUri = uri
                viewModel.setImageUri(uri)
                displaySelectedImage(uri)
            }
        }
    }

    private fun initializeImageProcessor() {
        val useMistralApi = securePreferencesManager.getBoolean(
            SecurePreferencesManager.KEY_USE_MISTRAL_API,
            false
        )
        if (useMistralApi) {
            Log.d(TAG, "Mistral API enabled")
        } else {
            Log.d(TAG, "Mistral API disabled")
        }

        // ImageProcessor is now injected via Hilt, no manual instantiation needed
        // imageProcessor = com.example.coupontracker.util.ImageProcessor(requireContext())
    }

    private fun setupMistralApiSwitch() {
        // Set initial state
        val useMistralApi = securePreferencesManager.getBoolean(
            SecurePreferencesManager.KEY_USE_MISTRAL_API,
            false
        )
        binding.mistralApiSwitch.isChecked = useMistralApi

        // Update visibility of API key input
        binding.mistralApiKeyLayout.visibility = if (useMistralApi) View.VISIBLE else View.GONE

        // Set initial API key value
        val apiKey = securePreferencesManager.getString(
            SecurePreferencesManager.KEY_MISTRAL_API_KEY,
            ""
        )
        binding.mistralApiKeyInput.setText(apiKey)

        // Handle switch changes
        binding.mistralApiSwitch.setOnCheckedChangeListener { _, isChecked ->
            binding.mistralApiKeyLayout.visibility = if (isChecked) View.VISIBLE else View.GONE

            // Save preference
            val write = securePreferencesManager.saveBoolean(
                SecurePreferencesManager.KEY_USE_MISTRAL_API,
                isChecked
            )
            if (write != SecureWriteResult.SUCCESS) {
                binding.mistralApiSwitch.isChecked = false
                Snackbar.make(binding.root, "Secure settings are unavailable", Snackbar.LENGTH_LONG).show()
                return@setOnCheckedChangeListener
            }
            Log.d(TAG, "Mistral API switch set to: $isChecked")

            // If turning off, reinitialize without API key
            if (!isChecked) {
                Log.d(TAG, "ImageProcessor reused from Hilt injection")
                // No need to reinstantiate - using injected instance

                // Show a message to the user
                Snackbar.make(binding.root, "Advanced reader disabled. Using the standard scanner.", Snackbar.LENGTH_SHORT).show()
            } else {
                // If turning on and we have a saved key, reinitialize with it
                val savedKey = securePreferencesManager.getString(
                    SecurePreferencesManager.KEY_MISTRAL_API_KEY
                )
                if (!savedKey.isNullOrBlank()) {
                    Log.d(TAG, "Using Hilt injected ImageProcessor with configured API key")
                    // No need to reinstantiate - using injected instance

                    // Show a message to the user
                    Snackbar.make(binding.root, "Advanced reader enabled with saved key.", Snackbar.LENGTH_SHORT).show()
                } else {
                    // Prompt user to enter an API key
                    Snackbar.make(binding.root, "Please enter an access key.", Snackbar.LENGTH_LONG).show()
                }
            }
        }

        // Handle API key changes
        binding.saveApiKeyButton.setOnClickListener {
            val newApiKey = binding.mistralApiKeyInput.text.toString()
            if (newApiKey.isBlank()) {
                Toast.makeText(requireContext(), "API key cannot be empty", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val write = securePreferencesManager.saveString(
                SecurePreferencesManager.KEY_MISTRAL_API_KEY,
                newApiKey
            )
            if (write != SecureWriteResult.SUCCESS) {
                Snackbar.make(binding.root, "Secure settings are unavailable", Snackbar.LENGTH_LONG).show()
                return@setOnClickListener
            }

            // ImageProcessor will use the new key automatically (Hilt injected)
            // No need to reinstantiate

            Snackbar.make(binding.root, "API key saved and activated", Snackbar.LENGTH_SHORT).show()

            // If we have an image already, reprocess it with the new API key
            imageUri?.let { uri ->
                Log.d(TAG, "Reprocessing existing image with new API key")
                processImageForCouponInfo(uri)
            }
        }
    }

    private fun setupCamera() {
        cameraExecutor = Executors.newSingleThreadExecutor()
        if (allPermissionsGranted()) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun setupClickListeners() {
        binding.toolbar.setNavigationOnClickListener {
            ExtractionLogBuffer.appendInfo(TAG, "Navigation back pressed")
            findNavController().navigateUp()
        }

        binding.captureButton.apply {
            visibility = if (isEditMode) View.GONE else View.VISIBLE
            setOnClickListener {
                ExtractionLogBuffer.appendInfo(TAG, "Capture button tapped")
                captureImage()
            }
        }

        binding.galleryButton.setOnClickListener {
            ExtractionLogBuffer.appendInfo(TAG, "Gallery button tapped")
            galleryLauncher.launch("image/*")
        }

        binding.expiryDateInput.setOnClickListener {
            showDatePicker()
        }

        binding.saveButton.setOnClickListener {
            ExtractionLogBuffer.appendInfo(TAG, "Save button tapped")
            saveCoupon()
        }

        binding.copyLogButton.setOnClickListener {
            copyExtractionLog()
        }

        binding.mistralInfoButton.setOnClickListener {
            showMistralApiInfo()
        }

    }

    private fun setupReminderControls() {
        val labels = resources.getStringArray(R.array.reminder_lead_time_labels)
        val minutes = resources.getIntArray(R.array.reminder_lead_time_minutes)
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels)
        binding.reminderLeadTimeInput.setAdapter(adapter)

        val initialEnabled = viewModel.isReminderEnabled()
        val initialMinutes = viewModel.getReminderLeadTimeMinutes()
        val initialIndex = if (initialMinutes != null) minutes.indexOf(initialMinutes) else -1

        if (initialIndex >= 0) {
            binding.reminderLeadTimeInput.setText(labels[initialIndex], false)
            binding.reminderLeadTimeInput.tag = initialIndex
        }

        binding.reminderSwitch.isChecked = initialEnabled
        binding.reminderLeadTimeLayout.isEnabled = initialEnabled
        binding.reminderLeadTimeInput.isEnabled = initialEnabled

        binding.reminderLeadTimeInput.setOnItemClickListener { _, _, position, _ ->
            val minutesValue = minutes.getOrNull(position)
            binding.reminderLeadTimeInput.tag = position
            viewModel.setReminderLeadTime(minutesValue)
            updateReminderSummary(minutesValue)
        }

        binding.reminderSwitch.setOnCheckedChangeListener { _, isChecked ->
            binding.reminderLeadTimeLayout.isEnabled = isChecked
            binding.reminderLeadTimeInput.isEnabled = isChecked
            viewModel.setReminderEnabled(isChecked)
            if (!isChecked) {
                binding.reminderLeadTimeInput.setText("", false)
                binding.reminderLeadTimeInput.tag = null
            } else {
                val index = (binding.reminderLeadTimeInput.tag as? Int)
                    ?: if (initialIndex >= 0) initialIndex else DEFAULT_REMINDER_INDEX
                val minutesValue = minutes.getOrNull(index)
                if (minutesValue != null) {
                    binding.reminderLeadTimeInput.setText(labels[index], false)
                    binding.reminderLeadTimeInput.tag = index
                    viewModel.setReminderLeadTime(minutesValue)
                }
            }
            updateReminderSummary(viewModel.getReminderLeadTimeMinutes())
        }

        updateReminderSummary(viewModel.getReminderLeadTimeMinutes())
    }

    private fun updateReminderSummary(leadTimeMinutes: Int?) {
        if (!viewModel.isReminderEnabled() || leadTimeMinutes == null) {
            binding.reminderDateText.text = getString(R.string.reminder_disabled_label)
            binding.reminderDateText.visibility = View.VISIBLE
            return
        }

        val reminderDate = viewModel.getReminderDate()
        if (reminderDate != null) {
            val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
            binding.reminderDateText.text =
                getString(R.string.reminder_scheduled_label, dateFormat.format(reminderDate))
        } else {
            binding.reminderDateText.text = getString(R.string.reminder_pending_label)
        }
        binding.reminderDateText.visibility = View.VISIBLE
    }

    private fun showMistralApiInfo() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("About the advanced reader")
            .setMessage(
                "The advanced reader can improve coupon scanning when you choose to connect it. " +
                "To use this feature, you need to:\n\n" +
                "1. Create an account with the provider\n" +
                "2. Generate an access key\n" +
                "3. Enter the key here\n\n" +
                "Note: The provider may charge based on usage."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun setupLlmOcrControls() {
        // Initialize secure preferences manager
        securePreferencesManager.initialize()
        securePreferencesManager.setSelectedApiType(ApiType.MODEL_BASED)
        
        // Set initial state
        updateLlmUiState()
        
        // Capture uses the model-based offline scanner. Qwen cleanup is controlled
        // from Settings and the coupon detail Clean action, not this legacy switch.
        binding.llmOcrSwitch.isEnabled = false
        
        // Setup info button
        binding.llmInfoButton.setOnClickListener {
            showLlmInfo()
        }
        
        // Setup download button
        binding.llmDownloadButton.setOnClickListener {
            ExtractionLogBuffer.appendInfo(TAG, "LLM download initiated")
            startModelDownload()
        }
        
        // Setup delete button
        binding.llmDeleteButton.setOnClickListener {
            ExtractionLogBuffer.appendInfo(TAG, "LLM delete requested")
            deleteModel()
        }
        
        // Setup WiFi-only switch
        binding.llmWifiOnlySwitch.setOnCheckedChangeListener { _, isChecked ->
            securePreferencesManager.setLlmDownloadWifiOnly(isChecked)
            Log.d(TAG, "LLM WiFi-only download set to: $isChecked")
            ExtractionLogBuffer.appendInfo(TAG, "LLM WiFi-only download set to $isChecked")
        }
    }
    
    private fun updateLlmUiState() {
        val llmSettings = securePreferencesManager.getLlmSettings()
        val cachedStatus = modelDownloadManager.getModelStatus()

        // Update switch states
        binding.llmOcrSwitch.isChecked = true
        binding.llmWifiOnlySwitch.isChecked = llmSettings.downloadWifiOnly

        // Update controls visibility
        updateLlmControlsVisibility(false)

        // Update status and buttons with cached data
        updateLlmStatusDisplay(cachedStatus)

        modelStatusJob?.cancel()

        val shouldShowVerification =
            cachedStatus.isDownloaded && !cachedStatus.isVerificationUpToDate
        if (shouldShowVerification) {
            showVerificationLoading(true)
        } else {
            showVerificationLoading(false)
        }

        modelStatusJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val refreshedStatus = modelDownloadManager.refreshModelStatus(
                    force = !cachedStatus.isVerificationUpToDate
                )
                if (isAdded) {
                    updateLlmStatusDisplay(refreshedStatus)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                Log.e(TAG, "Failed to refresh model status", e)
            } finally {
                if (isAdded) {
                    showVerificationLoading(false)
                }
            }
        }
    }
    
    private fun updateLlmControlsVisibility(enabled: Boolean) {
        binding.llmControlsLayout.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun showVerificationLoading(show: Boolean) {
        if (!isAdded) return

        if (show) {
            if (binding.llmDownloadProgress.visibility != View.VISIBLE) {
                binding.llmDownloadProgress.visibility = View.VISIBLE
            }
            binding.llmDownloadProgress.isIndeterminate = true
            binding.llmProgressText.visibility = View.VISIBLE
            binding.llmProgressText.text = getString(R.string.llm_verifying_model)
        } else {
            val isShowingVerification =
                binding.llmDownloadProgress.isIndeterminate &&
                    binding.llmProgressText.text == getString(R.string.llm_verifying_model)

            if (isShowingVerification) {
                binding.llmDownloadProgress.isIndeterminate = false
                binding.llmDownloadProgress.visibility = View.GONE
                binding.llmProgressText.visibility = View.GONE
                binding.llmProgressText.text = ""
            }
        }
    }

    private fun updateLlmStatusDisplay(modelStatus: com.example.coupontracker.llm.ModelStatus) {
        when {
            modelStatus.isDownloaded && !modelStatus.isVerificationUpToDate -> {
                binding.llmStatusText.text = getString(R.string.llm_verifying_model)
                binding.llmSizeText.text = ""
                binding.llmDownloadButton.visibility = View.GONE
                binding.llmDeleteButton.visibility = View.VISIBLE
                binding.llmStatusText.setTextColor(
                    ContextCompat.getColor(requireContext(), android.R.color.darker_gray)
                )
            }
            modelStatus.isDownloaded && modelStatus.filesPresent -> {
                binding.llmStatusText.text = "Offline reader ready (${modelStatus.version})"
                binding.llmSizeText.text = String.format("%.1f MB", modelStatus.sizeMB)
                binding.llmDownloadButton.visibility = View.GONE
                binding.llmDeleteButton.visibility = View.VISIBLE
                binding.llmStatusText.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.holo_green_dark))
            }
            modelStatus.isDownloaded && !modelStatus.filesPresent -> {
                binding.llmStatusText.text = "Offline reader needs setup again"
                binding.llmSizeText.text = ""
                binding.llmDownloadButton.visibility = View.VISIBLE
                binding.llmDeleteButton.visibility = View.VISIBLE
                binding.llmDownloadButton.text = "Set up again"
                binding.llmStatusText.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.holo_red_dark))
            }
            else -> {
                binding.llmStatusText.text = "Offline reader not set up"
                binding.llmSizeText.text = "~940 MB required"
                binding.llmDownloadButton.visibility = View.VISIBLE
                binding.llmDeleteButton.visibility = View.GONE
                binding.llmDownloadButton.text = "Set up offline scanning"
                binding.llmStatusText.setTextColor(ContextCompat.getColor(requireContext(), android.R.color.darker_gray))
            }
        }
    }
    
    private fun showLlmInfo() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("About offline scanning")
            .setMessage(
                "The offline coupon reader improves scanning for complex coupon screenshots. This feature:\n\n" +
                "• Works completely offline (no internet required)\n" +
                "• Provides better accuracy for complex coupons\n" +
                "• Understands context and layout\n" +
                "• Supports multiple languages\n" +
                "• Protects your privacy (all processing on-device)\n\n" +
                "Requirements:\n" +
                "• Android 8.0+ with 4GB+ RAM\n" +
                "• ~940 MB storage space\n" +
                "• WiFi connection for initial download\n\n" +
                "The reader is downloaded once and used offline for future coupon scanning."
            )
            .setPositiveButton("OK", null)
            .show()
    }
    
    private fun startModelDownload() {
        if (!isAdded) return
        
        // Show progress UI
        binding.llmDownloadProgress.visibility = View.VISIBLE
        binding.llmDownloadProgress.isIndeterminate = false
        binding.llmDownloadProgress.setProgressCompat(0, false)
        binding.llmProgressText.visibility = View.VISIBLE
        binding.llmDownloadButton.isEnabled = false
        binding.llmDownloadButton.text = "Downloading..."
        ExtractionLogBuffer.appendInfo(TAG, "LLM download started")
        
        lifecycleScope.launch {
            try {
                val result = modelDownloadManager.downloadQwen25Model { progress ->
                    // Update UI on main thread
                    if (isAdded) {
                        binding.llmDownloadProgress.setProgressCompat(progress.progressPercent, true)
                        binding.llmProgressText.text = progress.statusMessage
                        ExtractionLogBuffer.appendInfo(TAG, "LLM download progress: ${progress.progressPercent}% - ${progress.statusMessage}")
                    }
                }
                
                when (result) {
                    is DownloadResult.Success -> {
                        if (isAdded) {
                            binding.llmDownloadProgress.visibility = View.GONE
                            binding.llmProgressText.visibility = View.GONE
                            updateLlmUiState()
                            ExtractionLogBuffer.appendInfo(TAG, "LLM model download succeeded (${String.format("%.1f", result.modelSizeMB)} MB)")
                            
                            Snackbar.make(
                                binding.root,
                                "Offline reader downloaded successfully (${String.format("%.1f", result.modelSizeMB)} MB)",
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                    }
                    is DownloadResult.Error -> {
                        if (isAdded) {
                            binding.llmDownloadProgress.visibility = View.GONE
                            binding.llmProgressText.visibility = View.GONE
                            binding.llmDownloadButton.isEnabled = true
                            binding.llmDownloadButton.text = "Set up offline scanning"
                            ExtractionLogBuffer.appendError(TAG, "LLM model download failed: ${result.message}")
                            
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle("Download failed")
                                .setMessage("Failed to download the offline reader: ${result.message}")
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
                
            } catch (e: Exception) {
                if (isAdded) {
                    Log.e(TAG, "Model download error", e)
                    binding.llmDownloadProgress.visibility = View.GONE
                    binding.llmProgressText.visibility = View.GONE
                    binding.llmDownloadButton.isEnabled = true
                    binding.llmDownloadButton.text = "Set up offline scanning"
                    ExtractionLogBuffer.appendError(TAG, "LLM model download error", e)
                    
                    Snackbar.make(
                        binding.root,
                        "Download failed: ${e.message}",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
    
    private fun deleteModel() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete offline reader")
            .setMessage(
                "Are you sure you want to delete the offline coupon reader?\n\n" +
                "This will free up about 940 MB of storage space, but you'll need to download " +
                "it again to use offline scanning."
            )
            .setPositiveButton("Delete") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    val success = modelDownloadManager.deleteModel()
                    if (success) {
                        updateLlmUiState()
                        ExtractionLogBuffer.appendInfo(TAG, "LLM model deleted successfully")
                        Snackbar.make(binding.root, "Offline reader deleted", Snackbar.LENGTH_SHORT).show()
                    } else {
                        ExtractionLogBuffer.appendWarning(TAG, "Failed to delete LLM model")
                        Snackbar.make(binding.root, "Failed to delete offline reader", Snackbar.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.couponSaved.collect { saved ->
                    if (saved) {
                        ExtractionLogBuffer.appendInfo(TAG, "Coupon saved successfully: ${viewModel.couponId}")
                        findNavController().navigate(
                            AddFragmentDirections.actionAddToDetail(viewModel.couponId)
                        )
                        ExtractionLogBuffer.appendInfo(TAG, "Clearing logs after navigation")
                        ExtractionLogBuffer.clear()
                    }
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.error.collect { error ->
                    error?.let {
                        ExtractionLogBuffer.appendError(TAG, "Error from view model: $it")
                        Toast.makeText(requireContext(), it, Toast.LENGTH_SHORT).show()
                        viewModel.clearError()
                    }
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.couponForEdit.collect { coupon ->
                    if (coupon != null && !hasBoundEditCoupon) {
                        populateFormWithCoupon(coupon)
                        hasBoundEditCoupon = true
                    }
                }
            }
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(requireContext())

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .build()
                .also {
                    it.setSurfaceProvider(binding.viewFinder.surfaceProvider)
                }

            imageCapture = ImageCapture.Builder()
                .setTargetRotation(binding.viewFinder.display.rotation)
                .build()

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    viewLifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (exc: Exception) {
                Toast.makeText(requireContext(), "Failed to start camera", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun captureImage() {
        val imageCapture = imageCapture ?: return

        val name = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault())
            .format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
        }

        val outputOptions = ImageCapture.OutputFileOptions
            .Builder(requireContext().contentResolver,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues)
            .build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(requireContext()),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    output.savedUri?.let { uri ->
                        imageUri = uri
                        ExtractionLogBuffer.appendInfo(TAG, "Captured image saved: $uri")
                        viewModel.setImageUri(uri)
                        displaySelectedImage(uri)
                        processImageForCouponInfo(uri)
                    }
                }

                override fun onError(exc: ImageCaptureException) {
                    ExtractionLogBuffer.appendError(TAG, "Failed to capture image", exc)
                    Toast.makeText(requireContext(), "Failed to capture image", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun displaySelectedImage(uri: Uri) {
        // Hide the camera preview and show the selected image
        binding.viewFinder.visibility = View.GONE
        binding.selectedImageView.visibility = View.VISIBLE

        // Load the image using Glide
        Glide.with(requireContext())
            .load(uri)
            .placeholder(R.drawable.ic_image_placeholder)
            .error(R.drawable.ic_image_error)
            .centerCrop()
            .into(binding.selectedImageView)

        // Show a message to confirm image selection
        ExtractionLogBuffer.appendInfo(TAG, "Displaying selected image")
        Toast.makeText(requireContext(), "Image selected successfully", Toast.LENGTH_SHORT).show()
    }

    private fun processImageForCouponInfo(uri: Uri) {
        binding.processingIndicator.visibility = View.VISIBLE

        // Clear any previous error messages
        binding.errorText.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                ExtractionLogBuffer.appendInfo(TAG, "Processing image for coupon info: $uri")
                Log.d(TAG, "Processing image for coupon info: $uri")
                // Check if Mistral API is enabled and we have a key
                val useMistralApi = securePreferencesManager.getBoolean(
                    SecurePreferencesManager.KEY_USE_MISTRAL_API,
                    false
                )
                val apiKey = securePreferencesManager.getString(
                    SecurePreferencesManager.KEY_MISTRAL_API_KEY
                )

                if (useMistralApi && apiKey.isNullOrBlank()) {
                    Log.w(TAG, "Mistral API is enabled but no API key is set")
                    ExtractionLogBuffer.appendWarning(TAG, "Mistral API enabled but key missing")
                    binding.errorText.text = "Please set an access key"
                    binding.errorText.visibility = View.VISIBLE
                    Toast.makeText(requireContext(), "Please set an access key", Toast.LENGTH_SHORT).show()
                    binding.processingIndicator.visibility = View.GONE
                    return@launch
                }

                // Ensure ImageProcessor has the latest API key
                if (useMistralApi && !apiKey.isNullOrBlank()) {
                    Log.d(TAG, "Using Mistral API with configured key")
                } else {
                    Log.d(TAG, "Using default text extraction (no Mistral API)")
                }
                // ImageProcessor is now injected via Hilt, no manual instantiation needed

                val coupon = couponInputManager.processCouponFromImageUriWithPersistence(uri)
                ExtractionLogBuffer.appendInfo(TAG, "Coupon processing completed: store='${coupon.storeName}', description='${coupon.description}'")
                val cashbackDetail = DescriptionUtils.extractCashbackLine(coupon.description)
                val couponInfo = CouponInfo(
                    storeName = coupon.storeName,
                    description = coupon.description,
                    cashbackDetail = cashbackDetail,
                    redeemCode = coupon.redeemCode,
                    expiryDate = coupon.expiryDate,
                    category = coupon.category,
                    status = coupon.status,
                    discountType = when {
                        cashbackDetail?.contains("%") == true -> "PERCENTAGE"
                        cashbackDetail?.any { it.isDigit() } == true -> "AMOUNT"
                        else -> null
                    },
                    minimumPurchase = coupon.minimumPurchase,
                    maximumDiscount = coupon.maximumDiscount,
                    paymentMethod = coupon.paymentMethod,
                    platformType = coupon.platformType,
                    usageLimit = coupon.usageLimit
                )
                Log.d(TAG, "Extracted coupon info: $couponInfo")

                if (couponInfo.storeName.isBlank() && couponInfo.description.isBlank() &&
                    couponInfo.redeemCode.isNullOrBlank()) {
                    Log.w(TAG, "No coupon information was extracted")
                    ExtractionLogBuffer.appendWarning(TAG, "No coupon information extracted from image")
                    binding.errorText.text = "Could not extract coupon information from image. Try adjusting the image or entering details manually."
                    binding.errorText.visibility = View.VISIBLE
                    Toast.makeText(requireContext(), "Could not extract coupon information from image", Toast.LENGTH_SHORT).show()
                } else {
                    populateFormWithCouponInfo(couponInfo)
                    Toast.makeText(requireContext(), "Coupon information extracted successfully", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing image", e)
                ExtractionLogBuffer.appendError(TAG, "Error processing image", e)
                binding.errorText.text = "Error: ${e.message}"
                binding.errorText.visibility = View.VISIBLE
                Toast.makeText(requireContext(), "Failed to extract coupon information: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.processingIndicator.visibility = View.GONE
            }
        }
    }

    private fun populateFormWithCouponInfo(couponInfo: CouponInfo) {
        with(binding) {
            storeNameInput.setText(couponInfo.storeName)
            descriptionInput.setText(couponInfo.description)

            couponInfo.expiryDate?.let { date ->
                expiryDateInput.setText(SimpleDateFormat("MM/dd/yyyy", Locale.US).format(date))
                viewModel.setExpiryDate(date)
                updateReminderSummary(viewModel.getReminderLeadTimeMinutes())
            } ?: run {
                expiryDateInput.setText("")
                viewModel.setExpiryDate(null)
                updateReminderSummary(viewModel.getReminderLeadTimeMinutes())
            }


            couponInfo.redeemCode?.let { code ->
                redeemCodeInput.setText(code)
            }

            couponInfo.category?.let { category ->
                categoryInput.setText(category)
            }

            couponInfo.rating?.let { rating ->
                ratingInput.setText(rating)
            }

            couponInfo.status?.let { status ->
                statusInput.setText(status)
            }

            // Populate new fields
            couponInfo.minimumPurchase?.let { minPurchase ->
                minimumPurchaseInput.setText(minPurchase.toString())
            }

            couponInfo.maximumDiscount?.let { maxDiscount ->
                maximumDiscountInput.setText(maxDiscount.toString())
            }

            couponInfo.paymentMethod?.let { method ->
                paymentMethodInput.setText(method)
            }

            couponInfo.platformType?.let { platform ->
                platformTypeInput.setText(platform)
            }

            couponInfo.usageLimit?.let { limit ->
                usageLimitInput.setText(limit.toString())
            }
        }
    }

    private fun populateFormWithCoupon(coupon: Coupon) {
        val couponInfo = couponInputManager.toCouponInfo(coupon)
        populateFormWithCouponInfo(couponInfo)

        coupon.expiryDate?.let { date ->
            val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
            binding.expiryDateInput.setText(dateFormat.format(date))
            viewModel.setExpiryDate(date)
        }

        coupon.reminderDate?.let { reminder ->
            val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
            binding.reminderDateText.text = "Reminder set for: ${dateFormat.format(reminder)}"
            binding.reminderDateText.visibility = View.VISIBLE
            viewModel.setReminderDate(reminder)
        } ?: run {
            binding.reminderDateText.visibility = View.GONE
        }

        binding.priorityCheckbox.isChecked = coupon.isPriority
        viewModel.setPriority(coupon.isPriority)

        coupon.imageUri?.let { storedUri ->
            runCatching { Uri.parse(storedUri) }.getOrNull()?.let { uri ->
                imageUri = uri
                viewModel.setImageUri(uri)
                displaySelectedImage(uri)
            }
        }
    }

    private fun showDatePicker() {
        val datePicker = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Select Expiry Date")
            .setSelection(MaterialDatePicker.todayInUtcMilliseconds())
            .build()

        datePicker.addOnPositiveButtonClickListener { selection ->
            val date = Date(selection)
            val dateFormat = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
            binding.expiryDateInput.setText(dateFormat.format(date))
            viewModel.setExpiryDate(date)
            updateReminderSummary(viewModel.getReminderLeadTimeMinutes())
        }

        datePicker.show(parentFragmentManager, "DATE_PICKER")
    }

    private fun saveCoupon() {
        val storeName = binding.storeNameInput.text.toString()
        val description = binding.descriptionInput.text.toString()
        val redeemCode = binding.redeemCodeInput.text.toString()
        val category = binding.categoryInput.text.toString()
        val rating = binding.ratingInput.text.toString()
        val status = binding.statusInput.text.toString()

        // Get new fields
        val minimumPurchase = binding.minimumPurchaseInput.text.toString().toDoubleOrNull()
        val maximumDiscount = binding.maximumDiscountInput.text.toString().toDoubleOrNull()
        val paymentMethod = binding.paymentMethodInput.text.toString()
        val platformType = binding.platformTypeInput.text.toString()
        val usageLimit = binding.usageLimitInput.text.toString().toIntOrNull()
        val isPriority = binding.priorityCheckbox.isChecked

        if (storeName.isBlank() || description.isBlank()) {
            Toast.makeText(requireContext(), "Please fill all required fields", Toast.LENGTH_SHORT).show()
            return
        }

        // Set priority in view model
        viewModel.setPriority(isPriority)
        ExtractionLogBuffer.appendInfo(TAG, "Saving coupon: store='$storeName', description length=${description.length}")

        viewModel.saveCoupon(
            storeName = storeName,
            description = description,
            redeemCode = redeemCode.takeIf { it.isNotBlank() },
            category = category.takeIf { it.isNotBlank() },
            rating = rating.takeIf { it.isNotBlank() },
            status = status.takeIf { it.isNotBlank() },
            minimumPurchase = minimumPurchase,
            maximumDiscount = maximumDiscount,
            paymentMethod = paymentMethod.takeIf { it.isNotBlank() },
            platformType = platformType.takeIf { it.isNotBlank() },
            usageLimit = usageLimit
        )
    }

    private fun copyExtractionLog() {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val logText = ExtractionLogBuffer.getLogText().ifBlank { "No log data recorded yet." }
        val clip = ClipData.newPlainText("Coupon diagnostics", logText)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(requireContext(), "Diagnostic data copied", Toast.LENGTH_SHORT).show()
        ExtractionLogBuffer.appendInfo(TAG, "Log data copied to clipboard (${logText.length} chars)")
    }

    private fun allPermissionsGranted() = ContextCompat.checkSelfPermission(
        requireContext(),
        Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    override fun onDestroyView() {
        super.onDestroyView()
        cameraExecutor?.shutdown()
        modelStatusJob?.cancel()
        hasBoundEditCoupon = false
        _binding = null
    }
}
