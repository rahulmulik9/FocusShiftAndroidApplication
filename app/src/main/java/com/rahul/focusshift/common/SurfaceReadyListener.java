package com.rahul.focusshift.common;

import android.graphics.SurfaceTexture;
import android.view.TextureView;

import androidx.annotation.NonNull;

/**
 * Turns TextureView's 4-method listener into one simple callback: "the surface is ready".
 *
 * Usage: textureView.setSurfaceTextureListener(new SurfaceReadyListener(this::onSurfaceReady));
 */
public class SurfaceReadyListener implements TextureView.SurfaceTextureListener {

    private final Runnable onReady;

    // Stores the method to call when the surface becomes ready
    public SurfaceReadyListener(Runnable onReady) { this.onReady = onReady; }

    // The surface is ready, so the camera can draw into it from now on
    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) { onReady.run(); }

    // The preview area changed size (not needed yet)
    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) { }

    // The surface is about to be destroyed; true lets Android release it
    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) { return true; }

    // A new frame was drawn (not needed)
    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) { }
}