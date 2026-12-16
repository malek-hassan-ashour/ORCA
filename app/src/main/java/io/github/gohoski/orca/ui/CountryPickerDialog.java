/*
 * ORCA — Android Video Client (based on notPipe)
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.gohoski.orca.R;
import io.github.gohoski.orca.util.CountryUtils;

/**
 * Searchable ISO 3166-1 Alpha-2 country picker dialog styled for ORCA Monochrome UI.
 */
public final class CountryPickerDialog {

    public interface OnCountrySelectedListener {
        void onCountrySelected(CountryUtils.CountryItem item);
    }

    private CountryPickerDialog() {}

    public static void show(
            final Context context,
            final String activeIsoCode,
            final OnCountrySelectedListener listener) {
        if (context == null || listener == null) return;

        final List<CountryUtils.CountryItem> allCountries = CountryUtils.getAllCountriesSorted();
        final List<CountryUtils.CountryItem> filtered = new ArrayList<CountryUtils.CountryItem>(allCountries);

        int pad = dp(context, 16);
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, dp(context, 10), pad, pad);

        EditText searchInput = new EditText(context);
        searchInput.setHint(R.string.country_search_hint);
        searchInput.setSingleLine(true);
        searchInput.setBackgroundResource(R.drawable.bg_search_bar);
        searchInput.setTextColor(context.getResources().getColor(R.color.orca_text_primary));
        searchInput.setHintTextColor(context.getResources().getColor(R.color.orca_text_muted));
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        searchInput.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 46));
        searchLp.bottomMargin = dp(context, 10);
        searchInput.setLayoutParams(searchLp);
        container.addView(searchInput);

        ListView listView = new ListView(context);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(
                context.getResources().getColor(R.color.orca_divider)));
        listView.setDividerHeight(1);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 340));
        listView.setLayoutParams(listLp);
        container.addView(listView);

        final ArrayAdapter<CountryUtils.CountryItem> adapter = new ArrayAdapter<CountryUtils.CountryItem>(
                context, android.R.layout.simple_list_item_1, filtered) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv;
                if (convertView instanceof TextView) {
                    tv = (TextView) convertView;
                } else {
                    tv = new TextView(context);
                    tv.setMinHeight(dp(context, 48));
                    tv.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    tv.setPadding(dp(context, 8), dp(context, 10), dp(context, 8), dp(context, 10));
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                }
                CountryUtils.CountryItem item = getItem(position);
                if (item != null) {
                    tv.setText(item.localizedName + " (" + item.code + ")");
                    boolean selected = activeIsoCode != null && activeIsoCode.equalsIgnoreCase(item.code);
                    tv.setTextColor(context.getResources().getColor(
                            selected ? R.color.orca_text_primary : R.color.orca_text_secondary));
                    tv.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                }
                return tv;
            }
        };
        listView.setAdapter(adapter);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.country_picker_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void afterTextChanged(Editable s) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s != null ? s.toString().trim().toLowerCase(Locale.US) : "";
                filtered.clear();
                for (int i = 0; i < allCountries.size(); i++) {
                    CountryUtils.CountryItem item = allCountries.get(i);
                    if (q.length() == 0
                            || item.code.toLowerCase(Locale.US).contains(q)
                            || item.localizedName.toLowerCase(Locale.getDefault()).contains(q)
                            || item.englishName.toLowerCase(Locale.US).contains(q)) {
                        filtered.add(item);
                    }
                }
                adapter.notifyDataSetChanged();
            }
        });

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                CountryUtils.CountryItem selected = adapter.getItem(position);
                if (selected != null) {
                    listener.onCountrySelected(selected);
                }
                dialog.dismiss();
            }
        });

        dialog.show();
    }

    private static int dp(Context context, int dp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp,
                context.getResources().getDisplayMetrics());
    }
}
