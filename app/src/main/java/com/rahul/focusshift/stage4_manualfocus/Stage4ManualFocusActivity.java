package com.rahul.focusshift.stage4_manualfocus;

import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.view.TextureView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;
import com.rahul.focusshift.common.CameraInfo;
import com.rahul.focusshift.common.CameraPermission;
import com.rahul.focusshift.common.CameraThread;
import com.rahul.focusshift.common.SeekBarChangeAdapter;
import com.rahul.focusshift.common.SurfaceReadyListener;

/**
 * Stage 4 – Manual focus test. This class is the screen only: views, slider and texts.
 * All camera work is done by CameraController.
 *
 * Flow: surface ready → permission OK → camera.open(...) → live preview with manual focus.
 * Slider moves → camera.setFocus(...). Leaving the screen → camera.close().
 */
public class Stage4ManualFocusActivity extends AppCompatActivity implements CameraController.Listener {

    // Views
    private TextureView previewView;
    private TextView infoText;
    private TextView lensText;
    private SeekBar focusSeekBar;

    // Camera
    private String cameraId;
    private float minFocusDistance;   // closest focus in diopters (10.0 on the Edge 30), 0 = fixed focus
    private CameraController camera;

    // Helpers (CameraPermission must be a field: it registers the popup before the screen starts)
    private final CameraThread cameraThread = new CameraThread();
    private final CameraPermission cameraPermission = new CameraPermission(this, this::openCamera, this::onPermissionDenied);

    // ===== Lifecycle =====

    // Builds the screen, reads the camera info and connects the views to their handlers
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

        previewView = findViewById(R.id.previewView);
        infoText = findViewById(R.id.infoText);
        lensText = findViewById(R.id.lensText);
        focusSeekBar = findViewById(R.id.focusSeekBar);

        CameraManager manager = getSystemService(CameraManager.class);
        cameraId = CameraInfo.findBackCameraId(manager);
        minFocusDistance = CameraInfo.minFocusDistance(manager, cameraId);

        camera = new CameraController(this, this);
        // Start the lens where the slider is (right end = infinity)
        camera.setFocus(sliderToDiopters(focusSeekBar.getProgress()));

        previewView.setSurfaceTextureListener(new SurfaceReadyListener(cameraPermission::request));
        focusSeekBar.setOnSeekBarChangeListener(new SeekBarChangeAdapter(this::onFocusSliderMoved));
    }

    // Starts the camera thread, and reopens the camera when coming back to the screen
    @Override
    protected void onStart() {
        super.onStart();
        cameraThread.start();
        // Coming back: the surface still exists and onSurfaceTextureAvailable won't fire again
        if (previewView.isAvailable()) cameraPermission.request();
    }

    // Releases the camera, then stops its thread, when the screen is hidden
    @Override
    protected void onStop() {
        camera.close();
        cameraThread.stop();
        super.onStop();
    }

    // ===== Actions =====

    // Permission is granted: open the camera and show its preview
    private void openCamera() { camera.open(cameraId, previewView.getSurfaceTexture(), cameraThread.getHandler()); }

    // The user said no to the permission popup
    private void onPermissionDenied() { showText(getString(R.string.camera_permission_denied)); }

    // The slider moved: show the new focus and send it to the camera
    private void onFocusSliderMoved(int progress) {
        float diopters = sliderToDiopters(progress);
        showText(getString(R.string.slider_focus, progress, diopters, dioptersToText(diopters)));
        camera.setFocus(diopters);
    }

    // ===== Reports from CameraController (called on CameraThread) =====

    // Shows a status or error message from the camera
    @Override
    public void onStatus(String message) { showText(message); }

    // Shows where the lens really is and whether it is moving
    @Override
    public void onLensUpdate(float diopters, boolean moving) {
        String text = getString(R.string.lens_state, diopters, dioptersToText(diopters), getString(moving ? R.string.lens_moving : R.string.lens_stationary));
        runOnUiThread(() -> lensText.setText(text));
    }

    // ===== Helpers =====

    // Converts a slider position into diopters (left = closest focus, right = infinity)
    private float sliderToDiopters(int progress) { return (1f - progress / (float) focusSeekBar.getMax()) * minFocusDistance; }

    // Turns diopters into a readable distance, for example "20 cm" or "infinity"
    private String dioptersToText(float diopters) {
        if (diopters <= 0f) return getString(R.string.distance_infinity);
        return getString(R.string.distance_cm, 100f / diopters);
    }

    // Shows a message from any thread by switching to the main thread
    private void showText(String text) { runOnUiThread(() -> infoText.setText(text)); }
}