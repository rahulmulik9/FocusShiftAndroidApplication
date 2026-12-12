package com.rahul.focusshift.common;

import android.widget.SeekBar;

import java.util.function.IntConsumer;

/**
 * Turns SeekBar's 3-method listener into one simple callback: "the slider moved to X".
 *
 * Usage: seekBar.setOnSeekBarChangeListener(new SeekBarChangeAdapter(this::onSliderMoved));
 */
public class SeekBarChangeAdapter implements SeekBar.OnSeekBarChangeListener {

    private final IntConsumer onMoved;

    // Stores the method to call whenever the slider moves
    public SeekBarChangeAdapter(IntConsumer onMoved) { this.onMoved = onMoved; }

    // The slider moved (by the user or by code): pass the new position on
    @Override
    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { onMoved.accept(progress); }

    // The user touched the slider (not needed)
    @Override
    public void onStartTrackingTouch(SeekBar seekBar) { }

    // The user let go of the slider (not needed)
    @Override
    public void onStopTrackingTouch(SeekBar seekBar) { }
}