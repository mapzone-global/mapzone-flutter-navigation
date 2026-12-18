package vn.vietmap.factory;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.flutter.plugin.common.MethodChannel;
import vn.vietmap.vietmapsdk.maps.MapView;

/**
 * Captures what the map view currently shows as a JPEG of a requested size.
 *
 * <p>The latest map frame is copied straight into a reused bitmap of the target size, so the GPU
 * does the scaling and only target-size pixels reach the CPU:
 *
 * <ul>
 *   <li>{@link TextureView} (texture mode): {@link TextureView#getBitmap(Bitmap)}.
 *   <li>{@link SurfaceView} (default mode): {@link PixelCopy}, asynchronous.
 * </ul>
 *
 * Letterbox composition and JPEG encoding run on a background thread.
 *
 * <p>All public methods must be called on the main thread. Only one capture runs at a time.
 */
final class MapViewCapturer {
    static final int MAX_SIZE = 4096;
    /**
     * The frame callback fires when rendering ends, before the frame reaches the screen. A frame
     * rendered less than this long before a capture may not be in that capture yet.
     */
    private static final long SETTLE_MS = 100;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService encoder = Executors.newSingleThreadExecutor();
    private final Paint scalePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ByteArrayOutputStream jpegStream = new ByteArrayOutputStream(128 * 1024);
    private final MapView mapView;
    private final MapView.OnDidFinishRenderingFrameListener frameListener =
            fullyRendered -> lastFrameAt = SystemClock.uptimeMillis();

    /** When the map last finished rendering a frame. */
    private volatile long lastFrameAt = SystemClock.uptimeMillis();
    /** When the last successful capture read the view. */
    private long lastCaptureAt;
    private boolean busy = false;
    private boolean released = false;
    /** Arguments of the last successful capture, to detect an unchanged request. */
    private String lastArgs;
    /** Map content scaled to its size inside the output image. Reused between captures. */
    private Bitmap scaledBitmap;
    /** Output image when the scaled content does not fill it (contain/cover). Reused. */
    private Bitmap outputBitmap;

    MapViewCapturer(MapView mapView) {
        this.mapView = mapView;
        mapView.addOnDidFinishRenderingFrameListener(frameListener);
    }

    void capture(
            int width,
            int height,
            int quality,
            String fit,
            boolean skipIfUnchanged,
            MethodChannel.Result result) {
        if (released) {
            result.error("MAP_NOT_READY", "Map view is disposed", null);
            return;
        }
        if (busy) {
            result.error("CAPTURE_BUSY", "A capture is already running", null);
            return;
        }
        if (width < 1 || width > MAX_SIZE || height < 1 || height > MAX_SIZE
                || quality < 1 || quality > 100) {
            result.error("INVALID_ARGUMENT",
                    "Invalid capture arguments " + width + "x" + height + " quality " + quality, null);
            return;
        }

        String args = width + "x" + height + ":" + quality + ":" + fit;
        // Unchanged only if no frame was rendered since the previous capture, and that capture
        // was taken late enough to contain the last rendered frame.
        if (skipIfUnchanged && args.equals(lastArgs) && lastFrameAt + SETTLE_MS <= lastCaptureAt) {
            result.success(null);
            return;
        }

        View renderView = mapView.getRenderView();
        int sourceWidth = renderView.getWidth();
        int sourceHeight = renderView.getHeight();
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            result.error("CAPTURE_ERROR", "Map view is not laid out yet", null);
            return;
        }

        // Size of the map content inside the output image, and where it goes.
        int contentWidth = width;
        int contentHeight = height;
        if (!"fill".equals(fit)) {
            float scaleX = (float) width / sourceWidth;
            float scaleY = (float) height / sourceHeight;
            float scale = "cover".equals(fit) ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
            contentWidth = Math.max(1, Math.round(sourceWidth * scale));
            contentHeight = Math.max(1, Math.round(sourceHeight * scale));
        }
        final float left = (width - contentWidth) / 2f;
        final float top = (height - contentHeight) / 2f;
        final boolean needsCompose = contentWidth != width || contentHeight != height;
        final long captureAt = SystemClock.uptimeMillis();

