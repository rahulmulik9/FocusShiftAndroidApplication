package com.rahul.focusshift.stage3_preview;

import android.graphics.SurfaceTexture;
import android.os.Bundle;
import android.view.TextureView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;

public class Stage3PreviewActivity extends AppCompatActivity {

    private TextureView previewView;
    private TextView infoText;
    // Step 3.2: Android calls these methods when the preview surface changes state
    private final TextureView.SurfaceTextureListener surfaceListener =
            new TextureView.SurfaceTextureListener() {

                // The surface is ready; the camera can draw into it from now on
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                    infoText.setText(getString(R.string.surface_ready, width, height));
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
    }
}