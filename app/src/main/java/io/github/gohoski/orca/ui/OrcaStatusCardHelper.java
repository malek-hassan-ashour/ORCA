/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.ui;

import android.content.Context;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import io.github.gohoski.orca.R;

/**
 * Configures reusable ORCA Status Cards (view_status_card.xml) for consistent
 * monochrome feedback states across screens.
 */
public final class OrcaStatusCardHelper {
    public enum State {
        NO_INTERNET,
        LOADING,
        ERROR,
        ADDED_TO_LIBRARY,
        DOWNLOAD_COMPLETED,
        EMPTY_LIBRARY
    }

    private OrcaStatusCardHelper() {
    }

    /**
     * Binds a standard status state onto an inflated {@code R.layout.view_status_card} view.
     */
    public static void bind(View cardView, State state, CharSequence customSubtitle, View.OnClickListener actionListener) {
        if (cardView == null || state == null) return;
        Context ctx = cardView.getContext();
        ImageView icon = (ImageView) cardView.findViewById(R.id.status_card_icon);
        ProgressBar progress = (ProgressBar) cardView.findViewById(R.id.status_card_progress);
        TextView title = (TextView) cardView.findViewById(R.id.status_card_title);
        TextView subtitle = (TextView) cardView.findViewById(R.id.status_card_subtitle);
        ImageButton action = (ImageButton) cardView.findViewById(R.id.status_card_action);

        if (progress != null) progress.setVisibility(View.GONE);
        if (icon != null) icon.setVisibility(View.VISIBLE);

        int iconRes = R.drawable.ic_orca_info;
        int iconTint = ctx.getColor(R.color.orca_text_secondary);
        int titleRes = R.string.status_error_title;
        int subRes = R.string.explore_error;
        int actionIconRes = R.drawable.ic_orca_refresh;
        int actionTint = ctx.getColor(R.color.orca_text_primary);
        boolean showAction = actionListener != null;

        switch (state) {
            case NO_INTERNET:
                iconRes = R.drawable.ic_orca_no_internet;
                titleRes = R.string.status_no_internet_title;
                subRes = R.string.status_no_internet_sub;
                actionIconRes = R.drawable.ic_orca_refresh;
                break;
            case LOADING:
                if (icon != null) icon.setVisibility(View.GONE);
                if (progress != null) progress.setVisibility(View.VISIBLE);
                titleRes = R.string.loading;
                subRes = R.string.loading_;
                showAction = false;
                break;
            case ERROR:
                iconRes = R.drawable.ic_orca_error;
                titleRes = R.string.status_error_title;
                subRes = R.string.explore_error;
                actionIconRes = R.drawable.ic_orca_refresh;
                break;
            case ADDED_TO_LIBRARY:
                iconRes = R.drawable.ic_orca_bookmark;
                iconTint = ctx.getColor(R.color.orca_text_primary);
                titleRes = R.string.status_added_library_title;
                subRes = R.string.status_added_library_sub;
                actionIconRes = R.drawable.ic_orca_success;
                showAction = true;
                break;
            case DOWNLOAD_COMPLETED:
                iconRes = R.drawable.ic_orca_download;
                iconTint = ctx.getColor(R.color.orca_text_primary);
                titleRes = R.string.status_download_done_title;
                subRes = R.string.status_download_done_sub;
                actionIconRes = R.drawable.ic_orca_success;
                showAction = true;
                break;
            case EMPTY_LIBRARY:
                iconRes = R.drawable.ic_orca_library;
                titleRes = R.string.status_empty_library_title;
                subRes = R.string.status_empty_library_sub;
                showAction = actionListener != null;
                actionIconRes = R.drawable.ic_orca_refresh;
                break;
        }

        if (icon != null) {
            icon.setImageResource(iconRes);
            icon.setColorFilter(iconTint);
        }
        if (title != null) title.setText(titleRes);
        if (subtitle != null) {
            subtitle.setText(customSubtitle != null ? customSubtitle : ctx.getString(subRes));
        }
        if (action != null) {
            action.setVisibility(showAction ? View.VISIBLE : View.GONE);
            action.setImageResource(actionIconRes);
            action.setColorFilter(actionTint);
            action.setOnClickListener(actionListener);
            action.setClickable(actionListener != null);
        }
        OrcaTypography.apply(cardView, ctx);
    }
}
