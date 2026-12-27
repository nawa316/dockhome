package id.tabdock.docklauncher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cross-fading gallery slider that preserves each image's optimal aspect ratio (FIT_CENTER)
 * and fades out + clears the previous view so different aspect ratios never overlap.
 */
public final class GallerySlider {

    public interface Listener {
        void onEmpty();
        void onPhotoShown(int index, int total);
    }

    private static final int FADE_MS = 650;
    private final Context context;
    private final ImageView viewA;
    private final ImageView viewB;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final List<Uri> photos = new ArrayList<>();

    private long intervalMs = 12000L;
    private int cursor = 0;
    private boolean showingA = false;
    private boolean running = false;
    private int generation = 0;
    private AnimatorSet fadeAnim;

    private final Runnable tick = this::showNext;

    public GallerySlider(Context context, ImageView viewA, ImageView viewB, Listener listener) {
        this.context = context;
        this.viewA = viewA;
        this.viewB = viewB;
        this.listener = listener;
        viewA.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewB.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewA.setAlpha(0f);
        viewB.setAlpha(0f);
    }

    public int size() {
        return photos.size();
    }

    public void setPhotos(List<Uri> list, long intervalMs) {
        photos.clear();
        if (list != null) photos.addAll(list);
        Collections.shuffle(photos, random);
        this.intervalMs = Math.max(3000L, intervalMs);
        cursor = 0;
    }

    public void start() {
        running = true;
        generation++;
        handler.removeCallbacks(tick);
        if (photos.isEmpty()) {
            viewA.setImageDrawable(null);
            viewB.setImageDrawable(null);
            listener.onEmpty();
            return;
        }
        showNext();
    }

    public void nextNow() {
        if (!photos.isEmpty()) {
            handler.removeCallbacks(tick);
            showNext();
        }
    }

    public void stop() {
        running = false;
        generation++;
        handler.removeCallbacks(tick);
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
    }

    public void release() {
        stop();
        io.shutdownNow();
    }

    private void showNext() {
        if (!running || photos.isEmpty()) return;
        final int gen = generation;
        final int idx = cursor % photos.size();
        final Uri uri = photos.get(idx);
        cursor++;

        final int reqW = Math.max(400, viewA.getWidth());
        final int reqH = Math.max(300, viewA.getHeight());

        try {
            io.execute(() -> {
                final Bitmap bmp = PhotoStore.decodeOptimal(context, uri, reqW, reqH);
                handler.post(() -> {
                    if (!running || gen != generation) {
                        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                        return;
                    }
                    if (bmp == null) {
                        handler.postDelayed(tick, 800L);
                    } else {
                        display(bmp);
                        listener.onPhotoShown(idx + 1, photos.size());
                        handler.postDelayed(tick, intervalMs);
                    }
                });
            });
        } catch (Exception ignored) {}
    }

    private void display(Bitmap bmp) {
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
        final ImageView incoming = showingA ? viewB : viewA;
        final ImageView outgoing = showingA ? viewA : viewB;

        incoming.setImageBitmap(bmp);
        incoming.setAlpha(0f);
        incoming.bringToFront();

        ObjectAnimator fadeIn = ObjectAnimator.ofFloat(incoming, "alpha", 0f, 1f);
        ObjectAnimator fadeOut = ObjectAnimator.ofFloat(outgoing, "alpha", outgoing.getAlpha(), 0f);

        fadeAnim = new AnimatorSet();
        fadeAnim.playTogether(fadeIn, fadeOut);
        fadeAnim.setDuration(FADE_MS);
        fadeAnim.setInterpolator(new DecelerateInterpolator());
        fadeAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                outgoing.setAlpha(0f);
                outgoing.setImageDrawable(null);
            }
        });
        fadeAnim.start();
        showingA = !showingA;
    }
}
