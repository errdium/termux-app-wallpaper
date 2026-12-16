package com.termux.view;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;

import androidx.annotation.Nullable;

/**
 * Draws an optional wallpaper image behind the terminal text.
 *
 * <p>The source image is scaled with a center crop to fill the terminal view. Blur is applied by a
 * separable box blur (three passes approximate a gaussian blur) and brightness by a color filter,
 * so changing the brightness does not require re-blurring the image. The processed bitmap is
 * cached and only rebuilt when the image, blur radius or view size changes.</p>
 */
public final class TerminalWallpaper {

    private static final int MAX_BLUR_RADIUS = 50;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private Bitmap mSourceBitmap;
    private Bitmap mProcessedBitmap;
    private int mProcessedWidth = -1;
    private int mProcessedHeight = -1;
    private int mProcessedBlurRadius = -1;

    private int mBlurRadius = 0;
    private float mBrightness = 1f;

    /** Set the source image, or {@code null} to disable the wallpaper. */
    public void setBitmap(@Nullable Bitmap bitmap) {
        if (bitmap == mSourceBitmap) return;
        mSourceBitmap = bitmap;
        clearProcessedBitmap();
    }

    /**
     * Set brightness in percent. {@code 0} leaves the image unchanged, {@code -100} makes it black
     * and {@code 100} doubles its brightness.
     */
    public void setBrightness(int percent) {
        float brightness = 1f + Math.max(-100, Math.min(100, percent)) / 100f;
        if (brightness == mBrightness) return;
        mBrightness = brightness;

        if (brightness == 1f) {
            mPaint.setColorFilter(null);
        } else {
            mPaint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                brightness, 0, 0, 0, 0,
                0, brightness, 0, 0, 0,
                0, 0, brightness, 0, 0,
                0, 0, 0, 1, 0
            })));
        }
    }

    /** Set the blur radius in device pixels. {@code 0} disables blurring. */
    public void setBlurRadius(int radius) {
        radius = Math.max(0, Math.min(MAX_BLUR_RADIUS, radius));
        if (radius == mBlurRadius) return;
        mBlurRadius = radius;
        clearProcessedBitmap();
    }

    /** Draw the wallpaper covering the whole area. Returns whether anything was drawn. */
    public boolean draw(Canvas canvas, int width, int height) {
        if (mSourceBitmap == null || width <= 0 || height <= 0) return false;

        prepareBitmap(width, height);
        if (mProcessedBitmap == null) return false;

        canvas.drawBitmap(mProcessedBitmap, 0f, 0f, mPaint);
        return true;
    }

    private void clearProcessedBitmap() {
        // Do not recycle the bitmap: a hardware accelerated canvas may still reference it in a
        // pending display list. Let the garbage collector reclaim it instead.
        mProcessedBitmap = null;
        mProcessedWidth = -1;
        mProcessedHeight = -1;
        mProcessedBlurRadius = -1;
    }

    private void prepareBitmap(int width, int height) {
        if (mProcessedBitmap != null && mProcessedWidth == width && mProcessedHeight == height &&
            mProcessedBlurRadius == mBlurRadius) return;

        clearProcessedBitmap();

        Bitmap scaled = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(scaled);

        float scale = Math.max((float) width / mSourceBitmap.getWidth(),
            (float) height / mSourceBitmap.getHeight());
        float scaledWidth = mSourceBitmap.getWidth() * scale;
        float scaledHeight = mSourceBitmap.getHeight() * scale;
        RectF destination = new RectF((width - scaledWidth) / 2f, (height - scaledHeight) / 2f,
            (width + scaledWidth) / 2f, (height + scaledHeight) / 2f);

        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(mSourceBitmap, null, destination, paint);

        if (mBlurRadius > 0) {
            mProcessedBitmap = blur(scaled, mBlurRadius);
        } else {
            mProcessedBitmap = scaled;
        }

        mProcessedWidth = width;
        mProcessedHeight = height;
        mProcessedBlurRadius = mBlurRadius;
    }

    /** Fast separable box blur. Three passes give a gaussian-like result. */
    private static Bitmap blur(Bitmap source, int radius) {
        // Blur a smaller image and scale it back up: this is much cheaper on high resolution
        // screens and the upscaling itself adds to the smooth result.
        int width = source.getWidth();
        int height = source.getHeight();
        int divisor = Math.max(1, radius / 2);
        int smallWidth = Math.max(1, width / divisor);
        int smallHeight = Math.max(1, height / divisor);
        int smallRadius = Math.max(1, radius / divisor);

        Bitmap small = Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true);
        int[] pixels = new int[smallWidth * smallHeight];
        int[] temporary = new int[pixels.length];
        small.getPixels(pixels, 0, smallWidth, 0, 0, smallWidth, smallHeight);

        for (int pass = 0; pass < 3; pass++) {
            int passRadius = pass == 2 ? Math.max(1, smallRadius / 2) : smallRadius;
            boxBlurHorizontal(pixels, temporary, smallWidth, smallHeight, passRadius);
            boxBlurVertical(temporary, pixels, smallWidth, smallHeight, passRadius);
        }

        Bitmap smallBlurred = Bitmap.createBitmap(smallWidth, smallHeight, Bitmap.Config.ARGB_8888);
        smallBlurred.setPixels(pixels, 0, smallWidth, 0, 0, smallWidth, smallHeight);

        Bitmap blurred = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(blurred);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(smallBlurred, null, new RectF(0f, 0f, width, height), paint);
        return blurred;
    }

    private static void boxBlurHorizontal(int[] source, int[] destination, int width, int height, int radius) {
        for (int y = 0; y < height; y++) {
            int row = y * width;
            long a = 0, r = 0, g = 0, b = 0;
            int count = 0;

            for (int x = -radius; x <= radius; x++) {
                if (x < 0 || x >= width) continue;
                int pixel = source[row + x];
                a += pixel >>> 24;
                r += (pixel >> 16) & 0xff;
                g += (pixel >> 8) & 0xff;
                b += pixel & 0xff;
                count++;
            }

            for (int x = 0; x < width; x++) {
                destination[row + x] = average(a, r, g, b, count);

                int removed = x - radius;
                if (removed >= 0 && removed < width) {
                    int pixel = source[row + removed];
                    a -= pixel >>> 24;
                    r -= (pixel >> 16) & 0xff;
                    g -= (pixel >> 8) & 0xff;
                    b -= pixel & 0xff;
                    count--;
                }
                int added = x + radius + 1;
                if (added < width) {
                    int pixel = source[row + added];
                    a += pixel >>> 24;
                    r += (pixel >> 16) & 0xff;
                    g += (pixel >> 8) & 0xff;
                    b += pixel & 0xff;
                    count++;
                }
            }
        }
    }

    private static void boxBlurVertical(int[] source, int[] destination, int width, int height, int radius) {
        for (int x = 0; x < width; x++) {
            long a = 0, r = 0, g = 0, b = 0;
            int count = 0;

            for (int y = -radius; y <= radius; y++) {
                if (y < 0 || y >= height) continue;
                int pixel = source[y * width + x];
                a += pixel >>> 24;
                r += (pixel >> 16) & 0xff;
                g += (pixel >> 8) & 0xff;
                b += pixel & 0xff;
                count++;
            }

            for (int y = 0; y < height; y++) {
                destination[y * width + x] = average(a, r, g, b, count);

                int removed = y - radius;
                if (removed >= 0 && removed < height) {
                    int pixel = source[removed * width + x];
                    a -= pixel >>> 24;
                    r -= (pixel >> 16) & 0xff;
                    g -= (pixel >> 8) & 0xff;
                    b -= pixel & 0xff;
                    count--;
                }
                int added = y + radius + 1;
                if (added < height) {
                    int pixel = source[added * width + x];
                    a += pixel >>> 24;
                    r += (pixel >> 16) & 0xff;
                    g += (pixel >> 8) & 0xff;
                    b += pixel & 0xff;
                    count++;
                }
            }
        }
    }

    private static int average(long a, long r, long g, long b, int count) {
        return ((int) (a / count) << 24) |
            ((int) (r / count) << 16) |
            ((int) (g / count) << 8) |
            (int) (b / count);
    }

}
