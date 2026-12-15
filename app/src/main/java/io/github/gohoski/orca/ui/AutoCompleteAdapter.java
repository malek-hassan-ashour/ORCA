package io.github.gohoski.orca.ui;

import android.content.Context;
import android.os.Handler;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.gohoski.orca.R;
import io.github.gohoski.orca.Utils;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.api.Metadata;

public class AutoCompleteAdapter extends BaseAdapter implements Filterable {
    private Context context;
    private Metadata api;
    private Handler handler = new Handler();
    private List<String> suggestions = new ArrayList<String>();
    private boolean searchActive = false;
    private Runnable pendingRequest;
    private OnSuggestionsLoadedListener listener;

    private static final int DEBOUNCE_DELAY = 500;

    public interface OnSuggestionsLoadedListener {
        void onSuggestionsLoaded();
    }

    public void setOnSuggestionsLoadedListener(OnSuggestionsLoadedListener listener) {
        this.listener = listener;
    }

    public AutoCompleteAdapter(Context context) {
        this.context = context;
    }

    private Metadata resolveApi() {
        if (api == null) {
            try {
                api = Manager.getInstance().getMetadata();
            } catch (IllegalStateException ignored) {
                api = null;
            }
        }
        return api;
    }

    public void refreshInstances() {
        api = null;
    }

    public void setSearchActive(boolean active) {
        searchActive = active;
        if (active) {
            cancelPending();
            suggestions.clear();
            notifyDataSetChanged();
        }
    }

    public void requestSuggestions(final String query) {
        cancelPending();
        if (searchActive || query == null || query.trim().length() < 2) return;
        final String trimmedQuery = query.trim();
        pendingRequest = new Runnable() {
            @Override
            public void run() {
                if (searchActive) return;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Metadata metadataApi = resolveApi();
                            if (metadataApi == null) return;
                            final List<String> results = metadataApi.searchSuggestions(trimmedQuery);
                            if (results == null) return;
                            Log.d("AutoComplete", results.toString());
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!searchActive) {
                                        suggestions.clear();
                                        for (String r : results) {
                                            if (r != null) {
                                                suggestions.add(Utils.stripEmoji(r));
                                            }
                                        }
                                        notifyDataSetChanged();
                                        if (listener != null && !suggestions.isEmpty()) {
                                            listener.onSuggestionsLoaded();
                                        }
                                    }
                                }
                            });
                        } catch (Exception e) {
                            Log.e("AutoComplete", "Suggestions error", e);
                        }
                    }
                }).start();
            }
        };
        handler.postDelayed(pendingRequest, DEBOUNCE_DELAY);
    }

    private void cancelPending() {
        if (pendingRequest != null) {
            handler.removeCallbacks(pendingRequest);
            pendingRequest = null;
        }
    }

    @Override
    public int getCount() {
        return suggestions.size();
    }

    @Override
    public String getItem(int position) {
        return suggestions.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        TextView textView;
        if (convertView == null) {
            textView = (TextView) LayoutInflater.from(context).inflate(android.R.layout.simple_dropdown_item_1line, parent, false);
        } else {
            textView = (TextView) convertView;
        }
        textView.setTextColor(context.getResources().getColor(R.color.orca_text_primary));
        textView.setText(getItem(position));
        return textView;
    }

    @Override
    public Filter getFilter() {
        return new Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                FilterResults results = new FilterResults();
                results.values = suggestions;
                results.count = suggestions.size();
                return results;
            }

            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
            }
        };
    }
}