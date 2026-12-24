/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.DownloadRecord;
import io.github.gohoski.orca.db.OrcaDatabaseManager;
import io.github.gohoski.orca.download.DownloadService;
import io.github.gohoski.orca.util.ImageLoader;
import io.github.gohoski.orca.util.LocaleHelper;

/**
 * Downloads Manager screen for ORCA v1.1.1.
 * Displays downloads partitioned cleanly into In Progress, Waiting/Failed, and Completed
 * sections with Pause/Resume/Cancel/Retry, offline playback via VideoActivity, Share, and
 * storage-aware Delete confirmation.
 */
public class DownloadsActivity extends Activity {
    private View emptyLayout;
    private ScrollView scrollView;

    private TextView headerActive;
    private LinearLayout containerActive;
    private TextView headerWaiting;
    private LinearLayout containerWaiting;
    private TextView headerCompleted;
    private LinearLayout containerCompleted;

    private boolean receiverRegistered = false;
    private String appliedLanguage;

    private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshDownloadsList();
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appliedLanguage = ConfigManager.getInstance().getConfig().getLanguage();
        LocaleHelper.applyWindowLayoutDirection(this);

        if (!OrcaDatabaseManager.isInitialized()) {
            OrcaDatabaseManager.init(this);
        }

        setContentView(R.layout.activity_downloads);

        emptyLayout = findViewById(R.id.downloads_empty_layout);
        scrollView = (ScrollView) findViewById(R.id.downloads_scroll);

        headerActive = (TextView) findViewById(R.id.downloads_header_active);
        containerActive = (LinearLayout) findViewById(R.id.downloads_container_active);
        headerWaiting = (TextView) findViewById(R.id.downloads_header_waiting);
        containerWaiting = (LinearLayout) findViewById(R.id.downloads_container_waiting);
        headerCompleted = (TextView) findViewById(R.id.downloads_header_completed);
        containerCompleted = (LinearLayout) findViewById(R.id.downloads_container_completed);

        ImageButton backBtn = (ImageButton) findViewById(R.id.btn_downloads_back);
        if (backBtn != null) {
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }

