package com.rahul.focusshift.common;

import android.os.Handler;
import android.os.HandlerThread;

/**
 * A background thread with a job queue for camera work, so the main (UI) thread never waits on the camera.
 *
 * Usage: start() in onStart, stop() in onStop, and pass getHandler() to Camera2 calls.
 */
public class CameraThread {

    private HandlerThread thread;
    private Handler handler;

    // Creates and starts the background thread
    public void start() {
        thread = new HandlerThread("CameraThread");
        thread.start();
        // The Handler is how jobs are sent to that thread's queue
        handler = new Handler(thread.getLooper());
    }

    // Lets queued jobs finish, then stops the thread
    public void stop() {
        if (thread == null) return;
        thread.quitSafely();
        try {
            // Wait until the thread has really finished
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        thread = null;
        handler = null;
    }

    // Returns the Handler for the camera thread (null while stopped)
    public Handler getHandler() { return handler; }
}