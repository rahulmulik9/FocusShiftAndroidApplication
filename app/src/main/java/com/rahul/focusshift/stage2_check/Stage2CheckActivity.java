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

    // Step 2.5a: Lists the IDs of all back-facing cameras on screen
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
                    sb.append("Back camera ID: ").append(id).append("\n");
                }
            }
        } catch (CameraAccessException e) {
            // Show the error instead of crashing
            sb.append("Error: ").append(e.getMessage());
        }
        infoText.setText(sb.length() == 0 ? getString(R.string.no_back_camera) : sb.toString());
    }
}