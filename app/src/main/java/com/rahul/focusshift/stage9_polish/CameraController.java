package com.rahul.focusshift.stage9_polish;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rahul.focusshift.R;
import com.rahul.focusshift.common.CameraInfo;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/**
 * All Camera2 work for Stage 9: open the camera, show the preview, set manual focus, take a photo, close.
 *
 * The screen only calls open(), setFocus(), moveLensAndWait(), lockSettings(), takePhoto() and close(), and gets reports back through Listener.
 * Chain: open → onOpened → createPreviewSession → onConfigured → startPreview → frames + lens reports.
 */
public class CameraController {

    // How the controller reports back to the screen (both methods are called on CameraThread)
    public interface Listener {
        // A status message to show (everything is fine)
        void onStatus(String message);

        // Step 9.5: Something went wrong (camera lost, photo failed, …); a running bracketing must stop
        void onError(String message);

        // Where the lens really is and whether it is moving (only called when something changed)
        void onLensUpdate(float diopters, boolean moving);

        // Step 6.5: A photo arrived as a complete JPEG file in memory
        void onPhotoTaken(byte[] jpeg);

        // Step 9.7: The preview runs with frames of this size (landscape, as the sensor sees them)
        void onPreviewSize(int width, int height);
    }

    private static final int MAX_PREVIEW_WIDTH = 1920;
    private static final int MAX_PREVIEW_HEIGHT = 1080;
    // Step 8.2: the lens counts as settled after this many stationary preview frames in a row
    private static final int STILL_FRAMES_NEEDED = 2;
    // Step 8.2: give up waiting after this many frames (about 3 seconds at 30 fps)
    private static final int SETTLE_TIMEOUT_FRAMES = 90;
    // Step 9.5: a photo that has not arrived after this long counts as lost
    private static final long PHOTO_TIMEOUT_MS = 5000;

    private final Context context;
    private final Listener listener;
    private final CameraManager manager;

    // Given to us in open()
    private String cameraId;
    private SurfaceTexture texture;
    private Handler handler;

    // Handed to us by Android in callbacks
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;

    // Created by us
    private Size previewSize;
    private Surface previewSurface;
    private CaptureRequest.Builder previewRequestBuilder;   // the preview "order form", reused for every focus change
    private Size photoSize;                                 // Step 6.1: full JPEG photo size
    private ImageReader imageReader;                        // Step 6.1: second "inbox" that receives JPEG photos
    private int sensorOrientation;                          // Step 7.5: how the sensor is turned inside the phone, in degrees
    private volatile float focusDiopters = 0f;              // focus to use (0 = infinity), set from the main thread

    // Step 8.2: "wait until the lens has settled" state (only used on CameraThread)
    private float settleTarget;          // the focus the lens is moving to
    private Runnable onLensSettled;      // what to do once the lens is still; null = nobody is waiting
    private int settleFrames;            // preview frames checked since the move started
    private int stillFrames;             // stationary frames in a row at the new focus

    // Step 9.1: exposure lock (only used on CameraThread)
    private Long lastExposureTime;       // exposure time (nanoseconds) of the newest preview frame, chosen by auto exposure
    private Integer lastSensitivity;     // ISO of the newest preview frame, chosen by auto exposure
    private boolean settingsLocked;      // true: exposure (if possible) and white balance are frozen
    private boolean manualSensorSupported;   // Step 9.6: false on phones without MANUAL_SENSOR: exposure can't be frozen
    private long lockedExposureTime;
    private int lockedSensitivity;

    // Last lens values reported, so the screen is only told about changes
    private float lastLensDiopters = -1f;
    private boolean lastLensMoving;

    // Step 9.5: runs if a requested photo never arrives (scheduled in capturePhoto, cancelled when the photo comes)
    private final Runnable photoTimeout = () -> fail(R.string.photo_timeout);

    // ===== Callbacks (Android calls these on CameraThread) =====

