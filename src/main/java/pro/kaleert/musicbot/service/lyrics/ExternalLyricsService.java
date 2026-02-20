package pro.kaleert.musicbot.service.lyrics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExternalLyricsService {

    private final OkHttpClient httpClient = new OkHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    public String searchLyrics(String artist, String title) {
        String cleanArtist = cleanString(artist);
        String cleanTitle = cleanString(title);
        
        log.info("[Lyrics] Searching External (Lrclib) for: {} - {}", cleanArtist, cleanTitle);

        try {
            String url = "https://lrclib.net/api/search?q=" + 
                         URLEncoder.encode(cleanArtist + " " + cleanTitle, StandardCharsets.UTF_8);
            
            Request request = new Request.Builder().url(url).get().build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonNode root = mapper.readTree(response.body().string());
                    if (root.isArray() && root.size() > 0) {
                        for (JsonNode node : root) {
                            if (node.has("plainLyrics") && !node.get("plainLyrics").asText().isBlank()) {
                                log.info("[Lyrics] Found in Lrclib!");
                                return node.get("plainLyrics").asText();
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[Lyrics] External API error: {}", e.getMessage());
        }
        
        return null;
    }

    private String cleanString(String input) {
        if (input == null) return "";
        String s = input.replaceAll("\\(.*?\\)", "").replaceAll("\\[.*?\\]", "");
        if (s.toLowerCase().contains("feat.")) {
            s = s.substring(0, s.toLowerCase().indexOf("feat."));
        }
        return s.trim();
    }
}