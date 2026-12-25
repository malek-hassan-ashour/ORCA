/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.download;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.gohoski.orca.DownloadsActivity;
import io.github.gohoski.orca.R;
import io.github.gohoski.orca.VideoStorage;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.VideoStream;
import io.github.gohoski.orca.data.DownloadRecord;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.http.HttpClient;

/**
 * Persistent foreground-service-backed background download engine for ORCA.
 * Supports HTTP Range resume, SQLite queue persistence, pause/resume/cancel/retry,
 * disk-space validation, file integrity checks, Scoped Storage MediaStore export on API 29+,
 * and live UI broadcasts.
 */
public class DownloadService extends Service {
    public static final String CHANNEL_ID = "orca_downloads";
    public static final int NOTIFICATION_ID_PROGRESS = 4201;
    public static final int NOTIFICATION_ID_DONE = 4202;

    public static final String ACTION_DOWNLOAD_UPDATED = "io.github.gohoski.orca.ACTION_DOWNLOAD_UPDATED";
    public static final String ACTION_ENQUEUE = "io.github.gohoski.orca.download.ENQUEUE";
    public static final String ACTION_PAUSE = "io.github.gohoski.orca.download.PAUSE";
    public static final String ACTION_RESUME = "io.github.gohoski.orca.download.RESUME";
    public static final String ACTION_RETRY = "io.github.gohoski.orca.download.RETRY";
    public static final String ACTION_CANCEL = "io.github.gohoski.orca.download.CANCEL";

    public static final String EXTRA_DOWNLOAD_ID = "extra_download_id";
    public static final String EXTRA_VIDEO_ID = "extra_video_id";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_THUMBNAIL = "extra_thumbnail";
    public static final String EXTRA_DURATION = "extra_duration";
    public static final String EXTRA_QUALITY = "extra_quality";
    public static final String EXTRA_SOURCE_URL = "extra_source_url";
    public static final String EXTRA_SOURCE_HOST = "extra_source_host";

    private static final long MIN_FREE_SPACE_MARGIN = 16L * 1024L * 1024L;
    private static final long UNKNOWN_MIN_FREE_BYTES = 64L * 1024L * 1024L;
    private static final long PROGRESS_UPDATE_INTERVAL_MS = 500L;

    private static final String SIGNAL_PAUSE = "pause";
    private static final String SIGNAL_CANCEL = "cancel";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<String, String> signals = new ConcurrentHashMap<String, String>();
    private volatile String activeDownloadId = null;
    private volatile boolean processingQueue = false;

