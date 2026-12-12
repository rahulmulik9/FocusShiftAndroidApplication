package com.rahul.focusshift.common;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

/**
 * Checks the camera permission and shows Android's popup when needed.
 *
 * Must be created while the Activity is being created (as a field), because it registers
 * the permission launcher:
 *   private final CameraPermission cameraPermission = new CameraPermission(this, this::onGranted, this::onDenied);
 */
public class CameraPermission {

    private final ComponentActivity activity;
    private final Runnable onGranted;
    private final Runnable onDenied;
    private final ActivityResultLauncher<String> launcher;

    // Registers the permission popup and stores what to do for each answer
    public CameraPermission(ComponentActivity activity, Runnable onGranted, Runnable onDenied) {
        this.activity = activity;
        this.onGranted = onGranted;
        this.onDenied = onDenied;
        // Registration is only allowed before the Activity has started
        launcher = activity.registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::onResult);
    }

    // Runs onGranted straight away if allowed, otherwise shows the popup
    public void request() {
        if (isGranted(activity)) onGranted.run();
        else launcher.launch(Manifest.permission.CAMERA);
    }

    // Returns true if the app may use the camera right now
    public static boolean isGranted(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    // Receives the user's answer from the popup
    private void onResult(boolean granted) {
        if (granted) onGranted.run();
        else onDenied.run();
    }
}