package com.rahul.focusshift.stage9_polish;

import android.content.Intent;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.TextureView;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;
import com.rahul.focusshift.common.CameraInfo;
import com.rahul.focusshift.common.CameraPermission;
import com.rahul.focusshift.common.CameraThread;
import com.rahul.focusshift.common.FocusSteps;
import com.rahul.focusshift.common.PhotoSaver;
import com.rahul.focusshift.common.SeekBarChangeAdapter;
import com.rahul.focusshift.common.SurfaceReadyListener;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Stage 9 – Polish (starts as a copy of Stage 8). This class is the screen only.
 * All camera work is done by CameraController.
 *
 * Flow: surface ready → permission OK → camera.open(...) → live preview with manual focus.
 * Start or end slider moves → lens moves there, so the user sees that focus point.
 * Frames slider sets how many photos the bracketing will take.
 * Capture button checks the settings, takes one photo at the focus the preview shows, and saves it to the gallery.
 * Leaving the screen → camera.close().
 */
public class Stage9PolishActivity extends AppCompatActivity implements CameraController.Listener {

    // Step 9.8: seconds between tapping Capture and the first photo, so the tap's shake can die down
    private static final int COUNTDOWN_SECONDS = 3;
    // Step 5.5: smallest useful difference between start and end focus, in diopters
    private static final float MIN_FOCUS_GAP = 0.05f;
    // Step 7.1: photos are saved in Pictures/FocusStack
    private static final String PHOTO_FOLDER = "FocusStack";
    // Step 7.3: session folder names look like "session_20261213_154210"
    private static final DateTimeFormatter SESSION_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    // Views
    private TextureView previewView;
    private TextView infoText;
    private TextView lensText;
    private TextView startLabel;
    private SeekBar startSeekBar;
    private TextView endLabel;
    private SeekBar endSeekBar;
    private TextView framesLabel;
    private SeekBar framesSeekBar;
    private Button captureButton;     // Step 9.3: also shows the progress while capturing

    // Camera
    private String cameraId;
    private float minFocusDistance;   // closest focus in diopters (10.0 on the Edge 30), 0 = fixed focus
    private CameraController camera;
    private PhotoSaver photoSaver;    // Step 7.1: writes photos into the gallery

    // Bracketing settings
    private float startDiopters;      // start (nearest) focus for bracketing, in diopters
    private float endDiopters;        // end (farthest) focus for bracketing, in diopters
    private int frameCount;           // how many photos to take between start and end (2..50)
    private float[] focusSteps;       // Step 8.1: focus value (diopters) for every frame, start → end
    private volatile int frameIndex;          // Step 8.4: which frame is being taken now (0 = first)
    private volatile boolean bracketing;      // Step 8.4: true while the loop is running

    // Step 9.6: what the screen can do right now
    private int unsupportedReason;            // string id of why this phone can't do bracketing, 0 = supported
    private boolean needsPermission;          // true: the camera permission was denied, the button opens Settings

    // Step 9.8: self-timer before the bracketing starts (main thread only)
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable countdownTick = this::onCountdownTick;
    private boolean countingDown;             // true while "Starting in 3…" is running
    private int secondsLeft;
    private volatile String sessionFolder = PHOTO_FOLDER;   // Step 7.3: folder of the current capture, e.g. FocusStack/session_…

    // Helpers (CameraPermission must be a field: it registers the popup before the screen starts)
    private final CameraThread cameraThread = new CameraThread();
    private final CameraPermission cameraPermission = new CameraPermission(this, this::openCamera, this::onPermissionDenied);

    // ===== Lifecycle =====

