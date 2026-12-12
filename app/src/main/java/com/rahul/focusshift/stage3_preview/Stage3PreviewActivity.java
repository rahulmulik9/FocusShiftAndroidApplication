package com.rahul.focusshift.stage3_preview;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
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

import java.util.Collections;

public class Stage3PreviewActivity extends AppCompatActivity {

    private TextureView previewView;
    private TextView infoText;
    private String cameraId;

    // Step 3.3b: shows the permission popup and sends the answer to onCameraPermissionResult
    private final ActivityResultLauncher<String> cameraPermissionLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onCameraPermissionResult);

    private HandlerThread cameraThread;
    private Handler cameraHandler;

    private CameraDevice cameraDevice;
    private Size previewSize;
    private Surface previewSurface;
    private CameraCaptureSession captureSession;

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


    //class for camera state callback : when camera state changes it invokes relative method
    // Step 3.4: Android calls these methods to report what happened to the camera
    private final CameraDevice.StateCallback cameraStateCallback = new CameraDevice.StateCallback() {

        // The camera is open and ready to use
        @Override
        public void onOpened(@NonNull CameraDevice camera) {
            cameraDevice = camera;
            createPreviewSession();
        }

        // Another app took the camera, so we release it
        @Override
        public void onDisconnected(@NonNull CameraDevice camera) {
            camera.close();
            cameraDevice = null;
            showText(getString(R.string.camera_disconnected));
        }

        // The camera failed, so we release it and show the error code
        @Override
        public void onError(@NonNull CameraDevice camera, int error) {
            camera.close();
            cameraDevice = null;
            showText(getString(R.string.camera_error, error));
        }
    };


    // Step 3.5a: Android calls these methods when the capture session is ready or has failed
    private final CameraCaptureSession.StateCallback sessionStateCallback =
            new CameraCaptureSession.StateCallback() {

                // The session is ready; the camera can now send frames to our surface
                @Override
                public void onConfigured(@NonNull CameraCaptureSession session) {
                    captureSession = session;
                    startPreview();
                }

                // The camera could not use the outputs we gave it
                @Override
                public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                    showText(getString(R.string.session_failed, "configuration failed"));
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

    private void onCameraPermissionGranted() {
        openCamera();
    }

    // Step 3.4: Asks Android to open the camera; the result arrives in cameraStateCallback
    private void openCamera() {
        if (cameraId == null) {
            showText(getString(R.string.no_back_camera));
            return;
        }
        // Android requires this check right before openCamera (Android Studio warns without it)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            showText(getString(R.string.camera_permission_denied));
            return;
        }
        CameraManager manager = getSystemService(CameraManager.class);
        try {
            // cameraHandler makes the callback methods run on our camera thread
            manager.openCamera(cameraId, cameraStateCallback, cameraHandler);
        } catch (CameraAccessException e) {
            showText(getString(R.string.camera_open_failed, e.getMessage()));
        }
    }

    // Step 3.6: Releases the session, the camera and the preview surface
    private void closeCamera() {
        if (captureSession != null) {
            captureSession.close();
            captureSession = null;
        }
        if (cameraDevice != null) {
            cameraDevice.close();
            cameraDevice = null;
        }
        // A new Surface is created each time the camera opens, so free the old one
        if (previewSurface != null) {
            previewSurface.release();
            previewSurface = null;
        }
    }

    // Step 3.4: Shows a message from any thread by switching to the main thread
    private void showText(String text) {
        runOnUiThread(() -> infoText.setText(text));
    }

    // Step 3.5a: Picks the largest preview size the camera supports, up to 1920 × 1080
    private Size choosePreviewSize() throws CameraAccessException {
        CameraManager manager = getSystemService(CameraManager.class);
        CameraCharacteristics chars = manager.getCameraCharacteristics(cameraId);
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        // All sizes this camera can send to a TextureView
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        Size best = null;
        for (Size s : sizes) {
            // Larger than Full HD is not needed for a preview
            if (s.getWidth() <= 1920 && s.getHeight() <= 1080) {
                if (best == null || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight()) {
                    best = s;
                }
            }
        }
        return best != null ? best : sizes[0];
    }

    // Step 3.5a: Connects the open camera to the preview surface by creating a capture session
    private void createPreviewSession() {
        try {
            previewSize = choosePreviewSize();
            SurfaceTexture texture = previewView.getSurfaceTexture();
            // Tell the surface how big the camera frames will be
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            previewSurface = new Surface(texture);

            SessionConfiguration config = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    Collections.singletonList(new OutputConfiguration(previewSurface)),
                    cameraHandler::post,      // run the session callbacks on CameraThread
                    sessionStateCallback);
            cameraDevice.createCaptureSession(config);
        } catch (CameraAccessException e) {
            showText(getString(R.string.session_failed, e.getMessage()));
        }
    }

    // Step 3.5b: Asks the camera to send preview frames to the surface, again and again
    private void startPreview() {
        try {
            // A request is an "order form" of settings; the preview template has good defaults
            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            // Send the frames to our preview surface
            builder.addTarget(previewSurface);
            // Repeat this request for every frame until we stop it (no per-frame callback needed yet)
            captureSession.setRepeatingRequest(builder.build(), null, cameraHandler);
            showText(getString(R.string.preview_running, previewSize.getWidth(), previewSize.getHeight()));
        } catch (CameraAccessException e) {
            showText(getString(R.string.preview_failed, e.getMessage()));
        }
    }
    //============ Step to run camera on separate thread
    // Step 3.3c: Starts the camera thread whenever the screen becomes visible
    @Override
    protected void onStart() {
        super.onStart();
        startCameraThread();
        // When coming back, the surface still exists and Android won't call
        // onSurfaceTextureAvailable again, so we start the chain ourselves
        if (previewView.isAvailable()) {
            requestCameraIfNeeded();
        }
    }

    // Step 3.4: Releases the camera and stops the camera thread when the screen is hidden
    @Override
    protected void onStop() {
        closeCamera();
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