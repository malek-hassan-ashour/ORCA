package io.github.gohoski.orca;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.Locale;

import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.ui.OrcaStatusCardHelper;
import io.github.gohoski.orca.ui.OrcaTypography;
import io.github.gohoski.orca.ui.VideoAdapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies ORCA Design System tokens, reusable components, typography,
 * status cards, and screen layout inflation in LTR (English) and RTL (Arabic).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class OrcaDesignSystemTest {

    @Test
    public void coreColorTokens_matchDesignSystemSpec() {
        Context ctx = RuntimeEnvironment.getApplication();
        assertEquals(0xFF080808, ctx.getColor(R.color.orca_bg));
        assertEquals(0xFF151515, ctx.getColor(R.color.orca_surface));
        assertEquals(0xFF202020, ctx.getColor(R.color.orca_card));
        assertEquals(0xFF202020, ctx.getColor(R.color.orca_elevated));
        assertEquals(0xFF858585, ctx.getColor(R.color.orca_text_secondary));
        assertEquals(0xFFFFFFFF, ctx.getColor(R.color.orca_text_primary));
        assertEquals(0xFF292929, ctx.getColor(R.color.orca_divider));
        assertEquals(0xFF292929, ctx.getColor(R.color.orca_border));
    }

    @Test
    public void reusableComponents_inflateCleanly() {
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.setTheme(R.style.AppTheme);
        LayoutInflater inflater = LayoutInflater.from(ctx);

        int[] layouts = new int[] {
                R.layout.item_video,
                R.layout.item_video_compact,
                R.layout.item_video_noicon,
                R.layout.item_channel_card,
                R.layout.item_playlist_card,
                R.layout.item_channel_strip,
                R.layout.item_comment,
                R.layout.item_download,
                R.layout.view_status_card,
                R.layout.view_menu_item,
                R.layout.view_tag_pill,
                R.layout.instance_row
        };
        for (int layout : layouts) {
            View v = inflater.inflate(layout, null, false);
            assertNotNull("Failed to inflate layout resource " + layout, v);
        }
    }

    @Test
    public void mainScreenLayouts_inflateCleanly() {
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.setTheme(R.style.AppTheme);
        LayoutInflater inflater = LayoutInflater.from(ctx);

        int[] screenLayouts = new int[] {
                R.layout.activity_main,
                R.layout.activity_video,
                R.layout.activity_channel,
                R.layout.activity_explore,
                R.layout.activity_downloads,
                R.layout.activity_shorts,
                R.layout.activity_login,
                R.layout.activity_settings
        };
        for (int layout : screenLayouts) {
            View v = inflater.inflate(layout, null, false);
            assertNotNull("Failed to inflate screen layout " + layout, v);
        }
    }

    @Test
    public void statusCardHelper_bindsAllSixStates() {
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.setTheme(R.style.AppTheme);
        View card = LayoutInflater.from(ctx).inflate(R.layout.view_status_card, null, false);
        TextView title = (TextView) card.findViewById(R.id.status_card_title);
        ProgressBar progress = (ProgressBar) card.findViewById(R.id.status_card_progress);
        ImageButton action = (ImageButton) card.findViewById(R.id.status_card_action);

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.NO_INTERNET, null, new View.OnClickListener() {
            @Override public void onClick(View v) {}
        });
        assertEquals(ctx.getString(R.string.status_no_internet_title), title.getText().toString());
        assertEquals(View.GONE, progress.getVisibility());
        assertEquals(View.VISIBLE, action.getVisibility());

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.LOADING, null, null);
        assertEquals(View.VISIBLE, progress.getVisibility());
        assertEquals(View.GONE, action.getVisibility());

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.ERROR, "Timeout", new View.OnClickListener() {
            @Override public void onClick(View v) {}
        });
        assertEquals(ctx.getString(R.string.status_error_title), title.getText().toString());

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.ADDED_TO_LIBRARY, null, null);
        assertEquals(ctx.getString(R.string.status_added_library_title), title.getText().toString());
        assertEquals(View.VISIBLE, action.getVisibility());

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.DOWNLOAD_COMPLETED, null, null);
        assertEquals(ctx.getString(R.string.status_download_done_title), title.getText().toString());

        OrcaStatusCardHelper.bind(card, OrcaStatusCardHelper.State.EMPTY_LIBRARY, null, null);
        assertEquals(ctx.getString(R.string.status_empty_library_title), title.getText().toString());
        assertEquals(View.GONE, action.getVisibility());
    }

    @Test
    public void typography_appliesSafelyInEnglishAndArabic() {
        Context base = RuntimeEnvironment.getApplication();
        base.setTheme(R.style.AppTheme);

        Configuration enCfg = new Configuration(base.getResources().getConfiguration());
        enCfg.setLocale(Locale.ENGLISH);
        Context enCtx = base.createConfigurationContext(enCfg);
        View enView = LayoutInflater.from(enCtx).inflate(R.layout.item_video, null, false);
        OrcaTypography.apply(enView, enCtx);
        assertNotNull(OrcaTypography.getBaseTypeface(enCtx, false));

        Configuration arCfg = new Configuration(base.getResources().getConfiguration());
        arCfg.setLocale(new Locale("ar"));
        arCfg.setLayoutDirection(new Locale("ar"));
        Context arCtx = base.createConfigurationContext(arCfg);
        View arView = LayoutInflater.from(arCtx).inflate(R.layout.item_video, null, false);
        OrcaTypography.apply(arView, arCtx);
        assertNotNull(OrcaTypography.getBaseTypeface(arCtx, true));
    }

    @Test
    public void videoAdapter_bindsMoreButtonAndMetaLines() {
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        activity.setTheme(R.style.AppTheme);

        VideoInfo video = new VideoInfo(
                "abc123",
                "The Beauty of Our Planet",
                "",
                "Nature World",
                "",
                "chan1",
                "18:32",
                2400000L,
                new java.util.Date(System.currentTimeMillis() - 7L * 24L * 3600L * 1000L)
        );
        VideoAdapter adapter = new VideoAdapter(activity, R.layout.item_video, Collections.singletonList(video));
        View row = adapter.getView(0, null, null);

        assertNotNull(row.findViewById(R.id.video_more));
        assertTrue(row.findViewById(R.id.video_more).hasOnClickListeners());
        TextView title = (TextView) row.findViewById(R.id.video_title);
        assertEquals("The Beauty of Our Planet", title.getText().toString());
        TextView duration = (TextView) row.findViewById(R.id.duration);
        assertEquals(View.VISIBLE, duration.getVisibility());
        assertEquals("18:32", duration.getText().toString());
    }
}