    // Builds the screen, reads the camera info and connects the views to their handlers
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_stage9_polish);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        previewView = findViewById(R.id.previewView);
        infoText = findViewById(R.id.infoText);
        lensText = findViewById(R.id.lensText);
        startLabel = findViewById(R.id.startLabel);
        startSeekBar = findViewById(R.id.startSeekBar);
        endLabel = findViewById(R.id.endLabel);
        endSeekBar = findViewById(R.id.endSeekBar);
        framesLabel = findViewById(R.id.framesLabel);
        framesSeekBar = findViewById(R.id.framesSeekBar);

        CameraManager manager = getSystemService(CameraManager.class);
        cameraId = CameraInfo.findBackCameraId(manager);
        minFocusDistance = CameraInfo.minFocusDistance(manager, cameraId);

        camera = new CameraController(this, this);
        photoSaver = new PhotoSaver(this);
        // Step 5.2: set up both labels; end first, so the lens ends up at the start focus
        onEndSliderMoved(endSeekBar.getProgress());
        onStartSliderMoved(startSeekBar.getProgress());
        // Step 5.3: set up the frame count label
        onFramesSliderMoved(framesSeekBar.getProgress());

        previewView.setSurfaceTextureListener(new SurfaceReadyListener(cameraPermission::request));
        startSeekBar.setOnSeekBarChangeListener(new SeekBarChangeAdapter(this::onStartSliderMoved));
        endSeekBar.setOnSeekBarChangeListener(new SeekBarChangeAdapter(this::onEndSliderMoved));
        framesSeekBar.setOnSeekBarChangeListener(new SeekBarChangeAdapter(this::onFramesSliderMoved));
        // Step 5.4 + 9.3: the capture button (kept as a field, because its label shows the progress)
        captureButton = findViewById(R.id.captureButton);
        captureButton.setOnClickListener(v -> onCaptureClicked());

        // Step 9.6: phones that can't move the lens get an explanation and locked controls (the preview still works)
        unsupportedReason = checkDeviceSupport(manager);
        if (unsupportedReason != 0) {
            setControlsEnabled(false);
            showText(getString(unsupportedReason));
        }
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
        // Step 9.8: leaving the screen during the countdown cancels it
        if (countingDown) cancelCountdown();
        // Step 8.4 + 9.4: leaving the screen stops a running bracketing (the frames saved so far stay)
        if (bracketing) finishBracketing();
        camera.close();
        cameraThread.stop();
        super.onStop();
    }

    // ===== Actions =====

    // Permission is granted: open the camera and show its preview
    private void openCamera() {
        // Step 9.6: coming back from Settings with the permission allowed: normal controls again
        if (needsPermission) {
            needsPermission = false;
            captureButton.setText(R.string.capture);
            if (unsupportedReason == 0) setControlsEnabled(true);
        }
        camera.open(cameraId, previewView.getSurfaceTexture(), cameraThread.getHandler());
    }

    // Step 9.6: The user said no to the permission popup: explain, and turn the button into "Open settings"
    private void onPermissionDenied() {
        needsPermission = true;
        setControlsEnabled(false);
        // The button stays usable: it is the way to fix the problem
        captureButton.setEnabled(true);
        captureButton.setText(R.string.open_settings);
        showText(getString(R.string.permission_needed));
    }

    // Step 9.6: Opens this app's page in the phone's Settings, where the user can allow the camera
    private void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null));
        startActivity(intent);
    }

    // Step 9.6: Returns the string id of why this phone can't do focus bracketing, or 0 if it can
    private int checkDeviceSupport(CameraManager manager) {
        if (cameraId == null) return R.string.unsupported_no_camera;
        if (!CameraInfo.supportsManualFocus(manager, cameraId)) return R.string.unsupported_manual_focus;
        return 0;
    }

    // Step 5.1: The start slider moved: remember the start focus, show it, and move the lens there
    private void onStartSliderMoved(int progress) {
        startDiopters = sliderToDiopters(progress);
        startLabel.setText(getString(R.string.start_focus, dioptersToText(startDiopters)));
        camera.setFocus(startDiopters);
    }

    // Step 5.2: The end slider moved: remember the end focus, show it, and move the lens there
    private void onEndSliderMoved(int progress) {
        endDiopters = sliderToDiopters(progress);
        endLabel.setText(getString(R.string.end_focus, dioptersToText(endDiopters)));
        camera.setFocus(endDiopters);
    }

    // Step 5.3: The frames slider moved: remember how many photos to take (the lens does not move)
    private void onFramesSliderMoved(int count) {
        frameCount = count;
        framesLabel.setText(getString(R.string.frames_count, frameCount));
    }

    // Step 9.8: The capture button was tapped: check the settings, then start the countdown (or cancel a running one)
    private void onCaptureClicked() {
        // Step 9.6: without permission, the button leads to Settings instead
        if (needsPermission) { openAppSettings(); return; }
        // Step 9.8: a tap during the countdown cancels it
        if (countingDown) { cancelCountdown(); return; }
        // Step 8.4: one bracketing at a time
        if (bracketing) { showText(getString(R.string.bracketing_busy)); return; }
        // Step 5.5: stop here and explain the problem if the settings can't work
        int problem = checkSettings();
        if (problem != 0) { showText(getString(problem)); return; }
        // Step 8.1: the focus value for every frame, from start to end
        focusSteps = FocusSteps.compute(startDiopters, endDiopters, frameCount);
        showText(getString(R.string.focus_steps, frameCount, FocusSteps.toText(focusSteps)));
        // Step 9.8: sliders locked now; the button stays active, because a tap cancels the countdown
        setControlsEnabled(false);
        captureButton.setEnabled(true);
        countingDown = true;
        secondsLeft = COUNTDOWN_SECONDS;
        onCountdownTick();
    }

    // Step 9.8: Shows "Starting in 3…", "2…", "1…" once per second, then starts the bracketing (main thread)
    private void onCountdownTick() {
        if (secondsLeft == 0) {
            countingDown = false;
            startBracketing();
            return;
        }
        captureButton.setText(getString(R.string.countdown, secondsLeft));
        secondsLeft--;
        // Run this method again in one second
        uiHandler.postDelayed(countdownTick, 1000);
    }

    // Step 9.8: Stops the countdown before any photo is taken and gives the controls back
    private void cancelCountdown() {
        uiHandler.removeCallbacks(countdownTick);
        countingDown = false;
        captureButton.setText(R.string.capture);
        if (unsupportedReason == 0) setControlsEnabled(true);
        showText(getString(R.string.countdown_cancelled));
    }

    // Step 8.1–8.4 + 9.1–9.4: Starts the bracketing loop at the first frame (called when the countdown ends)
    private void startBracketing() {
        // Step 7.3: every capture gets its own folder
        sessionFolder = PHOTO_FOLDER + "/" + newSessionFolderName();
        // Step 8.4: start the loop at the first frame; onPhotoTaken moves on to the next one
        frameIndex = 0;
        bracketing = true;
        // Step 9.1 + 9.2: freeze exposure, ISO and white balance, so every frame has the same brightness and colours
        camera.lockSettings(true);
        // Step 9.4: no taps while the loop runs (the sliders are already locked since the countdown)
        captureButton.setEnabled(false);
        // Step 9.3: "Frame 1 of N"
        showProgress();
        // Step 8.2 + 8.3: move the lens to the first step, wait until it is still, then take the photo there
        camera.moveLensAndWait(focusSteps[0], camera::takePhoto);
    }

    // Step 8.4: Moves on to the next focus step, or finishes when every frame is taken (runs on CameraThread)
    private void nextFrame() {
        // The screen was left meanwhile: stop here
        if (!bracketing) return;
        frameIndex++;
        if (frameIndex < focusSteps.length) {
            // Step 9.3: "Frame 2 of N", "Frame 3 of N", …
            showProgress();
            // Same as the first frame: move, wait until still, take the photo
            camera.moveLensAndWait(focusSteps[frameIndex], camera::takePhoto);
        } else {
            finishBracketing();
            showText(getString(R.string.bracketing_done, focusSteps.length, sessionFolder));
            showToast(getString(R.string.bracketing_done, focusSteps.length, sessionFolder));
        }
    }

    // Step 9.4: Ends the loop (done, failed or screen left): auto settings back, controls back, "Capture" label back
    private void finishBracketing() {
        bracketing = false;
        // Step 9.1 + 9.2: back to auto exposure and white balance for the live preview
        camera.lockSettings(false);
        runOnUiThread(() -> {
            captureButton.setText(R.string.capture);
            setControlsEnabled(true);
        });
    }

    // Step 5.5: Checks the bracketing settings; returns the string id of the problem, or 0 if everything is fine
    private int checkSettings() {
        // The slider can't go below 2, but the loop in Stage 8 divides by (frameCount - 1), so check anyway
        if (frameCount < 2) return R.string.error_too_few_frames;
        if (Math.abs(endDiopters - startDiopters) < MIN_FOCUS_GAP) return R.string.error_same_focus;
        return 0;
    }

    // ===== Reports from CameraController (called on CameraThread) =====

    // Shows a status or error message from the camera
    @Override
    public void onStatus(String message) { showText(message); }

    // Step 9.5: Something went wrong: show it, and stop a running bracketing with a clear message
    @Override
    public void onError(String message) {
        showText(message);
        if (!bracketing) return;
        finishBracketing();
        // frameIndex = the frame that failed, so it is also the number of frames already saved
        showToast(getString(R.string.bracketing_stopped, frameIndex, message));
    }

    // Step 9.7: The preview frame size is known: give the preview view the same shape (called on CameraThread)
    @Override
    public void onPreviewSize(int width, int height) { runOnUiThread(() -> fitPreview(width, height)); }

    // Shows where the lens really is and whether it is moving
    @Override
    public void onLensUpdate(float diopters, boolean moving) {
        String text = getString(R.string.lens_state, diopters, dioptersToText(diopters), getString(moving ? R.string.lens_moving : R.string.lens_stationary));
        runOnUiThread(() -> lensText.setText(text));
    }

    // Step 7.1 + 7.3 + 8.4: A photo arrived: save it into the session folder, then continue the loop (runs on CameraThread)
    @Override
    public void onPhotoTaken(byte[] jpeg) {
        // Step 8.5: frame_001.jpg, frame_002.jpg … – the number is the position in the focus order (start → end)
        String fileName = String.format(Locale.US, "frame_%03d.jpg", frameIndex + 1);
        try {
            photoSaver.save(jpeg, sessionFolder, fileName);
            showText(getString(R.string.photo_saved, sessionFolder, fileName));
        } catch (IOException e) {
            // Step 8.4 + 9.5: a frame that can't be saved stops the loop (no point in continuing with gaps)
            onError(getString(R.string.save_failed, e.getMessage()));
            return;
        }
        // Step 8.4: this frame is saved, so start the next one (the Toast now comes once, at the end)
        nextFrame();
    }

    // ===== Helpers =====

    // Converts a slider position into diopters (left = closest focus, right = infinity); both sliders share max = 1000
    private float sliderToDiopters(int progress) { return (1f - progress / (float) startSeekBar.getMax()) * minFocusDistance; }

    // Turns diopters into a readable distance, for example "20 cm" or "infinity"
    private String dioptersToText(float diopters) {
        if (diopters <= 0f) return getString(R.string.distance_infinity);
        return getString(R.string.distance_cm, 100f / diopters);
    }

    // Step 7.3: Returns a new session folder name from the current date and time
    private static String newSessionFolderName() { return "session_" + LocalDateTime.now().format(SESSION_TIME); }

    // Step 9.3: Shows which frame is being taken on the capture button, for example "Frame 3 of 10"
    private void showProgress() {
        String text = getString(R.string.frame_progress, frameIndex + 1, focusSteps.length);
        runOnUiThread(() -> captureButton.setText(text));
    }

    // Step 9.7: Gives the preview the camera's real frame shape, so nothing is stretched
    private void fitPreview(int frameWidth, int frameHeight) {
        // Camera sizes are landscape (e.g. 1440 × 1080); on an upright phone the picture is turned, so it is taller than wide
        int shortSide = Math.min(frameWidth, frameHeight);
        int tallSide = Math.max(frameWidth, frameHeight);
        ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) previewView.getLayoutParams();
        // "width:height" – ConstraintLayout computes the height from the full screen width
        params.dimensionRatio = shortSide + ":" + tallSide;
        // New layout rules make Android lay the view out again; the controls follow, because they hang below it
        previewView.setLayoutParams(params);
    }

    // Step 9.4: Turns the three sliders and the capture button on or off (main thread only)
    private void setControlsEnabled(boolean enabled) {
        startSeekBar.setEnabled(enabled);
        endSeekBar.setEnabled(enabled);
        framesSeekBar.setEnabled(enabled);
        captureButton.setEnabled(enabled);
    }

    // Shows a message from any thread by switching to the main thread
    private void showText(String text) { runOnUiThread(() -> infoText.setText(text)); }

    // Step 7.4: Shows a short popup message from any thread (Toasts, like views, need the main thread)
    private void showToast(String text) { runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show()); }
}