/*
 * ORCA — Independent Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Includes storage logic adapted for Android 7–17 from notPipe (WTFPL v2).
 */
package io.github.gohoski.orca;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Manages cached and downloaded video storage for ORCA across Android 7–17.
 * Uses app-specific external/internal cache directories (zero storage permissions needed)
 * and serves all local files via VideoContentProvider content:// URIs to avoid FileUriExposedException.
 * Copyright © 2026 Malek Hassan Ashour. All Rights Reserved.
 */
public final class VideoStorage {
    private static final String CACHE_SUBDIR = "videos";

    /**
     * Minimum free space required before a video is downloaded.
     */
    static final long MIN_FREE_BYTES = 64L * 1024L * 1024L;

    private VideoStorage() {
    }

    /**
     * Returns true when external storage is mounted.
     */
    public static boolean isExternalAvailable() {
        try {
            return Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Returns the app-specific external cache directory for videos (Scoped Storage compliant).
     */
    public static File getExternalDir(Context context) {
        if (context != null) {
            File extCache = context.getExternalCacheDir();
            if (extCache != null) {
                return new File(extCache, CACHE_SUBDIR);
            }
        }
        return new File(Environment.getExternalStorageDirectory(), "ORCA/videos");
    }

    public static File getInternalDir(Context context) {
        return new File(context.getCacheDir(), CACHE_SUBDIR);
    }

    /**
     * Returns both cache directories in order of preference.
     */
    public static File[] getCacheDirs(Context context) {
        return new File[] { getExternalDir(context), getInternalDir(context) };
    }

    /**
     * Looks for an already cached copy of the video in either storage location.
     */
    public static File findExisting(Context context, String videoId) {
        String name = getFileName(videoId);
        File external = new File(getExternalDir(context), name);
        if (external.exists() && external.isFile()) return external;
        File internal = new File(getInternalDir(context), name);
        if (internal.exists() && internal.isFile()) return internal;
        return null;
    }

    /**
     * Returns an existing cached file or the path where the video should be saved.
     */
    public static File getVideoFile(Context context, String videoId) {
        File existing = findExisting(context, videoId);
        if (existing != null) return existing;
        return new File(getPreferredDir(context), getFileName(videoId));
    }

    /**
     * Returns the file served by {@link VideoContentProvider} from cache or app downloads directory.
     */
    public static File getInternalFile(Context context, String segment) {
        if (context == null || segment == null || segment.length() == 0) return null;
        if (segment.contains("..") || segment.contains("/") || segment.contains("\\")) return null;
        File downloadFile = new File(getAppDownloadsDir(context), segment);
        if (downloadFile.exists() && downloadFile.isFile()) return downloadFile;
        File downloadMp4 = new File(getAppDownloadsDir(context), segment + ".mp4");
        if (downloadMp4.exists() && downloadMp4.isFile()) return downloadMp4;
        File existing = findExisting(context, segment);
        if (existing != null) return existing;
        return new File(getInternalDir(context), getFileName(segment));
    }

    /**
     * Returns the preferred videos cache directory.
     */
    public static File getVideosDir(Context context) {
        return getPreferredDir(context);
    }

    /**
     * Builds a safe content:// URI via {@link VideoContentProvider} for a cached or downloaded file.
     */
    public static Uri getVideoUri(Context context, File file) {
        if (file == null) return null;
        String name = file.getName();
        return Uri.parse("content://" + VideoContentProvider.AUTHORITY + "/" + Uri.encode(name));
    }

    /**
     * Formats a file size in bytes into a human-readable string (e.g., 12.4 MB).
     */
    public static String formatSize(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    /**
     * Chooses a destination file, preferring app-specific external cache and falling back
     * to internal cache when external storage is unavailable or full.
     */
    public static File getDownloadFile(Context context, String videoId) {
        File existing = findExisting(context, videoId);
        if (existing != null) return existing;

        File[] dirs = getCacheDirs(context);
        for (int i = 0; i < dirs.length; i++) {
            if (!ensureDir(dirs[i])) continue;
            if (getAvailableBytes(dirs[i]) >= MIN_FREE_BYTES) {
                return new File(dirs[i], getFileName(videoId));
            }
        }
        return null;
    }

    /**
     * Returns true when at least one cache directory can be written to.
     */
    public static boolean hasWritableStorage(Context context) {
        File[] dirs = getCacheDirs(context);
        for (int i = 0; i < dirs.length; i++) {
            if (ensureDir(dirs[i])) return true;
        }
        return false;
    }

    /**
     * Returns true for local file or content URIs.
     */
    public static boolean isLocal(String path) {
        if (path == null) return false;
        return path.startsWith("file://") || path.startsWith("content://");
    }

    /**
     * Returns true when the path or URI points to a cached video file.
     */
    public static boolean isCachedVideoPath(Context context, String path) {
        if (isLocal(path)) return true;
        if (path == null) return false;
        String external = getExternalDir(context).getAbsolutePath();
        String internal = getInternalDir(context).getAbsolutePath();
        return path.startsWith(external) || path.startsWith(internal);
    }

    /**
     * Converts a cached file path into a content:// URI served through
     * {@link VideoContentProvider} so Android 7+ external players never encounter
     * FileUriExposedException.
     */
    public static String toPlayableUri(Context context, String path) {
        if (path == null) return null;
        if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("content://")) {
            return path;
        }
        String filePath = path;
        if (path.startsWith("file://")) {
            filePath = Uri.parse(path).getPath();
            if (filePath == null) return path;
        }
        if (context != null) {
            String external = getExternalDir(context).getAbsolutePath();
            String internal = getInternalDir(context).getAbsolutePath();
            if (filePath.startsWith(internal) || filePath.startsWith(external)) {
                return getContentUri(filePath);
            }
        }
        if (filePath.startsWith("/")) {
            return getContentUri(filePath);
        }
        return path;
    }

    /**
     * Publishes a downloaded MP4 file into the system Downloads/ORCA collection
     * using MediaStore on Android 10+ (API 29+), requiring zero storage permissions.
     *
     * @param context application or activity context
     * @param sourceFile temporary downloaded file
     * @param displayName final filename (e.g. "MyVideo_720p.mp4")
     * @return MediaStore content Uri if saved on API 29+, or null on older versions
     */
    public static Uri saveToMediaStoreDownloads(Context context, File sourceFile, String displayName) throws IOException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null;
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ORCA");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (itemUri == null) {
            throw new IOException("Failed to create MediaStore download entry");
        }

        FileInputStream fis = null;
        OutputStream out = null;
        boolean copied = false;
        try {
            fis = new FileInputStream(sourceFile);
            out = resolver.openOutputStream(itemUri);
            if (out == null) {
                throw new IOException("Failed to open MediaStore output stream");
            }
            byte[] buffer = new byte[65536];
            int len;
            while ((len = fis.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            out.flush();
            copied = true;
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (IOException ignored) {}
            }
            if (out != null) {
                try { out.close(); } catch (IOException ignored) {}
            }
            if (copied) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(itemUri, done, null, null);
            } else {
                resolver.delete(itemUri, null, null);
            }
        }
        return itemUri;
    }