        final Bitmap content;
        final Bitmap output;
        try {
            content = scaledBitmap = reuse(scaledBitmap, contentWidth, contentHeight);
            output = needsCompose ? (outputBitmap = reuse(outputBitmap, width, height)) : content;
        } catch (OutOfMemoryError error) {
            scaledBitmap = null;
            outputBitmap = null;
            result.error("CAPTURE_ERROR", "Not enough memory for a " + width + "x" + height + " capture", null);
            return;
        }
        final Frame frame = new Frame(content, output, needsCompose, left, top, quality, args, captureAt);

        if (renderView instanceof TextureView) {
            TextureView textureView = (TextureView) renderView;
            if (!textureView.isAvailable() || textureView.getBitmap(content) == null) {
                result.error("CAPTURE_ERROR", "Map surface is not available", null);
                return;
            }
            busy = true;
            encode(frame, result);
        } else if (renderView instanceof SurfaceView) {
            copySurface((SurfaceView) renderView, frame, result);
        } else {
            result.error("CAPTURE_ERROR", "Unsupported map render view", null);
        }
    }

    /** Stops listening to the map. A capture already running still completes. */
    void release() {
        if (released) {
            return;
        }
        released = true;
        mapView.removeOnDidFinishRenderingFrameListener(frameListener);
        encoder.shutdown();
        scaledBitmap = null;
        outputBitmap = null;
    }

    private void copySurface(SurfaceView surfaceView, Frame frame, MethodChannel.Result result) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            result.error("CAPTURE_ERROR", "Map capture requires Android 7.0 or texture mode", null);
            return;
        }
        Surface surface = surfaceView.getHolder().getSurface();
        if (surface == null || !surface.isValid()) {
            result.error("CAPTURE_ERROR", "Map surface is not available", null);
            return;
        }
        busy = true;
        try {
            // Scales the surface into the destination bitmap.
            PixelCopy.request(surfaceView, frame.content, copyResult -> {
                if (copyResult == PixelCopy.SUCCESS) {
                    encode(frame, result);
                } else {
                    busy = false;
                    result.error("CAPTURE_ERROR", "Map surface copy failed (" + copyResult + ")", null);
                }
            }, mainHandler);
        } catch (RuntimeException error) {
            busy = false;
            result.error("CAPTURE_ERROR", String.valueOf(error.getMessage()), null);
        }
    }

    /** Composes and encodes [frame] off the main thread. [busy] must already be set. */
    private void encode(Frame frame, MethodChannel.Result result) {
        try {
            encoder.execute(() -> {
                try {
                    if (frame.needsCompose) {
                        Canvas canvas = new Canvas(frame.output);
                        canvas.drawColor(Color.BLACK);
                        canvas.drawBitmap(frame.content, frame.left, frame.top, scalePaint);
                    }
                    jpegStream.reset();
                    frame.output.compress(Bitmap.CompressFormat.JPEG, frame.quality, jpegStream);
                    final byte[] bytes = jpegStream.toByteArray();
                    mainHandler.post(() -> {
                        busy = false;
                        lastArgs = frame.args;
                        lastCaptureAt = frame.captureAt;
                        result.success(bytes);
                    });
                } catch (Throwable error) {
                    mainHandler.post(() -> {
                        busy = false;
                        lastArgs = null;
                        result.error("CAPTURE_ERROR", String.valueOf(error.getMessage()), null);
                    });
                }
            });
        } catch (RuntimeException error) {
            // The encoder is shut down: the map was disposed while the copy was running.
            busy = false;
            result.error("MAP_NOT_READY", "Map view is disposed", null);
        }
    }

    private static Bitmap reuse(Bitmap bitmap, int width, int height) {
        if (bitmap != null && bitmap.getWidth() == width && bitmap.getHeight() == height) {
            return bitmap;
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    }

    /** One capture in flight: where the pixels go and how to encode them. */
    private static final class Frame {
        final Bitmap content;
        final Bitmap output;
        final boolean needsCompose;
        final float left;
        final float top;
        final int quality;
        final String args;
        final long captureAt;

        Frame(Bitmap content, Bitmap output, boolean needsCompose, float left, float top,
              int quality, String args, long captureAt) {
            this.content = content;
            this.output = output;
            this.needsCompose = needsCompose;
            this.left = left;
            this.top = top;
            this.quality = quality;
            this.args = args;
            this.captureAt = captureAt;
        }
    }
}
