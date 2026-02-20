package pro.kaleert.musicbot.service.yandex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import java.io.Serializable;
import java.util.List;

public class YandexDto {

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SearchResponse {
        private SearchResult result;
    }

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SearchResult {
        private Tracks tracks;
    }

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Tracks {
        private List<Track> results;
    }

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Track implements Serializable { 
        private static final long serialVersionUID = 1L;

        private String id;
        private String title;
        private List<Artist> artists;
        private List<Album> albums;
        private int durationMs;
        private Long fileSize; 
        private String downloadUrl;

        public String getArtistName() {
            return (artists != null && !artists.isEmpty()) ? artists.get(0).getName() : "Unknown";
        }
        
        public String getFullTitle() {
            return getArtistName() + " - " + title;
        }

        public String getCoverUrl() {
            if (albums != null && !albums.isEmpty()) {
                String uri = albums.get(0).getCoverUri();
                if (uri != null && !uri.isBlank()) {
                    return "https://" + uri.replace("%%", "200x200");
                }
            }
            return null;
        }

        public String getFormattedDuration() {
            int seconds = durationMs / 1000;
            return String.format("%d:%02d", seconds / 60, seconds % 60);
        }

        public String getFormattedSize() {
            long sizeBytes = fileSize != null && fileSize > 0 
                    ? fileSize 
                    : (long) ((192 * 1000 / 8) * (durationMs / 1000.0));
            
            return String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0));
        }
        
        public String getBitrate() {
            return "192k"; 
        }
    }

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Artist implements Serializable {
        private static final long serialVersionUID = 1L;
        private String name;
    }
    
    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Album implements Serializable {
        private static final long serialVersionUID = 1L;
        private String title;
        private String coverUri;
    }

    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DownloadInfo {
        private String downloadInfoUrl;
    }
    
    @Data @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ConcreteDownloadInfo {
        private String host;
        private String path;
        private String ts;
        private String s;
    }
}