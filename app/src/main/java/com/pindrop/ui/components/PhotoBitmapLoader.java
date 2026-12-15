package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;

/** A bounded bitmap cache shared by rounds; requests never include the Mapillary client token. */
final class PhotoBitmapLoader {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };

    /** GLES 2.0 only guarantees 2048, which is plenty for a flat photo filling the screen. */
    static final int FLAT_MAX_SIDE = 2048;
    /** 360° images need more pixels; 4096 is supported by practically every device's GPU. */
    static final int PANORAMA_MAX_SIDE = 4096;

    static Bitmap load(Context context, String uri, int maxSide) throws IOException {
        String key = maxSide + "|" + uri;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;

        byte[] bytes;

        if (uri.startsWith("file:///android_asset/")) {
            try (InputStream input = context.getAssets().open(uri.substring("file:///android_asset/".length()))) {
                bytes = read(input);
            }
        } else if (uri.startsWith("asset:///")) {
            try (InputStream input = context.getAssets().open(uri.substring("asset:///".length()))) {
                bytes = read(input);
            }
        } else if (uri.startsWith("https://")) {
            HttpURLConnection connection = (HttpURLConnection) new URL(uri).openConnection();
            try {
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("User-Agent", "Pindrop/1.0 (Android)");

                int status = connection.getResponseCode();
                if (status / 100 != 2) throw new HttpStatusException(status);

                try (InputStream input = connection.getInputStream()) { bytes = read(input); }
            } finally { connection.disconnect(); }
        } else throw new IOException("Unsupported photo URL");

        checkCancelled();

        BitmapFactory.Options dimensions = new BitmapFactory.Options();
        dimensions.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, dimensions);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;

        // inSampleSize only halves, so stop while the image is still at most 2x the target and
        // finish with an exact resize below. This keeps detail (5760 -> 4096 instead of 2880).
        while (dimensions.outWidth / options.inSampleSize > 2 * maxSide
                || dimensions.outHeight / options.inSampleSize > 2 * maxSide) options.inSampleSize *= 2;
        // Large images use 2 bytes per pixel: a 4096x2048 panorama is 16 MB instead of 32 MB.
        if (maxSide > FLAT_MAX_SIDE) options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);

        if (bitmap == null) throw new IOException("Invalid photo");
        checkCancelled();
        bitmap = fitWithin(bitmap, maxSide);
        CACHE.put(key, bitmap);
        return bitmap;
    }

    /** Scales down, keeping the aspect ratio, so neither side exceeds maxSide. */
    static Bitmap fitWithin(Bitmap bitmap, int maxSide) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= maxSide && height <= maxSide) return bitmap;
        float scale = Math.min(maxSide / (float) width, maxSide / (float) height);
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)), true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }

    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (true) {
            checkCancelled();
            int count = input.read(buffer);
            if (count < 0) break;
            output.write(buffer, 0, count);
            if (output.size() > 24 * 1024 * 1024) throw new IOException("Photo too large");
        }
        return output.toByteArray();
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Photo cancelled");
    }
    private PhotoBitmapLoader() { }

    /*
     * Carries the HTTP status code back to StreetPhotoView so expired CDN links (403/410) can
     * trigger a URL refresh instead of showing a generic offline error.
     *
     * Connects to: PhotoBitmapLoader.load() and StreetPhotoView.beginLoad().
     */
    static final class HttpStatusException extends IOException {
        final int statusCode;

        HttpStatusException(int statusCode) {
            super("Photo request failed (HTTP " + statusCode + ")");
            this.statusCode = statusCode;
        }
    }
}
