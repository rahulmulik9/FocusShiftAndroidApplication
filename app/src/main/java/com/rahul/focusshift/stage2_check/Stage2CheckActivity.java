package com.rahul.focusshift.stage2_check;

import android.Manifest;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;

public class Stage2CheckActivity extends AppCompatActivity {

    private TextView infoText;

    // Step 2.4: shows the permission popup and sends the answer to onCameraPermissionResult
    private final ActivityResultLauncher<String> cameraPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onCameraPermissionResult);
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_stage2_check);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Step 2.3: find the views and react to the button
        infoText = findViewById(R.id.infoText);
        Button checkButton = findViewById(R.id.checkButton);
        checkButton.setOnClickListener(v -> onCheckClicked());
    }

    // Step 2.4: Runs when Check camera is tapped; asks for permission if needed
    private void onCheckClicked() {
        // If the user already allowed the camera earlier, no popup is needed
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            onCameraReady();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    // Step 2.4: Receives the user's answer from the permission popup
    private void onCameraPermissionResult(boolean granted) {
        if (granted) {
            onCameraReady();
        } else {
            infoText.setText(R.string.camera_permission_denied);
        }
    }

    // Step 2.5b: Shows the ID and capabilities of every back-facing camera
    private void onCameraReady() {
        CameraManager manager = getSystemService(CameraManager.class);
        StringBuilder sb = new StringBuilder();
        try {
            for (String id : manager.getCameraIdList()) {
                // Reads the camera's fixed description without opening it
                CameraCharacteristics chars = manager.getCameraCharacteristics(id);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                // facing can be null on some devices, so check before comparing
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    appendCameraDetails(id, chars, sb);
                }
            }
        } catch (CameraAccessException e) {
            // Show the error instead of crashing
            sb.append("Error: ").append(e.getMessage());
        }
        infoText.setText(sb.length() == 0 ? getString(R.string.no_back_camera) : sb.toString());
    }

    // Step 2.5b: Adds the focus and manual-control details of one camera to the text
    private void appendCameraDetails(String id, CameraCharacteristics chars, StringBuilder sb) {
        // Closest focus in diopters; 0 or null means the lens cannot move
        Float minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        Integer calibration = chars.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
        Integer level = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);

        // Capabilities and AF modes come as int arrays, so we search them
        boolean manualSensor = contains(
                chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);
        boolean afOff = contains(
                chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES),
                CameraCharacteristics.CONTROL_AF_MODE_OFF);

        sb.append("Back camera ID: ").append(id).append("\n");
        sb.append("Min focus distance: ").append(minFocus).append(" diopters\n");
        sb.append("Focus calibration: ").append(calibrationName(calibration)).append("\n");
        sb.append("Hardware level: ").append(levelName(level)).append("\n");
        sb.append("MANUAL_SENSOR: ").append(manualSensor ? "yes" : "no").append("\n");
        sb.append("AF mode OFF: ").append(afOff ? "yes" : "no").append("\n\n");
    }

    // Step 2.5b: Returns true if the array contains the given value
    private boolean contains(int[] array, int value) {
        // Some cameras return null when a list is not available
        if (array == null) return false;
        for (int item : array) {
            if (item == value) return true;
        }
        return false;
    }

    // Step 2.5b: Converts the hardware level number into a readable name
    private String levelName(Integer level) {
        if (level == null) return "unknown";
        switch (level) {
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY: return "LEGACY";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED: return "LIMITED";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL: return "FULL";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3: return "LEVEL_3";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL: return "EXTERNAL";
            default: return "other (" + level + ")";
        }
    }

    // Step 2.5b: Converts the focus calibration number into a readable name
    private String calibrationName(Integer calibration) {
        if (calibration == null) return "unknown";
        switch (calibration) {
            case CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED: return "UNCALIBRATED";
            case CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE: return "APPROXIMATE";
            case CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED: return "CALIBRATED";
            default: return "other (" + calibration + ")";
        }
    }
}