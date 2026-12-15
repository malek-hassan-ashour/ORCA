package io.github.gohoski.orca.util;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.IBinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import io.github.gohoski.orca.OrcaApp;

public final class SearchKeyboard {
    private SearchKeyboard() {
    }

    public static void bindSearchAction(TextView field, final View searchButton) {
        if (field == null || searchButton == null) return;
        if (OrcaApp.SDK >= 3) {
            Api3.bindSearchAction(field, searchButton);
        } else {
            field.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View view, int keyCode, KeyEvent event) {
                    if (keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) {
                        return false;
                    }
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        searchButton.performClick();
                    }
                    return true;
                }
            });
        }
    }

    public static void hideSoftInput(View field) {
        if (OrcaApp.SDK >= 3 && field != null) {
            Api3.hideSoftInput(field);
        }
    }

    @TargetApi(3)
    private static final class Api3 {
        static void bindSearchAction(TextView field, final View searchButton) {
            field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                public boolean onEditorAction(TextView view, int actionId, KeyEvent event) {
                    boolean isSearchImeAction = actionId == EditorInfo.IME_ACTION_SEARCH
                            || actionId == EditorInfo.IME_ACTION_GO
                            || actionId == EditorInfo.IME_ACTION_DONE
                            || actionId == EditorInfo.IME_ACTION_SEND
                            || (actionId == EditorInfo.IME_ACTION_UNSPECIFIED && event == null);
                    boolean isEnterKey = event != null
                            && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                            || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER);
                    if (isSearchImeAction) {
                        searchButton.performClick();
                        return true;
                    }
                    if (isEnterKey) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                            searchButton.performClick();
                        }
                        return true;
                    }
                    return false;
                }
            });
            field.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View view, int keyCode, KeyEvent event) {
                    if (keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) {
                        return false;
                    }
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        searchButton.performClick();
                    }
                    return true;
                }
            });
        }

        static void hideSoftInput(View field) {
            IBinder token = field.getWindowToken();
            if (token == null) return;

            InputMethodManager inputMethod = (InputMethodManager) field.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (inputMethod != null) {
                inputMethod.hideSoftInputFromWindow(token, 0);
            }
        }
    }
}
