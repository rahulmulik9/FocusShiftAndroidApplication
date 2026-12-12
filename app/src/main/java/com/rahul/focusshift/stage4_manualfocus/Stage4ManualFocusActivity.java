package com.rahul.focusshift.stage4_manualfocus;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.widget.SeekBar;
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

/**
 * Stage 4 – Manual focus test (starts as a copy of Stage 3).
 *
 * Step labels "Step 3.x" show where the code came from; Stage 4 steps are labelled "Step 4.x".
 *
 * Flow: surface ready → permission OK → open camera → create session → repeating request → live image.
 * Leaving the screen closes everything; coming back starts the chain again.
 */
public class Stage4ManualFocusActivity extends AppCompatActivity {

    // ===== Fields =====

    // Views
    private TextureView previewView;
    private TextView infoText;

    // Camera (cameraDevice and captureSession are handed to us by Android in callbacks)
    private String cameraId;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private Size previewSize;
    private Surface previewSurface;

    // Background thread for camera work
    private HandlerThread cameraThread;
    private Handler cameraHandler;

    private SeekBar focusSeekBar;

    private float minFocusDistance;   // closest focus in diopters (10.0 on the Edge 30), 0 = fixed focus
    private CaptureRequest.Builder previewRequestBuilder;   // the preview "order form", reused for every focus change
    private volatile float focusDiopters = 0f;              // current focus from the slider (0 = infinity)
    private TextView lensText;
    private String lastLensText = "";   // last lens text shown, to avoid updating the screen 30× per second

    // ===== Callbacks (Android calls these, we never call them ourselves) =====

