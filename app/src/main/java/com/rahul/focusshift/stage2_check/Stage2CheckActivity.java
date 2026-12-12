package com.rahul.focusshift.stage2_check;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.rahul.focusshift.R;

public class Stage2CheckActivity extends AppCompatActivity {

    private TextView infoText;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_stage2_check);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Step 2.3: find the views and react to the button
        infoText = findViewById(R.id.infoText);
        Button checkButton = findViewById(R.id.checkButton);
        checkButton.setOnClickListener(v -> onCheckClicked());
    }
    // Step 2.3: Runs when the Check camera button is tapped
    private void onCheckClicked() {
        infoText.setText(R.string.button_works);
    }
}