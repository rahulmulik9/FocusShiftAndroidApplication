package com.rahul.focusshift.stage3_preview;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.TextureView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;

public class Stage3PreviewActivity extends AppCompatActivity {

    private TextureView previewView;
    private TextView infoText;
    private String cameraId;

    // Step 3.3b: shows the permission popup and sends the answer to onCameraPermissionResult
    private final ActivityResultLauncher<String> cameraPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onCameraPermissionResult);

    private HandlerThread cameraThread;
    private Handler cameraHandler;

    // Step 3.2: Android calls these methods when the preview surface changes state
    private final TextureView.SurfaceTextureListener surfaceListener =
            new TextureView.SurfaceTextureListener() {

                // The surface is ready; the camera can draw into it from now on
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    requestCameraIfNeeded();
                }

                // The preview area changed size (for example, after rotation)
                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                }

                // The surface is about to be destroyed; returning true lets Android release it
                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                    return true;
                }

                // A new frame was drawn; we don't need this
                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_stage3_preview);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        // Step 3.2: find the views and wait for the preview surface
        infoText = findViewById(R.id.infoText);
        previewView = findViewById(R.id.previewView);
        previewView.setSurfaceTextureListener(surfaceListener);
        cameraId = findBackCameraId();
    }

    // Step 3.3: Returns the ID of the first back-facing camera, or null if there is none
    private String findBackCameraId() {
        CameraManager manager = getSystemService(CameraManager.class);
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics chars = manager.getCameraCharacteristics(id);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                // The first back camera is treated as the main camera
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id;
                }
            }
        } catch (CameraAccessException e) {
            // If the camera service fails, we fall through and return null below
        }
        return null;
    }

    // Step 3.3b: Checks the camera permission and asks for it if needed
    private void requestCameraIfNeeded() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            onCameraPermissionGranted();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    // Step 3.3b: Receives the user's answer from the permission popup
    private void onCameraPermissionResult(boolean granted) {
        if (granted) {
            onCameraPermissionGranted();
        } else {
            infoText.setText(R.string.camera_permission_denied);
        }
    }

    // Step 3.3c: Runs a test job on the camera thread (Step 3.4 opens the camera here)
    private void onCameraPermissionGranted() {
        cameraHandler.post(() -> {
            // This part runs on the camera thread
            String threadName = Thread.currentThread().getName();
            // Views may only be changed on the main thread, so switch back
            runOnUiThread(() -> infoText.setText(getString(R.string.ready_on_thread, cameraId, threadName)));
        });
    }


    // Step 3.3c: Starts the camera thread whenever the screen becomes visible
    @Override
    protected void onStart() {
        super.onStart();
        startCameraThread();
    }

    // Step 3.3c: Stops the camera thread when the screen is hidden
    @Override
    protected void onStop() {
        stopCameraThread();
        super.onStop();
    }

    // Step 3.3c: Creates a background thread with a job queue for camera work
    private void startCameraThread() {
        cameraThread = new HandlerThread("CameraThread");
        cameraThread.start();
        // The Handler is how we send jobs to that thread's queue
        cameraHandler = new Handler(cameraThread.getLooper());
    }

    // Step 3.3c: Lets queued jobs finish, then stops the camera thread
    private void stopCameraThread() {
        if (cameraThread == null) return;
        cameraThread.quitSafely();
        try {
            // Wait until the thread has really finished
            cameraThread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        cameraThread = null;
        cameraHandler = null;
    }
}