    public static String enqueue(
            Context context,
            String videoId,
            String title,
            String thumbnail,
            String duration,
            String quality,
            String sourceUrl,
            String sourceHost) {
        if (context == null || videoId == null || videoId.trim().length() == 0) {
            return null;
        }
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        String safeQuality = (quality != null && quality.length() > 0) ? quality : "360";
        String safeTitle = (title != null && title.length() > 0) ? title : videoId;
        DownloadRecord record = new DownloadRecord(
                id,
                videoId.trim(),
                safeTitle,
                thumbnail != null ? thumbnail : "",
                duration != null ? duration : "",
                safeQuality,
                sourceHost != null ? sourceHost : "",
                sourceUrl != null ? sourceUrl : "",
                "",
                "",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? DownloadRecord.STORAGE_SHARED_MEDIASTORE
                        : DownloadRecord.STORAGE_INTERNAL_APP,
                DownloadRecord.STATE_QUEUED,
                0L,
                -1L,
                "",
                now,
                now);
        db.upsertDownload(record);
        notifyUiChanged(context, id);

        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_ENQUEUE);
        intent.putExtra(EXTRA_DOWNLOAD_ID, id);
        startCompat(context, intent);
        return id;
    }

    public static void pause(Context context, String downloadId) {
        if (context == null || downloadId == null) return;
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_PAUSE);
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        startCompat(context, intent);
    }

    public static void resume(Context context, String downloadId) {
        if (context == null || downloadId == null) return;
        OrcaDatabaseManager.getInstance().updateDownloadState(downloadId, DownloadRecord.STATE_QUEUED, "");
        notifyUiChanged(context, downloadId);
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_RESUME);
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        startCompat(context, intent);
    }

    public static void retry(Context context, String downloadId) {
        if (context == null || downloadId == null) return;
        OrcaDatabaseManager.getInstance().updateDownloadState(downloadId, DownloadRecord.STATE_QUEUED, "");
        notifyUiChanged(context, downloadId);
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_RETRY);
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        startCompat(context, intent);
    }

    public static void cancel(Context context, String downloadId) {
        if (context == null || downloadId == null) return;
        Intent intent = new Intent(context, DownloadService.class);
        intent.setAction(ACTION_CANCEL);
        intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        startCompat(context, intent);
    }

    /**
     * Deletes a single download record and ONLY its associated file / MediaStore URI / .part file.
     */
    public static boolean deleteDownloadAndFile(Context context, DownloadRecord record) {
        if (context == null || record == null) return false;
        boolean removed = true;
        try {
            if (record.mediaStoreUri != null && record.mediaStoreUri.length() > 0) {
                ContentResolver cr = context.getContentResolver();
                cr.delete(Uri.parse(record.mediaStoreUri), null, null);
            }
        } catch (Exception ignored) {
            removed = false;
        }
        try {
            if (record.filePath != null && record.filePath.length() > 0) {
                File f = new File(record.filePath);
                if (f.exists()) {
                    removed = f.delete() && removed;
                }
            }
        } catch (Exception ignored) {
            removed = false;
        }
        try {
            File part = getPartFile(context, record.downloadId);
            if (part.exists()) {
                part.delete();
            }
        } catch (Exception ignored) {}
        OrcaDatabaseManager.getInstance().deleteDownloadRecord(record.downloadId);
        notifyUiChanged(context, record.downloadId);
        return removed;
    }

    public static File getPartFile(Context context, String downloadId) {
        File dir = VideoStorage.getAppDownloadsDir(context);
        return new File(dir, safeFileToken(downloadId) + ".part");
    }

    public static void notifyUiChanged(Context context, String downloadId) {
        if (context == null) return;
        Intent intent = new Intent(ACTION_DOWNLOAD_UPDATED);
        intent.setPackage(context.getPackageName());
        if (downloadId != null) {
            intent.putExtra(EXTRA_DOWNLOAD_ID, downloadId);
        }
        context.sendBroadcast(intent);
    }

    private static void startCompat(Context context, Intent intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            try {
                context.startService(intent);
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!OrcaDatabaseManager.isInitialized()) {
            OrcaDatabaseManager.init(this);
        }
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        String id = intent != null ? intent.getStringExtra(EXTRA_DOWNLOAD_ID) : null;

        if (ACTION_PAUSE.equals(action) && id != null) {
            signals.put(id, SIGNAL_PAUSE);
            if (!id.equals(activeDownloadId)) {
                OrcaDatabaseManager.getInstance().updateDownloadState(id, DownloadRecord.STATE_PAUSED, "");
                notifyUiChanged(this, id);
            }
            if (!processingQueue) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (ACTION_CANCEL.equals(action) && id != null) {
            signals.put(id, SIGNAL_CANCEL);
            if (!id.equals(activeDownloadId)) {
                OrcaDatabaseManager.getInstance().updateDownloadState(id, DownloadRecord.STATE_CANCELLED, "");
                File part = getPartFile(this, id);
                if (part.exists()) part.delete();
                notifyUiChanged(this, id);
            }
            if (!processingQueue) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (id != null) {
            signals.remove(id);
        }

        startForegroundSafely(buildProgressNotification(getString(R.string.downloads_state_queued), -1, id));
        scheduleQueueProcessing();
        return START_NOT_STICKY;
    }

    private void scheduleQueueProcessing() {
        if (processingQueue) return;
        processingQueue = true;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    processNextQueuedLoop();
                } finally {
                    processingQueue = false;
                    activeDownloadId = null;
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
            }
        });
    }

    private void processNextQueuedLoop() {
        OrcaDatabaseManager db = OrcaDatabaseManager.getInstance();
        while (true) {
            DownloadRecord next = findNextQueued(db.getAllDownloads());
            if (next == null) break;
            activeDownloadId = next.downloadId;
            executeDownload(db, next);
            activeDownloadId = null;
            signals.remove(next.downloadId);
        }
    }

    private DownloadRecord findNextQueued(List<DownloadRecord> all) {
        DownloadRecord oldestQueued = null;
        for (int i = all.size() - 1; i >= 0; i--) {
            DownloadRecord rec = all.get(i);
            if (DownloadRecord.STATE_QUEUED.equals(rec.state)) {
                oldestQueued = rec;
                break;
            }
        }
        return oldestQueued;
    }

    private void executeDownload(OrcaDatabaseManager db, DownloadRecord record) {
        String id = record.downloadId;
        db.updateDownloadState(id, DownloadRecord.STATE_DOWNLOADING, "");
        notifyUiChanged(this, id);
        updateProgressNotification(record.title, record.getProgressPercent(), id);

        String urlToFetch = record.sourceUrl;
        String host = record.sourceHost;
        if (urlToFetch == null || urlToFetch.trim().length() == 0) {
            ResolvedStream resolved = resolveFreshStream(record.videoId, record.quality);
            if (resolved == null) {
                failDownload(db, id, "expired", record.title);
                return;
            }
            urlToFetch = resolved.url;
            host = resolved.host;
            db.updateDownloadSourceUrl(id, urlToFetch, host);
        }

        File partFile = getPartFile(this, id);
        boolean retriedFreshUrl = false;

        while (true) {
            long existingBytes = partFile.exists() ? partFile.length() : 0L;
            HttpURLConnection conn = null;
            InputStream in = null;
            FileOutputStream out = null;
            try {
                File dir = partFile.getParentFile();
                if (dir != null && !dir.exists()) {
                    dir.mkdirs();
                }
                if (dir != null && VideoStorage.getAvailableBytes(dir) < UNKNOWN_MIN_FREE_BYTES && existingBytes == 0L) {
                    failDownload(db, id, "no_space", record.title);
                    return;
                }

                conn = (HttpURLConnection) new URL(urlToFetch).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", HttpClient.USER_AGENT);
                if (existingBytes > 0L) {
                    conn.setRequestProperty("Range", "bytes=" + existingBytes + "-");
                }

                int code = conn.getResponseCode();
                if ((code == 403 || code == 404 || code == 410) && !retriedFreshUrl) {
                    retriedFreshUrl = true;
                    ResolvedStream fresh = resolveFreshStream(record.videoId, record.quality);
                    if (fresh != null) {
                        urlToFetch = fresh.url;
                        db.updateDownloadSourceUrl(id, fresh.url, fresh.host);
                        continue;
                    }
                    failDownload(db, id, "expired", record.title);
                    return;
                }
                if (code == 416) {
                    // Range not satisfiable; check if file is already complete or restart cleanly
                    if (partFile.exists() && partFile.length() > 0L) {
                        finalizeDownload(db, record, partFile);
                        return;
                    }
                    partFile.delete();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    failDownload(db, id, "server:" + code, record.title);
                    return;
                }

                boolean append = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L);
                long contentLen = conn.getContentLengthLong();
                long totalBytes;
                if (append) {
                    totalBytes = contentLen > 0L ? (existingBytes + contentLen) : record.totalBytes;
                } else {
                    existingBytes = 0L;
                    totalBytes = contentLen > 0L ? contentLen : -1L;
                }

                if (dir != null && totalBytes > 0L) {
                    long remaining = Math.max(0L, totalBytes - existingBytes);
                    if (VideoStorage.getAvailableBytes(dir) < remaining + MIN_FREE_SPACE_MARGIN) {
                        failDownload(db, id, "no_space", record.title);
                        return;
                    }
                }

                in = new BufferedInputStream(conn.getInputStream(), 32768);
                out = new FileOutputStream(partFile, append);
                byte[] buffer = new byte[32768];
                long downloaded = existingBytes;
                long lastNotify = 0L;
                int read;

                while ((read = in.read(buffer)) != -1) {
                    String signal = signals.get(id);
                    if (SIGNAL_PAUSE.equals(signal)) {
                        out.flush();
                        db.updateDownloadProgress(id, downloaded, totalBytes);
                        db.updateDownloadState(id, DownloadRecord.STATE_PAUSED, "");
                        notifyUiChanged(this, id);
                        return;
                    }
                    if (SIGNAL_CANCEL.equals(signal)) {
                        out.close();
                        out = null;
                        partFile.delete();
                        db.updateDownloadState(id, DownloadRecord.STATE_CANCELLED, "");
                        notifyUiChanged(this, id);
                        return;
                    }

                    out.write(buffer, 0, read);
                    downloaded += read;

                    long now = System.currentTimeMillis();
                    if (now - lastNotify >= PROGRESS_UPDATE_INTERVAL_MS) {
                        lastNotify = now;
                        db.updateDownloadProgress(id, downloaded, totalBytes);
                        int pct = totalBytes > 0L ? (int) Math.min(100L, (downloaded * 100L) / totalBytes) : -1;
                        updateProgressNotification(record.title, pct, id);
                        notifyUiChanged(this, id);
                    }
                }

                out.flush();
                out.close();
                out = null;

                // Integrity check before marking COMPLETED
                long finalLen = partFile.length();
                if (finalLen <= 0L) {
                    partFile.delete();
                    failDownload(db, id, "server:empty", record.title);
                    return;
                }
                if (totalBytes > 0L && finalLen < totalBytes) {
                    db.updateDownloadProgress(id, finalLen, totalBytes);
                    db.updateDownloadState(id, DownloadRecord.STATE_PAUSED, "interrupted");
                    notifyUiChanged(this, id);
                    return;
                }

                finalizeDownload(db, record, partFile);
                return;
            } catch (IOException e) {
                String msg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
                if (msg.contains("enospc") || msg.contains("no space")) {
                    failDownload(db, id, "no_space", record.title);
                } else {
                    long partial = partFile.exists() ? partFile.length() : 0L;
                    db.updateDownloadProgress(id, partial, record.totalBytes);
                    failDownload(db, id, "network", record.title);
                }
                return;
            } catch (Exception e) {
                failDownload(db, id, "server", record.title);
                return;
            } finally {
                if (out != null) {
                    try { out.close(); } catch (IOException ignored) {}
                }
                if (in != null) {
                    try { in.close(); } catch (IOException ignored) {}
                }
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
    }

    private void finalizeDownload(OrcaDatabaseManager db, DownloadRecord record, File partFile) throws IOException {
        String id = record.downloadId;
        String baseName = safeFileToken(record.title);
        if (baseName.length() > 48) {
            baseName = baseName.substring(0, 48);
        }
        String fileName = baseName + "_" + safeFileToken(record.videoId) + "_" + record.quality + "p.mp4";
        long finalBytes = partFile.length();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Uri sharedUri = VideoStorage.saveToMediaStoreDownloads(this, partFile, fileName);
                if (sharedUri != null) {
                    partFile.delete();
                    db.updateDownloadCompletion(
                            id, "", sharedUri.toString(), DownloadRecord.STORAGE_SHARED_MEDIASTORE, finalBytes);
                    notifyUiChanged(this, id);
                    showCompletionNotification(record.title, true);
                    return;
                }
            } catch (Exception ignored) {
                // Fall back to app-private downloads directory so user never loses downloaded bytes
            }
        }

        File target = new File(VideoStorage.getAppDownloadsDir(this), fileName);
        if (target.exists()) {
            target.delete();
        }
        if (!partFile.renameTo(target)) {
            target = partFile;
        }
        db.updateDownloadCompletion(
                id, target.getAbsolutePath(), "", DownloadRecord.STORAGE_INTERNAL_APP, target.length());
        notifyUiChanged(this, id);
        showCompletionNotification(record.title, true);
    }

    private void failDownload(OrcaDatabaseManager db, String id, String reasonCode, String title) {
        db.updateDownloadState(id, DownloadRecord.STATE_FAILED, reasonCode);
        notifyUiChanged(this, id);
        showCompletionNotification(title, false);
    }

    private ResolvedStream resolveFreshStream(String videoId, String quality) {
        try {
            VideoStream[] chosen = new VideoStream[1];
            String url = Manager.getInstance().getVideoUrl(videoId, quality, 30000, chosen);
            if (url == null || url.trim().length() == 0) return null;
            String host = chosen[0] != null ? chosen[0].getHost() : "";
            return new ResolvedStream(url, host);
        } catch (Exception e) {
            return null;
        }
    }

    private static class ResolvedStream {
        final String url;
        final String host;
        ResolvedStream(String url, String host) {
            this.url = url;
            this.host = host != null ? host : "";
        }
    }

    private static String safeFileToken(String input) {
        StringBuilder sb = new StringBuilder();
        if (input != null) {
            for (int i = 0; i < input.length(); i++) {
                char c = input.charAt(i);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                    sb.append(c);
                } else if (c == ' ') {
                    sb.append('_');
                }
            }
        }
        if (sb.length() == 0) sb.append("orca_video");
        return sb.toString();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.downloads_channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildProgressNotification(String title, int progressPct, String downloadId) {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 200, new Intent(this, DownloadsActivity.class), piFlags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setSmallIcon(R.drawable.ic_orca_download)
                .setContentTitle(title != null && title.length() > 0 ? title : getString(R.string.downloads_title))
                .setContentText(progressPct >= 0
                        ? getString(R.string.downloads_state_downloading) + " · " + progressPct + "%"
                        : getString(R.string.downloads_state_downloading))
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, Math.max(0, progressPct), progressPct < 0);

        if (downloadId != null && downloadId.length() > 0) {
            PendingIntent pausePi = PendingIntent.getService(
                    this, 201,
                    new Intent(this, DownloadService.class).setAction(ACTION_PAUSE).putExtra(EXTRA_DOWNLOAD_ID, downloadId),
                    piFlags);
            PendingIntent cancelPi = PendingIntent.getService(
                    this, 202,
                    new Intent(this, DownloadService.class).setAction(ACTION_CANCEL).putExtra(EXTRA_DOWNLOAD_ID, downloadId),
                    piFlags);
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_media_pause, getString(R.string.downloads_action_pause), pausePi).build());
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.downloads_action_cancel), cancelPi).build());
        }

        return builder.build();
    }

    private void showCompletionNotification(String title, boolean success) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 210, new Intent(this, DownloadsActivity.class), piFlags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setSmallIcon(R.drawable.ic_orca_download)
                .setContentTitle(title != null && title.length() > 0 ? title : getString(R.string.downloads_title))
                .setContentText(getString(success ? R.string.downloads_state_completed : R.string.downloads_state_failed))
                .setContentIntent(openPi)
                .setAutoCancel(true);

        nm.notify(NOTIFICATION_ID_DONE + Math.abs((title != null ? title.hashCode() : 0) % 100), builder.build());
    }

    private void startForegroundSafely(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID_PROGRESS, notification);
        }
    }

    private void updateProgressNotification(String title, int pct, String downloadId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID_PROGRESS, buildProgressNotification(title, pct, downloadId));
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