        ImageButton refreshBtn = (ImageButton) findViewById(R.id.btn_downloads_refresh);
        if (refreshBtn != null) {
            refreshBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    refreshDownloadsList();
                }
            });
        }

        refreshDownloadsList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        String currentLang = ConfigManager.getInstance().getConfig().getLanguage();
        if (appliedLanguage != null && !appliedLanguage.equals(currentLang)) {
            recreate();
            return;
        }
        registerUpdateReceiver();
        refreshDownloadsList();
    }

    @Override
    protected void onPause() {
        unregisterUpdateReceiver();
        super.onPause();
    }

    private void registerUpdateReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(DownloadService.ACTION_DOWNLOAD_UPDATED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(updateReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void unregisterUpdateReceiver() {
        if (!receiverRegistered) return;
        try {
            unregisterReceiver(updateReceiver);
        } catch (Exception ignored) {}
        receiverRegistered = false;
    }

    private void refreshDownloadsList() {
        List<DownloadRecord> all = OrcaDatabaseManager.getInstance().getAllDownloads();
        List<DownloadRecord> active = new ArrayList<DownloadRecord>();
        List<DownloadRecord> waiting = new ArrayList<DownloadRecord>();
        List<DownloadRecord> completed = new ArrayList<DownloadRecord>();

        for (int i = 0; i < all.size(); i++) {
            DownloadRecord rec = all.get(i);
            if (rec == null) continue;
            if (rec.isInProgressSection()) {
                active.add(rec);
            } else if (rec.isFailedOrWaitingSection()) {
                waiting.add(rec);
            } else if (rec.isCompleted()) {
                completed.add(rec);
            }
        }

        if (active.isEmpty() && waiting.isEmpty() && completed.isEmpty()) {
            emptyLayout.setVisibility(View.VISIBLE);
            scrollView.setVisibility(View.GONE);
            return;
        }

        emptyLayout.setVisibility(View.GONE);
        scrollView.setVisibility(View.VISIBLE);

        bindSection(headerActive, containerActive, active);
        bindSection(headerWaiting, containerWaiting, waiting);
        bindSection(headerCompleted, containerCompleted, completed);
    }

    private void bindSection(TextView header, LinearLayout container, List<DownloadRecord> records) {
        container.removeAllViews();
        if (records.isEmpty()) {
            header.setVisibility(View.GONE);
            container.setVisibility(View.GONE);
            return;
        }
        header.setVisibility(View.VISIBLE);
        container.setVisibility(View.VISIBLE);

        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < records.size(); i++) {
            View row = createDownloadRow(inflater, container, records.get(i));
            container.addView(row);
        }
    }

    private View createDownloadRow(LayoutInflater inflater, LinearLayout parent, final DownloadRecord record) {
        View row = inflater.inflate(R.layout.item_download, parent, false);

        View mainArea = row.findViewById(R.id.download_card_main);
        ImageView thumbIv = (ImageView) row.findViewById(R.id.download_thumbnail);
        TextView titleTv = (TextView) row.findViewById(R.id.download_title);
        TextView metaTv = (TextView) row.findViewById(R.id.download_meta);
        TextView storageTv = (TextView) row.findViewById(R.id.download_storage_badge);
        ProgressBar progressBar = (ProgressBar) row.findViewById(R.id.download_progress);
        TextView errorTv = (TextView) row.findViewById(R.id.download_error);

        Button primaryBtn = (Button) row.findViewById(R.id.btn_download_primary);
        Button secondaryBtn = (Button) row.findViewById(R.id.btn_download_secondary);
        ImageButton shareBtn = (ImageButton) row.findViewById(R.id.btn_download_share);
        ImageButton deleteBtn = (ImageButton) row.findViewById(R.id.btn_download_delete);

        titleTv.setText(record.title.length() > 0 ? record.title : record.videoId);
        if (record.thumbnail != null && record.thumbnail.length() > 0) {
            ImageLoader.loadImage(record.thumbnail, thumbIv);
        } else {
            thumbIv.setImageBitmap(null);
        }

        metaTv.setText(buildMetaLine(record));
        storageTv.setText(getString(record.isSharedStorage()
                ? R.string.downloads_storage_shared
                : R.string.downloads_storage_internal));

        if (record.isInProgressSection()) {
            int pct = record.getProgressPercent();
            progressBar.setVisibility(View.VISIBLE);
            if (pct >= 0) {
                progressBar.setIndeterminate(false);
                progressBar.setProgress(pct);
            } else {
                progressBar.setIndeterminate(true);
            }
        } else {
            progressBar.setVisibility(View.GONE);
        }

        String errorText = mapErrorMessage(record.errorMessage);
        if (errorText.length() > 0 && !record.isCompleted()) {
            errorTv.setVisibility(View.VISIBLE);
            errorTv.setText(errorText);
        } else {
            errorTv.setVisibility(View.GONE);
        }

        if (record.canPause()) {
            primaryBtn.setVisibility(View.VISIBLE);
            primaryBtn.setText(R.string.downloads_action_pause);
            primaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DownloadService.pause(DownloadsActivity.this, record.downloadId);
                }
            });
            secondaryBtn.setVisibility(View.VISIBLE);
            secondaryBtn.setText(R.string.downloads_action_cancel);
            secondaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DownloadService.cancel(DownloadsActivity.this, record.downloadId);
                }
            });
        } else if (record.canResume()) {
            primaryBtn.setVisibility(View.VISIBLE);
            primaryBtn.setText(R.string.downloads_action_resume);
            primaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DownloadService.resume(DownloadsActivity.this, record.downloadId);
                }
            });
            secondaryBtn.setVisibility(View.VISIBLE);
            secondaryBtn.setText(R.string.downloads_action_cancel);
            secondaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DownloadService.cancel(DownloadsActivity.this, record.downloadId);
                }
            });
        } else if (record.canRetry()) {
            primaryBtn.setVisibility(View.VISIBLE);
            primaryBtn.setText(R.string.downloads_action_retry);
            primaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    DownloadService.retry(DownloadsActivity.this, record.downloadId);
                }
            });
            secondaryBtn.setVisibility(View.GONE);
        } else if (record.isCompleted()) {
            primaryBtn.setVisibility(View.VISIBLE);
            primaryBtn.setText(R.string.downloads_action_play);
            primaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openCompletedDownload(record);
                }
            });
            mainArea.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openCompletedDownload(record);
                }
            });
            secondaryBtn.setVisibility(View.GONE);
            shareBtn.setVisibility(View.VISIBLE);
            shareBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    shareCompletedDownload(record);
                }
            });
        }

        deleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete(record);
            }
        });

        return row;
    }

    private String buildMetaLine(DownloadRecord record) {
        StringBuilder sb = new StringBuilder();
        sb.append(getStateLabel(record.state));

        if (record.quality != null && record.quality.length() > 0) {
            sb.append(" · ").append(record.quality).append("p");
        }
        if (record.duration != null && record.duration.length() > 0) {
            sb.append(" · ").append(record.duration);
        }

        int pct = record.getProgressPercent();
        if (record.isInProgressSection() && pct >= 0) {
            sb.append(" · ").append(pct).append("%");
        }
        if (record.totalBytes > 0L) {
            sb.append(" · ")
                    .append(VideoStorage.formatSize(record.bytesDownloaded))
                    .append(" / ")
                    .append(VideoStorage.formatSize(record.totalBytes));
        } else if (record.bytesDownloaded > 0L) {
            sb.append(" · ").append(VideoStorage.formatSize(record.bytesDownloaded));
        }
        return sb.toString();
    }

    private String getStateLabel(String state) {
        if (DownloadRecord.STATE_DOWNLOADING.equals(state)) {
            return getString(R.string.downloads_state_downloading);
        } else if (DownloadRecord.STATE_QUEUED.equals(state)) {
            return getString(R.string.downloads_state_queued);
        } else if (DownloadRecord.STATE_PAUSED.equals(state)) {
            return getString(R.string.downloads_state_paused);
        } else if (DownloadRecord.STATE_COMPLETED.equals(state)) {
            return getString(R.string.downloads_state_completed);
        } else if (DownloadRecord.STATE_CANCELLED.equals(state)) {
            return getString(R.string.downloads_state_cancelled);
        }
        return getString(R.string.downloads_state_failed);
    }

    private String mapErrorMessage(String code) {
        if (code == null || code.trim().length() == 0) return "";
        String lower = code.trim().toLowerCase();
        if ("interrupted".equals(lower)) {
            return getString(R.string.downloads_error_interrupted);
        } else if ("no_space".equals(lower)) {
            return getString(R.string.downloads_error_no_space);
        } else if ("network".equals(lower)) {
            return getString(R.string.downloads_error_network);
        } else if ("expired".equals(lower)) {
            return getString(R.string.downloads_error_expired);
        } else if (lower.startsWith("server")) {
            return getString(R.string.downloads_error_server);
        }
        return code;
    }

    private Uri resolvePlayableUri(DownloadRecord record) {
        if (record == null) return null;
        if (record.mediaStoreUri != null && record.mediaStoreUri.length() > 0) {
            Uri uri = Uri.parse(record.mediaStoreUri);
            if (isContentUriReadable(uri)) {
                return uri;
            }
        }
        if (record.filePath != null && record.filePath.length() > 0) {
            File file = new File(record.filePath);
            if (file.exists() && file.isFile() && file.length() > 0L) {
                return VideoStorage.getVideoUri(this, file);
            }
        }
        return null;
    }

    private boolean isContentUriReadable(Uri uri) {
        if (uri == null) return false;
        ParcelFileDescriptor pfd = null;
        try {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
            return pfd != null;
        } catch (Exception e) {
            return false;
        } finally {
            if (pfd != null) {
                try { pfd.close(); } catch (IOException ignored) {}
            }
        }
    }

    private void openCompletedDownload(DownloadRecord record) {
        Uri playable = resolvePlayableUri(record);
        if (playable == null) {
            OrcaDatabaseManager.getInstance().updateDownloadState(
                    record.downloadId, DownloadRecord.STATE_FAILED, "expired");
            Toast.makeText(this, R.string.downloads_file_missing, Toast.LENGTH_LONG).show();
            refreshDownloadsList();
            return;
        }
        try {
            Intent intent = new Intent(this, VideoActivity.class);
            intent.putExtra(VideoActivity.EXTRA_LOCAL_URI, playable.toString());
            intent.putExtra(VideoActivity.EXTRA_LOCAL_TITLE, record.title);
            intent.putExtra("ID", record.videoId);
            if ("content".equalsIgnoreCase(playable.getScheme())) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, R.string.downloads_open_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareCompletedDownload(DownloadRecord record) {
        Uri uri = resolvePlayableUri(record);
        if (uri == null) {
            Toast.makeText(this, R.string.downloads_file_missing, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("video/mp4");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_SUBJECT, record.title);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.downloads_action_share)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.downloads_open_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete(final DownloadRecord record) {
        String title = record.title.length() > 0 ? record.title : record.videoId;
        String msg = getString(record.isSharedStorage()
                ? R.string.downloads_delete_shared_msg
                : R.string.downloads_delete_internal_msg, title);

        new AlertDialog.Builder(this)
                .setTitle(R.string.downloads_delete_title)
                .setMessage(msg)
                .setPositiveButton(R.string.downloads_action_delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        DownloadService.deleteDownloadAndFile(DownloadsActivity.this, record);
                        Toast.makeText(DownloadsActivity.this, R.string.downloads_deleted, Toast.LENGTH_SHORT).show();
                        refreshDownloadsList();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
