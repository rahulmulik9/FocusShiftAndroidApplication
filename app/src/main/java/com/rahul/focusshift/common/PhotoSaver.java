package com.rahul.focusshift.common;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Saves JPEG bytes as photos in the phone's Pictures folder, using MediaStore (no permission needed on Android 10+).
 *
 * Usage: Uri uri = new PhotoSaver(context).save(jpegBytes, "FocusStack", "photo_123.jpg");
 */
public class PhotoSaver {

    private final ContentResolver resolver;

    // Keeps the ContentResolver: the app's connection to Android's shared databases like MediaStore
    public PhotoSaver(Context context) { resolver = context.getContentResolver(); }

    // Step 7.1: Saves JPEG bytes as a new photo in Pictures/<folder>; returns its address, throws if anything fails
    public Uri save(byte[] jpeg, String folder, String fileName) throws IOException {
        // 1. Describe the new photo: name, type, folder
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folder);
        // Hidden from the gallery until all bytes are written
        values.put(MediaStore.Images.Media.IS_PENDING, 1);

        // 2. Ask MediaStore for a new, empty photo entry; Android answers with its address (Uri)
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("MediaStore could not create the photo entry");

        // 3. Write the JPEG bytes into the entry
        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) throw new IOException("Could not open the photo for writing");
            out.write(jpeg);
        } catch (IOException e) {
            // Remove the half-written entry, so no broken photo appears in the gallery
            resolver.delete(uri, null, null);
            throw e;
        }

        // 4. Writing finished: make the photo visible to the gallery
        values.clear();
        values.put(MediaStore.Images.Media.IS_PENDING, 0);
        resolver.update(uri, values, null, null);
        return uri;
    }
}