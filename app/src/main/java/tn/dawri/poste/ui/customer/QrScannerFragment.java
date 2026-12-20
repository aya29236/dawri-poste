package tn.dawri.poste.ui.customer;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.LocationCompatHelper;
import tn.dawri.poste.core.QrUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentQrScannerBinding;

/**
 * Offline-ready CameraX + bundled ML Kit QR Scanner for branch check-in.
 * Enforces DAWRI:vN:<branchId>:<token> format, LocationCompat.isMock(), and GPS accuracy <= 75m.
 */
public class QrScannerFragment extends Fragment {
    private static final int MAX_GPS_RETRIES = 3;

    private FragmentQrScannerBinding binding;
    private TicketViewModel viewModel;
    private ExecutorService cameraExecutor;
    private BarcodeScanner barcodeScanner;
    private boolean handlingResult = false;
    private String ticketId = "";
    private String expectedBranchId = "";
    private String lastQrPayload = "";
    private int gpsAttempts = 0;

    private ActivityResultLauncher<String[]> permissionsLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        permissionsLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> {
                    boolean camOk = Boolean.TRUE.equals(result.get(Manifest.permission.CAMERA));
                    if (camOk) {
                        startCamera();
                    } else if (isAdded()) {
                        Toast.makeText(requireContext(), R.string.checkin_camera_perm, Toast.LENGTH_LONG).show();
                        NavHostFragment.findNavController(this).popBackStack();
                    }
                }
        );
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentQrScannerBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.scannerTop);

        Bundle args = getArguments();
        ticketId = args != null ? args.getString("ticketId", "") : "";
        expectedBranchId = args != null ? args.getString("branchId", "") : "";

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(TicketViewModel.class);

        cameraExecutor = Executors.newSingleThreadExecutor();
        barcodeScanner = BarcodeScanning.getClient(
                new BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build()
        );

        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());

        viewModel.observeActionResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null || binding == null) return;
            viewModel.clearActionResult();
            binding.progressVerify.setVisibility(View.GONE);
            if (res.isSuccess()) {
                Toast.makeText(requireContext(), R.string.checkin_success, Toast.LENGTH_LONG).show();
                NavHostFragment.findNavController(this).popBackStack();
            } else {
                handlingResult = false;
                binding.tvScanStatus.setText(res.errorMessage != null ? res.errorMessage : getString(R.string.checkin_bad_qr));
                new AlertDialog.Builder(requireContext())
                        .setTitle(res.errorCode != null ? res.errorCode : "CHECK-IN REFUSED")
                        .setMessage(res.errorMessage != null ? res.errorMessage : getString(R.string.checkin_bad_qr))
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });

        boolean hasCam = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        if (hasCam) {
            startCamera();
        } else {
            permissionsLauncher.launch(new String[]{
                    Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(requireContext());
        future.addListener(() -> {
            if (!isAdded() || binding == null) return;
            try {
                ProcessCameraProvider provider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(binding.previewView.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(cameraExecutor, this::analyzeImage);

                provider.unbindAll();
                provider.bindToLifecycle(
                        getViewLifecycleOwner(),
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                );
            } catch (Exception e) {
                Toast.makeText(requireContext(), "Camera error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void analyzeImage(@NonNull ImageProxy imageProxy) {
        if (handlingResult || imageProxy.getImage() == null) {
            imageProxy.close();
            return;
        }
        InputImage image = InputImage.fromMediaImage(imageProxy.getImage(), imageProxy.getImageInfo().getRotationDegrees());
        barcodeScanner.process(image)
                .addOnSuccessListener(barcodes -> {
                    if (handlingResult) return;
                    for (Barcode barcode : barcodes) {
                        String raw = barcode.getRawValue();
                        if (raw != null && !raw.trim().isEmpty()) {
                            handlingResult = true;
                            requireActivity().runOnUiThread(() -> onQrScanned(raw.trim()));
                            break;
                        }
                    }
                })
                .addOnCompleteListener(t -> imageProxy.close());
    }

    private void onQrScanned(String raw) {
        QrUtils.ParsedBranchQr parsed = QrUtils.parseBranchQr(raw);
        if (parsed == null) {
            showSimpleError("INVALID_QR", getString(R.string.checkin_bad_qr));
            return;
        }
        if (!expectedBranchId.isEmpty() && !expectedBranchId.equals(parsed.branchId)) {
            showSimpleError("WRONG_BRANCH", "This QR code belongs to branch '" + parsed.branchId + "', not your ticket's branch.");
            return;
        }
        lastQrPayload = raw;
        gpsAttempts = 0;
        verifyLocationAndSubmit();
    }

    private void verifyLocationAndSubmit() {
        if (!isAdded() || binding == null) return;
        if (!viewModel.getLocationSource().hasLocationPermission()) {
            permissionsLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
            handlingResult = false;
            return;
        }

        gpsAttempts++;
        binding.tvScanStatus.setText(R.string.checkin_verifying);
        binding.progressVerify.setVisibility(View.VISIBLE);

        viewModel.getLocationSource().fetchBestLocation(loc -> {
            if (!isAdded() || binding == null) return;
            binding.progressVerify.setVisibility(View.GONE);
            handleLocationResult(loc);
        });
    }

    private void handleLocationResult(@Nullable Location loc) {
        if (loc != null && LocationCompatHelper.isMock(loc)) {
            // Mock / simulated GPS is ALWAYS strictly blocked — never bypassed.
            showSimpleError("MOCK_LOCATION_DETECTED", getString(R.string.gps_mock_blocked));
            return;
        }

        if (loc == null || !LocationCompatHelper.isAccurateAndFresh(loc)) {
            String msg;
            if (gpsAttempts < MAX_GPS_RETRIES) {
                msg = getString(R.string.gps_retry_attempt_fmt, gpsAttempts)
                        + "\n\n"
                        + getString(R.string.gps_retry_poor_accuracy);
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.gps_retry_title)
                        .setMessage(msg)
                        .setPositiveButton(R.string.gps_retry_btn, (d, w) -> verifyLocationAndSubmit())
                        .setNegativeButton(android.R.string.cancel, (d, w) -> {
                            handlingResult = false;
                            binding.tvScanStatus.setText(R.string.checkin_scan_hint);
                        })
                        .show();
            } else {
                // Keep security strict even after 3 retries — do NOT silently bypass accuracy/mock checks.
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.gps_retry_title)
                        .setMessage(getString(R.string.gps_retry_max_reached))
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            handlingResult = false;
                            binding.tvScanStatus.setText(R.string.checkin_scan_hint);
                        })
                        .show();
            }
            return;
        }

        binding.progressVerify.setVisibility(View.VISIBLE);
        binding.tvScanStatus.setText(R.string.checkin_verifying);
        viewModel.checkIn(ticketId, lastQrPayload, loc);
    }

    private void showSimpleError(String title, String message) {
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    handlingResult = false;
                    if (binding != null) {
                        binding.tvScanStatus.setText(R.string.checkin_scan_hint);
                    }
                })
                .show();
    }

    @Override
    public void onDestroyView() {
        if (barcodeScanner != null) {
            barcodeScanner.close();
            barcodeScanner = null;
        }
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
            cameraExecutor = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