    /**
     * Returns the app-specific Downloads folder safe on Android 7–16 without runtime permissions.
     */
    public static File getAppDownloadsDir(Context context) {
        if (context != null) {
            File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir != null) {
                ensureDir(dir);
                return dir;
            }
        }
        File internal = new File(context.getFilesDir(), "downloads");
        ensureDir(internal);
        return internal;
    }

    /**
     * Returns the total size of all cached videos in bytes.
     */
    public static long getUsedBytes(Context context) {
        File[] dirs = getCacheDirs(context);
        long total = 0;
        for (int i = 0; i < dirs.length; i++) {
            total += getDirectorySize(dirs[i]);
        }
        return total;
    }

    /**
     * Deletes cached videos older than maxAgeMillis.
     */
    public static long clearOlderThan(Context context, long maxAgeMillis) {
        long now = System.currentTimeMillis();
        long freed = 0;
        File[] dirs = getCacheDirs(context);
        for (int i = 0; i < dirs.length; i++) {
            File[] files = dirs[i].listFiles();
            if (files == null) continue;
            for (int j = 0; j < files.length; j++) {
                if (!files[j].isFile()) continue;
                long modified = files[j].lastModified();
                if (modified > 0 && now - modified < maxAgeMillis) continue;
                long length = files[j].length();
                if (files[j].delete()) freed += length;
            }
        }
        return freed;
    }

    /**
     * Deletes all cached videos from both storage locations.
     */
    public static long clearAll(Context context) {
        File[] dirs = getCacheDirs(context);
        long freed = 0;
        for (int i = 0; i < dirs.length; i++) {
            File[] files = dirs[i].listFiles();
            if (files == null) continue;
            for (int j = 0; j < files.length; j++) {
                if (!files[j].isFile()) continue;
                long length = files[j].length();
                if (files[j].delete()) freed += length;
            }
            dirs[i].delete();
        }
        return freed;
    }

    private static File getPreferredDir(Context context) {
        if (isExternalAvailable()) {
            File external = getExternalDir(context);
            if (ensureDir(external)) return external;
        }
        File internal = getInternalDir(context);
        ensureDir(internal);
        return internal;
    }

    private static boolean ensureDir(File dir) {
        try {
            if (!dir.exists()) {
                if (!dir.mkdirs() && !dir.exists()) return false;
            }
            return dir.isDirectory() && dir.canWrite();
        } catch (Exception e) {
            return false;
        }
    }

    public static long getAvailableBytes(File dir) {
        try {
            StatFs stat = new StatFs(dir.getPath());
            return stat.getAvailableBytes();
        } catch (Exception e) {
            return 0;
        }
    }

    private static long getDirectorySize(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long total = 0;
        for (int i = 0; i < files.length; i++) {
            if (files[i].isFile()) total += files[i].length();
        }
        return total;
    }

    private static String getContentUri(String path) {
        String name = new File(path).getName();
        if (name.endsWith(".mp4")) {
            name = name.substring(0, name.length() - 4);
        }
        return "content://" + VideoContentProvider.AUTHORITY + "/" + Uri.encode(name);
    }

    public static String getFileName(String videoId) {
        StringBuilder sb = new StringBuilder();
        if (videoId != null) {
            for (int i = 0; i < videoId.length(); i++) {
                char c = videoId.charAt(i);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                        (c >= '0' && c <= '9') || c == '-' || c == '_') {
                    sb.append(c);
                } else {
                    sb.append('_');
                }
            }
        }
        if (sb.length() == 0) sb.append("video");
        return sb.toString() + ".mp4";
    }
}