    // Reports what happened to the camera after openCamera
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
            fail(R.string.camera_disconnected);
        }

        // The camera failed, so release it and show the error code
        @Override
        public void onError(@NonNull CameraDevice camera, int error) {
            releaseCamera(camera);
            fail(R.string.camera_error, error);
        }
    };

    // Reports whether the capture session could be set up
    private final CameraCaptureSession.StateCallback sessionStateCallback = new CameraCaptureSession.StateCallback() {

        // The session is ready, so start sending frames to the preview
        @Override
        public void onConfigured(@NonNull CameraCaptureSession session) {
            captureSession = session;
            startPreview();
        }

        // The camera could not use the outputs we gave it
        @Override
        public void onConfigureFailed(@NonNull CameraCaptureSession session) { fail(R.string.session_failed, "configuration failed"); }
    };

    // Receives the "receipt" of every preview frame (~30 times per second)
    private final CameraCaptureSession.CaptureCallback previewCaptureCallback = new CameraCaptureSession.CaptureCallback() {

        // A frame finished: pass on where the lens really was
        @Override
        public void onCaptureCompleted(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request, @NonNull TotalCaptureResult result) {
            reportLens(result);
            // Step 9.1: remember what auto exposure chose, so it can be frozen later
            rememberExposure(result);
            // Step 8.2: if someone is waiting for the lens, check whether it has settled
            checkLensSettled(request, result);
        }
    };

    // Step 6.4: Receives the "receipt" of the photo request (the photo itself arrives in onPhotoAvailable)
    private final CameraCaptureSession.CaptureCallback photoCaptureCallback = new CameraCaptureSession.CaptureCallback() {

        // The camera could not take the photo
        @Override
        public void onCaptureFailed(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request, @NonNull CaptureFailure failure) {
            // Step 9.5: no photo will come, so stop waiting for it (handler is null if the camera was just closed)
            if (handler != null) handler.removeCallbacks(photoTimeout);
            fail(R.string.photo_failed, "reason " + failure.getReason());
        }
    };

    // ===== Public API (called by the screen on the main thread) =====

    // Stores what the controller needs; the camera itself is opened later with open()
    public CameraController(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.manager = context.getSystemService(CameraManager.class);
    }

    // Opens the camera and shows its preview on the given surface; results come back on the given thread
    public void open(String cameraId, SurfaceTexture texture, Handler handler) {
        if (cameraId == null) { fail(R.string.no_back_camera); return; }
        // Written out here so Android Studio sees the permission check right before openCamera
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail(R.string.camera_permission_denied);
            return;
        }
        this.cameraId = cameraId;
        this.texture = texture;
        this.handler = handler;
        try {
            // handler makes the callbacks run on CameraThread
            manager.openCamera(cameraId, cameraStateCallback, handler);
        } catch (CameraAccessException e) {
            fail(R.string.camera_open_failed, e.getMessage());
        }
    }

    // Moves the lens to the given focus in diopters (0 = infinity); safe to call before open()
    public void setFocus(float diopters) {
        focusDiopters = diopters;
        if (handler == null) return;
        // Run on CameraThread, like every other camera call
        handler.post(this::updatePreview);
    }

    // Step 8.2: Moves the lens to the given focus and runs onSettled (on CameraThread) once the lens has stopped moving
    public void moveLensAndWait(float diopters, Runnable onSettled) {
        if (handler == null) { fail(R.string.camera_not_ready); return; }
        handler.post(() -> {
            settleTarget = diopters;
            settleFrames = 0;
            stillFrames = 0;
            onLensSettled = onSettled;
            // Same as the slider: change the preview order form, the lens starts moving
            focusDiopters = diopters;
            updatePreview();
        });
    }

    // Step 9.1 + 9.2: Freezes (true) or releases (false) exposure time, ISO and white balance for the preview and all photos
    public void lockSettings(boolean lock) {
        if (handler == null) return;
        handler.post(() -> {
            if (lock) {
                if (manualSensorSupported) {
                    // Auto exposure has not reported values yet (preview just started)
                    if (lastExposureTime == null || lastSensitivity == null) { report(R.string.exposure_lock_failed); return; }
                    lockedExposureTime = lastExposureTime;
                    lockedSensitivity = lastSensitivity;
                    // Shown as a fraction of a second, e.g. 1/50 s
                    report(R.string.settings_locked, Math.round(1_000_000_000.0 / lockedExposureTime), lockedSensitivity);
                } else {
                    // Step 9.6: without MANUAL_SENSOR only white balance can be frozen; exposure stays automatic
                    report(R.string.settings_locked_wb_only);
                }
                settingsLocked = true;
            } else {
                settingsLocked = false;
            }
            updatePreview();
        });
    }

    // Step 6.4: Takes one full-size JPEG photo at the current focus (what the preview shows)
    public void takePhoto() {
        if (handler == null) { fail(R.string.camera_not_ready); return; }
        // Run on CameraThread, like every other camera call
        handler.post(this::capturePhoto);
    }

    // Releases the session, the camera and the preview surface (in that order)
    public void close() {
        previewRequestBuilder = null;
        onLensSettled = null;   // Step 8.2: nobody waits for a lens that is being closed
        settingsLocked = false; // Step 9.1: a reopened camera starts with auto exposure again
        lastExposureTime = null;
        lastSensitivity = null;
        if (captureSession != null) { captureSession.close(); captureSession = null; }
        if (cameraDevice != null) releaseCamera(cameraDevice);
        // A new Surface is created each time the camera opens, so free the old one
        if (previewSurface != null) { previewSurface.release(); previewSurface = null; }
        // Step 6.1: free the photo inbox and its memory
        if (imageReader != null) { imageReader.close(); imageReader = null; }
        // Step 9.5: a closed camera delivers no photo, so no "photo lost" message either
        if (handler != null) handler.removeCallbacks(photoTimeout);
        handler = null;
        lastLensDiopters = -1f;
    }

    // ===== The chain (runs on CameraThread) =====

    // Connects the open camera to the preview surface by creating a capture session
    private void createPreviewSession() {
        try {
            // Step 6.1 + 9.7: the photo size first, so the preview can get the same shape (4:3 on the Edge 30)
            photoSize = CameraInfo.largestJpegSize(manager, cameraId);
            previewSize = CameraInfo.choosePreviewSize(manager, cameraId, MAX_PREVIEW_WIDTH, MAX_PREVIEW_HEIGHT, photoSize);
            // The TextureView's buffer must match the camera's frame size
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            // The camera writes frames into a Surface, not directly into the TextureView
            previewSurface = new Surface(texture);

            // Step 6.1: a second inbox for full-size JPEG photos
            sensorOrientation = CameraInfo.sensorOrientation(manager, cameraId);
            manualSensorSupported = CameraInfo.supportsManualSensor(manager, cameraId);
            // maxImages = 2: at most two photos waiting to be read at the same time
            imageReader = ImageReader.newInstance(photoSize.getWidth(), photoSize.getHeight(), ImageFormat.JPEG, 2);
            // Step 6.5: when a photo lands in the inbox, read it on CameraThread
            imageReader.setOnImageAvailableListener(this::onPhotoAvailable, handler);

            // Step 6.3: the session must know ALL outputs in advance; each request later picks its own target
            List<OutputConfiguration> outputs = Arrays.asList(
                    new OutputConfiguration(previewSurface),                // output 1: the screen
                    new OutputConfiguration(imageReader.getSurface()));     // output 2: JPEG photos

            SessionConfiguration config = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,       // normal session
                    outputs,                                    // WHAT: all outputs
                    handler::post,                              // WHICH THREAD: CameraThread
                    sessionStateCallback);                      // WHO gets the result
            cameraDevice.createCaptureSession(config);
        } catch (CameraAccessException e) {
            fail(R.string.session_failed, e.getMessage());
        }
    }

    // Sends preview frames to the surface, again and again, with autofocus off and our focus
    private void startPreview() {
        try {
            previewRequestBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewRequestBuilder.addTarget(previewSurface);
            // Autofocus off, so the lens stays where we put it
            previewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            previewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
            captureSession.setRepeatingRequest(previewRequestBuilder.build(), previewCaptureCallback, handler);
            // Step 6.3: the session accepted both outputs (preview + photo)
            report(R.string.photo_output_ready, photoSize.getWidth(), photoSize.getHeight());
            // Step 9.7: tell the screen the frame shape, so it can size the preview without stretching
            listener.onPreviewSize(previewSize.getWidth(), previewSize.getHeight());
        } catch (CameraAccessException e) {
            fail(R.string.preview_failed, e.getMessage());
        }
    }

    // Step 9.1: Sends the current focus and exposure settings to the camera by replacing the repeating request
    private void updatePreview() {
        // Preview not running yet, or already closed: nothing to update
        if (captureSession == null || previewRequestBuilder == null) return;
        try {
            previewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
            applyLockedSettings(previewRequestBuilder);
            // Replaces the old repeating request; the lens moves from the next frame on
            captureSession.setRepeatingRequest(previewRequestBuilder.build(), previewCaptureCallback, handler);
        } catch (CameraAccessException | IllegalStateException e) {
            // IllegalStateException: the session was closed while this job was waiting
            fail(R.string.preview_failed, e.getMessage());
        }
    }

    // Step 6.4: Builds a one-time "order form" for a full-size photo and sends it to the camera
    private void capturePhoto() {
        // The preview must be running: the session and camera exist only then
        if (captureSession == null || cameraDevice == null) { fail(R.string.camera_not_ready); return; }
        try {
            // STILL_CAPTURE template: settings tuned for the best single photo (not for speed)
            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            // Only the photo inbox: this request does not send anything to the screen
            builder.addTarget(imageReader.getSurface());
            // Same manual focus as the preview, so the photo matches what the user sees
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopters);
            builder.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            // Step 9.1: the same exposure as the preview (frozen during bracketing)
            applyLockedSettings(builder);
            // Step 7.5: the sensor sits sideways in the phone; this tells the camera how to turn the photo
            // so it shows upright (assumes the phone is held upright, in portrait)
            builder.set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation);
            // capture = once (setRepeatingRequest = again and again); the preview keeps running alongside
            captureSession.capture(builder.build(), photoCaptureCallback, handler);
            report(R.string.photo_requested, focusDiopters);
            // Step 9.5: if the photo has not arrived in time, report it instead of waiting forever
            handler.postDelayed(photoTimeout, PHOTO_TIMEOUT_MS);
        } catch (CameraAccessException | IllegalStateException e) {
            fail(R.string.photo_failed, e.getMessage());
        }
    }

    // Step 6.5: Takes the photo out of the inbox, copies its JPEG bytes and hands them to the screen
    private void onPhotoAvailable(ImageReader reader) {
        // Step 9.5: the photo arrived, so cancel the "photo lost" timer (handler is null if the camera was just closed)
        if (handler != null) handler.removeCallbacks(photoTimeout);
        // try-with-resources closes the Image even if something fails; an unclosed Image blocks the inbox
        try (Image image = reader.acquireNextImage()) {
            if (image == null) return;
            // A JPEG Image has one "plane": a buffer that holds the complete JPEG file
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            byte[] jpeg = new byte[buffer.remaining()];
            buffer.get(jpeg);
            listener.onPhotoTaken(jpeg);
        }
    }

    // Step 9.1 + 9.2: Puts auto mode, or the frozen exposure + white balance, on an order form
    private void applyLockedSettings(CaptureRequest.Builder builder) {
        // Step 9.6: exposure is only frozen on phones that allow manual exposure (MANUAL_SENSOR)
        if (settingsLocked && manualSensorSupported) {
            // Auto exposure off: the camera uses exactly these values
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, lockedExposureTime);
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, lockedSensitivity);
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        }
        // Step 9.2: auto white balance keeps running, but its colour correction stays frozen while locked
        builder.set(CaptureRequest.CONTROL_AWB_LOCK, settingsLocked);
    }

    // Step 9.1: Remembers the exposure time and ISO auto exposure used for a preview frame
    private void rememberExposure(TotalCaptureResult result) {
        // While locked, the frames carry our own values, so there is nothing new to learn
        if (settingsLocked) return;
        Long time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        if (time != null) lastExposureTime = time;
        if (iso != null) lastSensitivity = iso;
    }

    // Step 8.2: Called for every preview frame; runs the waiting task once the lens is still at the new focus
    private void checkLensSettled(CaptureRequest request, TotalCaptureResult result) {
        if (onLensSettled == null) return;
        settleFrames++;
        // Only frames made with the NEW focus count: frames already in the pipeline still carry the old focus
        Float asked = request.get(CaptureRequest.LENS_FOCUS_DISTANCE);
        boolean newFocus = asked != null && Math.abs(asked - settleTarget) < 0.001f;
        Integer state = result.get(CaptureResult.LENS_STATE);
        boolean still = state != null && state == CaptureResult.LENS_STATE_STATIONARY;
        stillFrames = (newFocus && still) ? stillFrames + 1 : 0;

        boolean timedOut = settleFrames >= SETTLE_TIMEOUT_FRAMES;
        if (stillFrames < STILL_FRAMES_NEEDED && !timedOut) return;

        // Clear first: the task may start the next wait
        Runnable task = onLensSettled;
        onLensSettled = null;
        if (timedOut) report(R.string.lens_settle_timeout);
        else report(R.string.lens_settled, settleTarget, settleFrames);
        task.run();
    }

    // Reads where the lens was for one frame and reports it, but only when something changed
    private void reportLens(TotalCaptureResult result) {
        Float lens = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
        Integer state = result.get(CaptureResult.LENS_STATE);
        if (lens == null) return;
        boolean moving = state != null && state == CaptureResult.LENS_STATE_MOVING;
        // ~30 results per second: skip the ones that look the same as the last report
        if (Math.abs(lens - lastLensDiopters) < 0.01f && moving == lastLensMoving) return;
        lastLensDiopters = lens;
        lastLensMoving = moving;
        listener.onLensUpdate(lens, moving);
    }

    // ===== Helpers =====

    // Closes the given camera and forgets our handle to it
    private void releaseCamera(CameraDevice camera) {
        camera.close();
        cameraDevice = null;
    }

    // Sends a text from strings.xml to the screen
    private void report(int stringId, Object... args) { listener.onStatus(context.getString(stringId, args)); }

    // Step 9.5: Sends an error text from strings.xml to the screen, which stops a running bracketing
    private void fail(int stringId, Object... args) { listener.onError(context.getString(stringId, args)); }
}