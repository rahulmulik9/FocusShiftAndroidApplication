package com.rahul.focusshift;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.stage2_check.Stage2CheckActivity;
import com.rahul.focusshift.stage3_preview.Stage3PreviewActivity;
import com.rahul.focusshift.stage4_manualfocus.Stage4ManualFocusActivity;
import com.rahul.focusshift.stage5_controls.Stage5ControlsActivity;
import com.rahul.focusshift.stage6_capture.Stage6CaptureActivity;
import com.rahul.focusshift.stage7_save.Stage7SaveActivity;
import com.rahul.focusshift.stage8_bracketing.Stage8BracketingActivity;
import com.rahul.focusshift.stage9_polish.Stage9PolishActivity;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Step 2.2b: menu button for Stage 2
        Button stage2Button = findViewById(R.id.stage2Button);
        // Menu buttons: one per stage
        findViewById(R.id.stage2Button).setOnClickListener(v -> openScreen(Stage2CheckActivity.class));
        findViewById(R.id.stage3Button).setOnClickListener(v -> openScreen(Stage3PreviewActivity.class));
        findViewById(R.id.stage4Button).setOnClickListener(v -> openScreen(Stage4ManualFocusActivity.class));
        findViewById(R.id.stage5Button).setOnClickListener(v -> openScreen(Stage5ControlsActivity.class));
        findViewById(R.id.stage6Button).setOnClickListener(v -> openScreen(Stage6CaptureActivity.class));
        findViewById(R.id.stage7Button).setOnClickListener(v -> openScreen(Stage7SaveActivity.class));
        findViewById(R.id.stage8Button).setOnClickListener(v -> openScreen(Stage8BracketingActivity.class));
        findViewById(R.id.stage9Button).setOnClickListener(v -> openScreen(Stage9PolishActivity.class));
    }

    // Step 3.1: Opens the given screen (used by all menu buttons)
    private void openScreen(Class<? extends Activity> screen) {
        // An Intent asks Android to start another Activity
        startActivity(new Intent(this, screen));
    }
}