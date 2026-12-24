package io.github.gohoski.orca.api;

import java.io.IOException;
import java.util.List;

import io.github.gohoski.orca.data.PagedResult;
import io.github.gohoski.orca.data.VideoInfo;

/**
 * Created by Gleb on 14.06.2026.
 */

public interface ChannelApi {
    /**
     * Get channel videos with proper sorting
     * @param id Channel ID
     * @param sort 0 = Latest, 1 = Popular
     */
    List<VideoInfo> getChannelVideos(String id, int sort) throws IOException;

    /**
     * Fetches a single page of channel videos with an optional continuation token.
     * Backends without continuation support default to a single non-paginated page.
     */
    default PagedResult<VideoInfo> getChannelVideosPage(String id, int sort, String pageToken) throws IOException {
        if (pageToken != null && pageToken.length() > 0) {
            return PagedResult.empty();
        }
        List<VideoInfo> list = getChannelVideos(id, sort);
        return new PagedResult<VideoInfo>(list, "", false);
    }
}
