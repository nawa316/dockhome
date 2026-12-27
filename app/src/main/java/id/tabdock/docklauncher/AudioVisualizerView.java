package id.tabdock.docklauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.audiofx.Visualizer;
import android.view.View;

/**
 * Real-time FFT audio spectrum visualizer bound to global audio output mix (session 0).
 * Captures actual device audio via android.media.audiofx.Visualizer — never dummy data.
 */
public final class AudioVisualizerView extends View {

    private static final int BAR_COUNT = 18;
    private final float[] levels = new float[BAR_COUNT];
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private Visualizer visualizer;
    private boolean active = false;
    private int lastHeight = 0;

    public AudioVisualizerView(Context context) {
        super(context);
    }

    public boolean startCapture() {
        if (active && visualizer != null) return true;
        stopCapture();
        try {
            visualizer = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int captureSize = Math.min(1024, Math.max(range[0], Math.min(512, range[1])));
            visualizer.setCaptureSize(captureSize);
            visualizer.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] waveform, int samplingRate) {}

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int samplingRate) {
                    if (fft == null || fft.length < 4) return;
                    int bins = fft.length / 2;
                    for (int i = 0; i < BAR_COUNT; i++) {
                        // Logarithmic band mapping from bass to treble
                        double startFrac = Math.pow((double) i / BAR_COUNT, 1.7);
                        double endFrac = Math.pow((double) (i + 1) / BAR_COUNT, 1.7);
                        int startBin = Math.max(1, (int) (startFrac * (bins - 1)));
                        int endBin = Math.max(startBin + 1, Math.min(bins, (int) (endFrac * (bins - 1)) + 1));

                        double maxMag = 0;
                        for (int b = startBin; b < endBin; b++) {
                            int idx = b * 2;
                            if (idx + 1 >= fft.length) break;
                            double r = fft[idx];
                            double im = fft[idx + 1];
                            double mag = Math.hypot(r, im);
                            if (mag > maxMag) maxMag = mag;
                        }
                        // Convert magnitude to 0..1 dB-scaled height
                        float db = (float) (20.0 * Math.log10(maxMag + 1.0));
                        float norm = Math.max(0.05f, Math.min(1.0f, (db - 4f) / 36f));
                        // Smooth attack/decay
                        if (norm > levels[i]) {
                            levels[i] = levels[i] * 0.35f + norm * 0.65f;
                        } else {
                            levels[i] = levels[i] * 0.72f + norm * 0.28f;
                        }
                    }
                    postInvalidate();
                }
            }, Math.min(Visualizer.getMaxCaptureRate(), 20000), false, true);
            visualizer.setEnabled(true);
            active = true;
            return true;
        } catch (Exception e) {
            stopCapture();
            return false;
        }
    }

    public void stopCapture() {
        active = false;
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Exception ignored) {}
            try { visualizer.release(); } catch (Exception ignored) {}
            visualizer = null;
        }
        for (int i = 0; i < BAR_COUNT; i++) levels[i] = 0.05f;
        postInvalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopCapture();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (h != lastHeight) {
            lastHeight = h;
            barPaint.setShader(new LinearGradient(
                0, h, 0, 0,
                new int[]{Color.parseColor("#38BDF8"), Color.parseColor("#10B981"), Color.parseColor("#F59E0B")},
                new float[]{0f, 0.65f, 1f},
                Shader.TileMode.CLAMP
            ));
        }

        float gap = Math.max(2f, w * 0.015f);
        float barW = (w - gap * (BAR_COUNT - 1)) / BAR_COUNT;
        float radius = barW / 2f;

        for (int i = 0; i < BAR_COUNT; i++) {
            float barH = Math.max(barW, levels[i] * h);
            float left = i * (barW + gap);
            float top = h - barH;
            barRect.set(left, top, left + barW, h);
            canvas.drawRoundRect(barRect, radius, radius, barPaint);
        }
    }
}
