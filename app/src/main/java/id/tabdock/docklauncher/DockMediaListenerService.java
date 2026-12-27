package id.tabdock.docklauncher;

import android.app.Notification;
import android.graphics.Bitmap;
import android.media.session.MediaSession;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.Locale;

/**
 * Enables MediaSessionManager.getActiveSessions() and reads KDE Connect
 * MPRIS media notifications (including title, artist/device, album art, actions).
 */
public class DockMediaListenerService extends NotificationListenerService {

    public static volatile DockMediaListenerService instance;

    public static class NotifMedia {
        public MediaSession.Token token;
        public String title;
        public String artist;
        public String device;
        public Bitmap art;
        public Notification.Action prevAction;
        public Notification.Action playPauseAction;
        public Notification.Action nextAction;
        public boolean isPlaying;
        public boolean isKdeConnect;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public static NotifMedia findKdeConnectNotification() {
        DockMediaListenerService svc = instance;
        if (svc == null) return null;
        try {
            StatusBarNotification[] sbns = svc.getActiveNotifications();
            if (sbns == null) return null;
            for (StatusBarNotification sbn : sbns) {
                if (!"org.kde.kdeconnect_tp".equals(sbn.getPackageName())) continue;
                Notification n = sbn.getNotification();
                if (n == null || n.extras == null) continue;
                Bundle ex = n.extras;
                MediaSession.Token tok = ex.getParcelable(Notification.EXTRA_MEDIA_SESSION);
                String tmpl = ex.getString(Notification.EXTRA_TEMPLATE, "");
                boolean isMedia = tok != null
                        || tmpl.contains("MediaStyle")
                        || Notification.CATEGORY_TRANSPORT.equals(n.category)
                        || (n.actions != null && n.actions.length >= 2);
                if (!isMedia) continue;

                NotifMedia m = new NotifMedia();
                m.token = tok;
                m.isKdeConnect = true;
                CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE);
                CharSequence txt = ex.getCharSequence(Notification.EXTRA_TEXT);
                CharSequence sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT);
                m.title = t != null ? t.toString() : "KDE Connect";
                m.artist = txt != null ? txt.toString() : "";
                m.device = sub != null ? sub.toString() : "KDE Connect";
                m.art = ex.getParcelable(Notification.EXTRA_LARGE_ICON);
                m.isPlaying = true;

                if (n.actions != null) {
                    if (n.actions.length >= 3) {
                        m.prevAction = n.actions[0];
                        m.playPauseAction = n.actions[1];
                        m.nextAction = n.actions[2];
                    } else if (n.actions.length == 2) {
                        m.playPauseAction = n.actions[0];
                        m.nextAction = n.actions[1];
                    } else if (n.actions.length == 1) {
                        m.playPauseAction = n.actions[0];
                    }
                    if (m.playPauseAction != null && m.playPauseAction.title != null) {
                        String actTitle = m.playPauseAction.title.toString().toLowerCase(Locale.ROOT);
                        if (actTitle.contains("putar") || actTitle.contains("play")) {
                            m.isPlaying = false;
                        } else if (actTitle.contains("jeda") || actTitle.contains("pause")) {
                            m.isPlaying = true;
                        }
                    }
                }
                return m;
            }
        } catch (Exception ignored) {}
        return null;
    }
}
