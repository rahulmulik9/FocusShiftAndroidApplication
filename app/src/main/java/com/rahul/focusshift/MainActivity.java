package com.rahul.focusshift;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.stage2_check.Stage2CheckActivity;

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
        stage2Button.setOnClickListener(v -> openStage2());
    }

    // Step 2.2b: Opens the Stage 2 camera check screen
    private void openStage2() {
        // An Intent asks Android to start another Activity
        Intent intent = new Intent(this, Stage2CheckActivity.class);
        startActivity(intent);
    }
}