    // Step 3.3b: Shows the permission popup and sends the answer to onCameraPermissionResult
    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onCameraPermissionResult);

    // Step 3.2: Reports when the TextureView's surface is ready, resized or destroyed
    private final TextureView.SurfaceTextureListener surfaceListener = new TextureView.SurfaceTextureListener() {

        // The surface is ready, so the camera chain can start
        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) { requestCameraIfNeeded(); }

        // The preview area changed size (not needed yet)
        @Override
        public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) { }

        // The surface is about to be destroyed; true lets Android release it
        @Override
        public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) { return true; }

        // A new frame was drawn (not needed)
        @Override
        public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) { }
    };


    // Step 4.5: Receives the "receipt" of every preview frame (runs on CameraThread, ~30 times per second)
    private final CameraCaptureSession.CaptureCallback previewCaptureCallback = new CameraCaptureSession.CaptureCallback() {

        // A frame finished: read where the lens really was and whether it was moving
        @Override
        public void onCaptureCompleted(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request, @NonNull TotalCaptureResult result) {
            Float lens = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
            Integer state = result.get(CaptureResult.LENS_STATE);
            if (lens == null) return;
            boolean moving = state != null && state == CaptureResult.LENS_STATE_MOVING;
            String text = getString(R.string.lens_state, lens, dioptersToText(lens), getString(moving ? R.string.lens_moving : R.string.lens_stationary));
            // Only touch the screen when the text actually changed
            if (!text.equals(lastLensText)) {
                lastLensText = text;
                runOnUiThread(() -> lensText.setText(text));
            }
        }
    };
    // Step 3.4: Reports what happened to the camera after openCamera (runs on CameraThread)
    private final CameraDevice.StateCallback cameraStateCallback = new CameraDevice.StateCallback() {

        // The camera is open, so connect it to the preview surface
        @Override
        public void onOpened(@NonNull CameraDevice camera) {
            cameraDevice = camera;
            createPreviewSession();
        }

        // Another app took the camera, so release it
        @Override
        public void onDisconnected(@NonNull CameraDevice camera) {
            releaseCamera(camera);
            showText(getString(R.string.camera_disconnected));
        }

        // The camera failed, so release it and show the error code
        @Override
        public void onError(@NonNull CameraDevice camera, int error) {
            releaseCamera(camera);
            showText(getString(R.string.camera_error, error));
        }
    };

    // Step 3.5a: Reports whether the capture session could be set up (runs on CameraThread)
    private final CameraCaptureSession.StateCallback sessionStateCallback = new CameraCaptureSession.StateCallback() {

        // The session is ready, so start sending frames to the preview
        @Override
        public void onConfigured(@NonNull CameraCaptureSession session) {
            captureSession = session;
            startPreview();
        }

        // The camera could not use the outputs we gave it
        @Override
        public void onConfigureFailed(@NonNull CameraCaptureSession session) { showText(getString(R.string.session_failed, "configuration failed")); }
    };

    // ===== Lifecycle =====

    // Step 3.2: Builds the screen, finds the views and waits for the preview surface
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_stage4_manual_focus);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        infoText = findViewById(R.id.infoText);
        previewView = findViewById(R.id.previewView);
        previewView.setSurfaceTextureListener(surfaceListener);
        cameraId = findBackCameraId();
        // Step 4.1: find the focus slider and listen for changes
        focusSeekBar = findViewById(R.id.focusSeekBar);
        focusSeekBar.setOnSeekBarChangeListener(focusSliderListener);
        // Step 4.3: read how close this camera can focus
        minFocusDistance = readMinFocusDistance();
        lensText = findViewById(R.id.lensText);
    }

    // Step 3.6: Starts the camera thread, and reopens the camera when coming back to the screen
    @Override
    protected void onStart() {
        super.onStart();
        startCameraThread();
        // Coming back: the surface still exists and onSurfaceTextureAvailable won't fire again
        if (previewView.isAvailable()) requestCameraIfNeeded();
    }

    // Step 3.4: Releases the camera, then stops its thread, when the screen is hidden
    @Override
    protected void onStop() {
        closeCamera();
        stopCameraThread();
        super.onStop();
    }

    // ===== Step 1 of the chain: permission =====

    // Step 3.3b: Opens the camera if permission is granted, otherwise shows the popup
    private void requestCameraIfNeeded() {
        if (hasCameraPermission()) openCamera();
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
    }

    // Step 3.3b: Receives the user's answer from the permission popup
    private void onCameraPermissionResult(boolean granted) {
        if (granted) openCamera();
        else showText(getString(R.string.camera_permission_denied));
    }

    // Step 3.3b: Returns true if the app may use the camera right now
    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    // ===== Step 2 of the chain: open the camera =====

    // Step 3.3: Returns the ID of the first back-facing camera, or null if there is none
    private String findBackCameraId() {
        CameraManager manager = getSystemService(CameraManager.class);
        try {
            for (String id : manager.getCameraIdList()) {
                Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                // The first back camera is treated as the main camera
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
            }
        } catch (CameraAccessException e) {
            // Camera service failed: fall through and return null
        }
        return null;
    }

    // Step 3.4: Asks Android to open the camera; the result arrives in cameraStateCallback
    private void openCamera() {
        if (cameraId == null) { showText(getString(R.string.no_back_camera)); return; }
        // Written out here (not via hasCameraPermission) so Android Studio sees the check
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            showText(getString(R.string.camera_permission_denied));
            return;
        }
        try {
            // cameraHandler makes the callbacks run on CameraThread
            getSystemService(CameraManager.class).openCamera(cameraId, cameraStateCallback, cameraHandler);
        } catch (CameraAccessException e) {
            showText(getString(R.string.camera_open_failed, e.getMessage()));
        }
    }

    // ===== Step 3 of the chain: connect the camera to the screen =====

    // Step 3.5a: Picks the largest preview size the camera supports, up to 1920 × 1080
    private Size choosePreviewSize() throws CameraAccessException {
        CameraCharacteristics chars = getSystemService(CameraManager.class).getCameraCharacteristics(cameraId);
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        // All sizes this camera can send to a TextureView
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        Size best = null;
        for (Size s : sizes) {
            // Larger than Full HD is not needed for a preview
            boolean fits = s.getWidth() <= 1920 && s.getHeight() <= 1080;
            if (fits && (best == null || area(s) > area(best))) best = s;
        }
        return best != null ? best : sizes[0];
    }

    // Step 3.5a: Connects the open camera to the preview surface by creating a capture session
    private void createPreviewSession() {
        try {
            previewSize = choosePreviewSize();
            SurfaceTexture texture = previewView.getSurfaceTexture();
            // The TextureView's buffer must match the camera's frame size
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            // The camera writes frames into a Surface, not directly into the TextureView
            previewSurface = new Surface(texture);

            SessionConfiguration config = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,                                   // normal session
                    Collections.singletonList(new OutputConfiguration(previewSurface)),    // WHAT: all outputs
                    cameraHandler::post,                                                    // WHICH THREAD: CameraThread
                    sessionStateCallback);                                                  // WHO gets the result
            cameraDevice.createCaptureSession(config);
        } catch (CameraAccessException e) {
            showText(getString(R.string.session_failed, e.getMessage()));
        }
    }

    // ===== Step 4 of the chain: send frames continuously =====

    // Step 3.5b + 4.2 + 4.4: Sends preview frames to the surface, again and again, with manual focus
    private void startPreview() {
        try {
            // Keep the order form as a field, so focus changes can reuse it
            previewRequestBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewRequestBuilder.addTarget(previewSurface);
            // Step 4.2: autofocus off, so the lens stays where we put it
            previewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            // Step 4.4: start at the slider's current focus (also restores it after Home → back)
            previewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
            captureSession.setRepeatingRequest(previewRequestBuilder.build(), previewCaptureCallback, cameraHandler);
            showText(getString(R.string.focus_fixed, focusDiopters));
        } catch (CameraAccessException e) {
            showText(getString(R.string.preview_failed, e.getMessage()));
        }
    }

    // Step 4.4: Sends the current focus to the camera by replacing the repeating request
    private void applyFocus() {
        if (cameraHandler == null) return;
        // Run on CameraThread, like every other camera call
        cameraHandler.post(() -> {
            // Preview not running yet, or already closed: nothing to update
            if (captureSession == null || previewRequestBuilder == null) return;
            try {
                previewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
                // Replaces the old repeating request; the lens moves from the next frame on
                captureSession.setRepeatingRequest(previewRequestBuilder.build(), previewCaptureCallback, cameraHandler);
            } catch (CameraAccessException | IllegalStateException e) {
                // IllegalStateException: the session was closed while this job was waiting
                showText(getString(R.string.preview_failed, e.getMessage()));
            }
        });
    }
    // ===== Cleanup =====

    // Step 3.6: Releases the session, the camera and the preview surface (in that order)
    private void closeCamera() {
        if (captureSession != null) { captureSession.close(); captureSession = null; }
        if (cameraDevice != null) releaseCamera(cameraDevice);
        // A new Surface is created each time the camera opens, so free the old one
        if (previewSurface != null) { previewSurface.release(); previewSurface = null; }
        previewRequestBuilder = null;
    }

    // Step 3.4: Closes the given camera and forgets our handle to it
    private void releaseCamera(CameraDevice camera) {
        camera.close();
        cameraDevice = null;
    }

    // ===== Camera thread =====

    // Step 3.3c: Creates a background thread with a job queue for camera work
    private void startCameraThread() {
        cameraThread = new HandlerThread("CameraThread");
        cameraThread.start();
        // The Handler is how jobs are sent to that thread's queue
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

    // ===== Helpers =====

    // Step 3.4: Shows a message from any thread by switching to the main thread
    private void showText(String text) {
        runOnUiThread(() -> infoText.setText(text));
    }

    // Step 3.5a: Returns the number of pixels in a size
    private static int area(Size s) {
        return s.getWidth() * s.getHeight();
    }

    // Step 4.1: Reports when the focus slider moves
    private final SeekBar.OnSeekBarChangeListener focusSliderListener = new SeekBar.OnSeekBarChangeListener() {

        // The slider moved; for now just show its position
        // Step 4.3: The slider moved; show its position as diopters and distance
        // Step 4.3 + 4.4: The slider moved; remember the focus, show it, and send it to the camera
        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            focusDiopters = sliderToDiopters(progress);
            showText(getString(R.string.slider_focus, progress, focusDiopters, dioptersToText(focusDiopters)));
            applyFocus();
        }
        // The user touched the slider (not needed)
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) { }

        // The user let go of the slider (not needed)
        @Override
        public void onStopTrackingTouch(SeekBar seekBar) { }
    };

    // Step 4.3: Reads the closest focus distance of the camera in diopters (0 if fixed focus or unknown)
    private float readMinFocusDistance() {
        if (cameraId == null) return 0f;
        try {
            Float value = getSystemService(CameraManager.class).getCameraCharacteristics(cameraId).get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            return value != null ? value : 0f;
        } catch (CameraAccessException e) {
            return 0f;
        }
    }

    // Step 4.3: Converts a slider position (0..max) into diopters (0 = infinity, max = closest focus)
    // Step 4.3: Converts a slider position into diopters (left = closest focus, right = infinity)
    private float sliderToDiopters(int progress) {
        return (1f - progress / (float) focusSeekBar.getMax()) * minFocusDistance;
    }

    // Step 4.3: Turns diopters into a readable distance, for example "20 cm" or "infinity"
    private String dioptersToText(float diopters) {
        if (diopters <= 0f) return getString(R.string.distance_infinity);
        return getString(R.string.distance_cm, 100f / diopters);
    }
}