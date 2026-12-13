package com.rahul.focusshift.common;

import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.util.Size;

/**
 * Read-only questions about the phone's cameras. Nothing here opens a camera.
 */
public final class CameraInfo {

    // Only static methods, so no objects of this class are needed
    private CameraInfo() { }

    // Returns the ID of the first back-facing camera, or null if there is none
    public static String findBackCameraId(CameraManager manager) {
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

    // Returns the closest focus distance in diopters (0 if fixed focus or unknown)
    public static float minFocusDistance(CameraManager manager, String cameraId) {
        if (cameraId == null) return 0f;
        try {
            Float value = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            return value != null ? value : 0f;
        } catch (CameraAccessException e) {
            return 0f;
        }
    }

    // Returns the largest preview size the camera supports within maxWidth × maxHeight
    public static Size choosePreviewSize(CameraManager manager, String cameraId, int maxWidth, int maxHeight) throws CameraAccessException {
        StreamConfigurationMap map = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        // All sizes this camera can send to a TextureView
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        Size best = null;
        for (Size s : sizes) {
            boolean fits = s.getWidth() <= maxWidth && s.getHeight() <= maxHeight;
            if (fits && (best == null || area(s) > area(best))) best = s;
        }
        return best != null ? best : sizes[0];
    }

    // Step 9.7: Like choosePreviewSize, but only sizes with the same shape (aspect ratio) as `shape`, e.g. the photo
    public static Size choosePreviewSize(CameraManager manager, String cameraId, int maxWidth, int maxHeight, Size shape) throws CameraAccessException {
        StreamConfigurationMap map = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        Size best = null;
        for (Size s : sizes) {
            boolean fits = s.getWidth() <= maxWidth && s.getHeight() <= maxHeight;
            // Same shape: width/height equal, compared by cross-multiplying (no rounding problems with fractions)
            boolean sameShape = (long) s.getWidth() * shape.getHeight() == (long) s.getHeight() * shape.getWidth();
            if (fits && sameShape && (best == null || area(s) > area(best))) best = s;
        }
        // No size with that shape: fall back to the normal choice
        return best != null ? best : choosePreviewSize(manager, cameraId, maxWidth, maxHeight);
    }

    // Step 6.1: Returns the largest JPEG photo size the camera supports
    public static Size largestJpegSize(CameraManager manager, String cameraId) throws CameraAccessException {
        StreamConfigurationMap map = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
        Size best = sizes[0];
        for (Size s : sizes) if (area(s) > area(best)) best = s;
        return best;
    }

    // Step 7.5: Returns how many degrees the camera sensor is rotated inside the phone (usually 90 for back cameras)
    public static int sensorOrientation(CameraManager manager, String cameraId) {
        if (cameraId == null) return 0;
        try {
            Integer value = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SENSOR_ORIENTATION);
            return value != null ? value : 0;
        } catch (CameraAccessException e) {
            return 0;
        }
    }

    // Step 9.6: Returns true if the app can move the lens itself (not fixed focus, and autofocus can be switched off)
    public static boolean supportsManualFocus(CameraManager manager, String cameraId) {
        if (cameraId == null) return false;
        try {
            CameraCharacteristics chars = manager.getCameraCharacteristics(cameraId);
            Float minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            boolean lensMoves = minFocus != null && minFocus > 0f;
            boolean afOff = contains(chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES), CameraCharacteristics.CONTROL_AF_MODE_OFF);
            return lensMoves && afOff;
        } catch (CameraAccessException e) {
            return false;
        }
    }

    // Step 9.6: Returns true if the app may set exposure time and ISO itself (the MANUAL_SENSOR capability)
    public static boolean supportsManualSensor(CameraManager manager, String cameraId) {
        if (cameraId == null) return false;
        try {
            int[] caps = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            return contains(caps, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);
        } catch (CameraAccessException e) {
            return false;
        }
    }

    // Step 9.6: Returns true if the array contains the value (some cameras return null instead of an empty array)
    private static boolean contains(int[] array, int value) {
        if (array == null) return false;
        for (int item : array) if (item == value) return true;
        return false;
    }

    // Returns the number of pixels in a size
    private static int area(Size s) { return s.getWidth() * s.getHeight(); }
}