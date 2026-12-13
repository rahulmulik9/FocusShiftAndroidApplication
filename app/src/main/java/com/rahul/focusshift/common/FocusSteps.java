package com.rahul.focusshift.common;

import java.util.Locale;

/**
 * Plain Java math for focus bracketing: which focus value each frame gets.
 * No Android classes here, so it is easy to read and to test.
 */
public final class FocusSteps {

    // Only static methods, so no objects of this class are needed
    private FocusSteps() { }

    // Step 8.1: Returns `count` focus values from start to end (both included), evenly spaced in diopters
    public static float[] compute(float start, float end, int count) {
        float[] steps = new float[count];
        // count frames have count - 1 gaps between them
        float step = (end - start) / (count - 1);
        for (int i = 0; i < count; i++) steps[i] = start + i * step;
        // Float rounding can leave the last value slightly off; make it exactly the end focus
        steps[count - 1] = end;
        return steps;
    }

    // Step 8.1: Formats the steps as text, for example "10.00, 8.89, 7.78"
    public static String toText(float[] steps) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) sb.append(", ");
            // Locale.US: always a dot as decimal separator, whatever the phone's language
            sb.append(String.format(Locale.US, "%.2f", steps[i]));
        }
        return sb.toString();
    }
}