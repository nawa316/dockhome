package id.tabdock.docklauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.audiofx.Visualizer;
import android.view.View;

/**
 * Real-time FFT 9-band audio spectrum visualizer matching iPod Launcher's Equalizer style:
 * 9 logarithmic bands, symmetric sky-blue/indigo/purple/pink palette, rounded capsule bars,
 * fast attack / smooth decay, and floating white peak-hold caps.
 */
public final class AudioVisualizerView extends View {

    public static final int BAND_COUNT = 9;

    private static final int[] EQ_COLORS = new int[]{
            0xFF38BDF8, 0xFF60A5FA, 0xFF818CF8,
            0xFFA78BFA, 0xFFF472B6, 0xFFA78BFA,
            0xFF818CF8, 0xFF60A5FA, 0xFF38BDF8
    };

    private final float[] rawBands = new float[BAND_COUNT];
    private final float[] smoothBands = new float[BAND_COUNT];
    private final float[] peakCaps = new float[BAND_COUNT];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private Visualizer visualizer;
    private volatile boolean active = false;

    public AudioVisualizerView(Context context) {
        super(context);
    }

    public synchronized boolean startCapture() {
        if (active && visualizer != null) return true;
        stopCapture();
        try {
            Visualizer v = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int captureSize = Math.min(256, Math.max(range[0], 128));
            if (captureSize > range[1]) captureSize = range[1];
            v.setCaptureSize(captureSize);

            int rate = Visualizer.getMaxCaptureRate() / 2;
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer visualizer, byte[] waveform, int samplingRate) {}

                @Override
                public void onFftDataCapture(Visualizer visualizer, byte[] fft, int samplingRate) {
                    processFft(fft);
                }
            }, rate, false, true);

            v.setEnabled(true);
            visualizer = v;
            active = true;
            postInvalidateOnAnimation();
            return true;
        } catch (Throwable e) {
            stopCapture();
            return false;
        }
    }

    public synchronized void stopCapture() {
        active = false;
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Throwable ignored) {}
            try { visualizer.release(); } catch (Throwable ignored) {}
            visualizer = null;
        }
        synchronized (rawBands) {
            for (int i = 0; i < BAND_COUNT; i++) {
                rawBands[i] = 0f;
                smoothBands[i] = 0.06f;
                peakCaps[i] = 0f;
            }
        }
        postInvalidate();
    }

    private void processFft(byte[] fft) {
        if (fft == null || fft.length < 16) return;
        int nBins = fft.length / 2;
        int[] edges = new int[]{
                1, 2, 3, 5, 8, 13, 21, 33, 48, Math.max(49, nBins - 1)
        };

        float[] next = new float[BAND_COUNT];
        for (int b = 0; b < BAND_COUNT; b++) {
            int start = Math.min(edges[b], nBins - 1);
            int end = Math.min(Math.max(edges[b + 1], start + 1), nBins);
            float peak = 0f;
            for (int k = start; k < end; k++) {
                int idx = k * 2;
                if (idx + 1 >= fft.length) break;
                float re = fft[idx];
                float im = fft[idx + 1];
                float mag = (float) Math.hypot(re, im);
                if (mag > peak) peak = mag;
            }
            float boost = 1.0f + (b * 0.12f);
            float norm = (float) (Math.log1p(peak * boost) / Math.log1p(115.0));
            if (norm < 0f) norm = 0f;
            if (norm > 1f) norm = 1f;
            next[b] = norm;
        }

        synchronized (rawBands) {
            System.arraycopy(next, 0, rawBands, 0, BAND_COUNT);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopCapture();
        super.onDetachedFromWindow();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float gap = dp(5);
        float bw = (w - gap * (BAND_COUNT - 1)) / BAND_COUNT;
        float baseY = h - dp(1);
        float usableH = Math.max(dp(8), h - dp(7));

        float[] snap = new float[BAND_COUNT];
        synchronized (rawBands) {
            System.arraycopy(rawBands, 0, snap, 0, BAND_COUNT);
        }

        for (int i = 0; i < BAND_COUNT; i++) {
            float target = active ? Math.max(0.06f, snap[i]) : 0.06f;

            // Fast attack on beats, smooth natural decay
            float cur = smoothBands[i];
            if (target > cur) {
                cur = cur + (target - cur) * 0.58f;
            } else {
                cur = cur + (target - cur) * 0.22f;
            }
            smoothBands[i] = cur;

            // Peak-hold cap falls gently above each bar
            if (cur >= peakCaps[i]) {
                peakCaps[i] = cur;
            } else {
                peakCaps[i] = Math.max(cur, peakCaps[i] - 0.025f);
            }

            float bh = Math.max(dp(4), usableH * cur);
            float left = i * (bw + gap);
            paint.setColor(EQ_COLORS[i % EQ_COLORS.length]);
            paint.setAlpha(240);
            tmpRect.set(left, baseY - bh, left + bw, baseY);
            c.drawRoundRect(tmpRect, bw / 2f, bw / 2f, paint);

            // Floating white peak cap
            if (peakCaps[i] > 0.12f) {
                float capY = Math.max(0f, baseY - usableH * peakCaps[i] - dp(4));
                paint.setColor(Color.WHITE);
                paint.setAlpha(210);
                tmpRect.set(left, capY, left + bw, capY + dp(2.5f));
                c.drawRoundRect(tmpRect, dp(1.2f), dp(1.2f), paint);
            }
        }
        paint.setAlpha(255);

        if (active) {
            postInvalidateDelayed(33);
        }
    }
}
