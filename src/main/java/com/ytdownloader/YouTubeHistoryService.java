package com.ytdownloader;

import com.google.api.services.youtube.YouTube;
import com.google.api.services.youtube.model.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Fetches YouTube history/likes/playlists using the official YouTube Data API v3 SDK.
 */
public class YouTubeHistoryService {

    private final GoogleAuthService authService;

    public YouTubeHistoryService(GoogleAuthService authService) {
        this.authService = authService;
    }

    /**
     * Represents a playlist with id and title.
     */
    public static class PlaylistInfo {
        public final String id;
        public final String title;
        public final long videoCount;
        public PlaylistInfo(String id, String title, long videoCount) {
            this.id = id; this.title = title; this.videoCount = videoCount;
        }
        @Override public String toString() {
            return title + " (" + videoCount + " videos)";
        }
    }

    /**
     * Gets all user playlists including special ones (Likes, Watch Later).
     */
    public List<PlaylistInfo> getUserPlaylists() throws Exception {
        YouTube youtube = authService.getYouTubeService();
        List<PlaylistInfo> playlists = new ArrayList<>();

        // Add special playlists first
        ChannelListResponse channelResp = youtube.channels()
                .list(List.of("contentDetails"))
                .setMine(true)
                .execute();

        if (channelResp.getItems() != null && !channelResp.getItems().isEmpty()) {
            ChannelContentDetails.RelatedPlaylists rp =
                    channelResp.getItems().get(0).getContentDetails().getRelatedPlaylists();
            if (rp.getLikes() != null) {
                playlists.add(new PlaylistInfo(rp.getLikes(), "⭐ Videos que me gustan", -1));
            }
        }

        // Get user-created playlists
        String pageToken = null;
        do {
            YouTube.Playlists.List request = youtube.playlists()
                    .list(List.of("snippet", "contentDetails"))
                    .setMine(true)
                    .setMaxResults(50L);
            if (pageToken != null) request.setPageToken(pageToken);

            PlaylistListResponse response = request.execute();
            if (response.getItems() != null) {
                for (Playlist pl : response.getItems()) {
                    playlists.add(new PlaylistInfo(
                            pl.getId(),
                            pl.getSnippet().getTitle(),
                            pl.getContentDetails().getItemCount()
                    ));
                }
            }
            pageToken = response.getNextPageToken();
        } while (pageToken != null);

        return playlists;
    }

    /**
     * Gets the user's liked videos playlist ID.
     */
    public String getLikedPlaylistId() throws Exception {
        YouTube youtube = authService.getYouTubeService();
        ChannelListResponse response = youtube.channels()
                .list(List.of("contentDetails"))
                .setMine(true)
                .execute();

        if (response.getItems() != null && !response.getItems().isEmpty()) {
            return response.getItems().get(0)
                    .getContentDetails().getRelatedPlaylists().getLikes();
        }
        return "LL";
    }

    /**
     * Fetches videos from a playlist.
     * Returns list of [videoUrl, title].
     */
    public List<String[]> getPlaylistVideos(String playlistId, int maxResults) throws Exception {
        YouTube youtube = authService.getYouTubeService();
        List<String[]> videos = new ArrayList<>();
        String pageToken = null;
        int fetched = 0;

        while (fetched < maxResults) {
            int perPage = Math.min(50, maxResults - fetched);

            YouTube.PlaylistItems.List request = youtube.playlistItems()
                    .list(List.of("snippet"))
                    .setPlaylistId(playlistId)
                    .setMaxResults((long) perPage);

            if (pageToken != null) request.setPageToken(pageToken);

            PlaylistItemListResponse response = request.execute();

            if (response.getItems() != null) {
                for (PlaylistItem item : response.getItems()) {
                    PlaylistItemSnippet snippet = item.getSnippet();
                    String videoId = snippet.getResourceId().getVideoId();
                    String title = snippet.getTitle();
                    if (!"Deleted video".equals(title) && !"Private video".equals(title)) {
                        videos.add(new String[]{
                                "https://www.youtube.com/watch?v=" + videoId,
                                title
                        });
                    }
                    fetched++;
                    if (fetched >= maxResults) break;
                }
            }

            pageToken = response.getNextPageToken();
            if (pageToken == null) break;
        }

        return videos;
    }

    /**
     * Gets recent activity (uploads, likes, etc.)
     */
    public List<String[]> getRecentActivity(int maxResults) throws Exception {
        YouTube youtube = authService.getYouTubeService();
        List<String[]> videos = new ArrayList<>();

        ActivityListResponse response = youtube.activities()
                .list(List.of("snippet", "contentDetails"))
                .setMine(true)
                .setMaxResults((long) Math.min(50, maxResults))
                .execute();

        if (response.getItems() != null) {
            for (Activity activity : response.getItems()) {
                ActivityContentDetails details = activity.getContentDetails();
                String videoId = null;

                if (details.getUpload() != null) {
                    videoId = details.getUpload().getVideoId();
                } else if (details.getLike() != null) {
                    videoId = details.getLike().getResourceId().getVideoId();
                } else if (details.getPlaylistItem() != null) {
                    videoId = details.getPlaylistItem().getResourceId().getVideoId();
                }

                if (videoId != null) {
                    videos.add(new String[]{
                            "https://www.youtube.com/watch?v=" + videoId,
                            activity.getSnippet().getTitle()
                    });
                }
            }
        }

        return videos;
    }
}
