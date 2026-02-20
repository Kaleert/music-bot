package pro.kaleert.musicbot.service.vk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;
import pro.kaleert.musicbot.service.yandex.YandexDto;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class VkMusicService {

    private final OkHttpClient httpClient = new OkHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();
    
    // User-Agent как в вашем curl
    private static final String USER_AGENT = "KateMobileAndroid/56 lite-460 (Android 4.4.2; SDK 19; x86; unknown Android SDK built for x86; en)";
    private static final String API_VERSION = "5.95";

    private long lastRequestTime = 0;

    private synchronized void sleepIfNeeded() {
        long now = System.currentTimeMillis();
        long diff = now - lastRequestTime;
        if (diff < 400) {
            try { Thread.sleep(400 - diff); } catch (InterruptedException ignored) {}
        }
        lastRequestTime = System.currentTimeMillis();
    }

    public List<YandexDto.Track> search(String query, String token) {
        if (token == null) return Collections.emptyList();
        sleepIfNeeded();

        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            
            String url = String.format(
                "https://api.vk.com/method/audio.search?access_token=%s&v=%s&q=%s&count=30&sort=1",
                token, API_VERSION, encoded
            );

            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    log.warn("VK Search HTTP Error: {}", response.code());
                    return Collections.emptyList();
                }
                
                String json = response.body().string();
                JsonNode root = mapper.readTree(json);
                
                if (root.has("error")) {
                    log.warn("VK API Error: {}", root.get("error").toString());
                    return Collections.emptyList();
                }

                JsonNode items = root.path("response").path("items");
                List<YandexDto.Track> tracks = new ArrayList<>();

                if (items.isArray()) {
                    for (JsonNode item : items) {
                        // Фильтр заглушек и пустых ссылок
                        String title = item.path("title").asText();
                        if (title.contains("Аудио доступно на vk.com") || !item.has("url") || item.get("url").asText().isEmpty()) {
                            continue;
                        }

                        YandexDto.Track t = new YandexDto.Track();
                        
                        // ID: vk_owner_id_lyricsId
                        long lyricsId = item.has("lyrics_id") ? item.get("lyrics_id").asLong() : 0;
                        String fullId = "vk_" + item.get("owner_id").asLong() + "_" + item.get("id").asLong() + "_" + lyricsId;
                        
                        t.setId(fullId);
                        t.setTitle(title);
                        t.setDownloadUrl(item.path("url").asText());
                        
                        YandexDto.Artist artist = new YandexDto.Artist();
                        artist.setName(item.path("artist").asText());
                        t.setArtists(List.of(artist));
                        
                        t.setDurationMs(item.path("duration").asInt() * 1000);
                        tracks.add(t);
                    }
                }
                return tracks;
            }
        } catch (Exception e) {
            log.error("VK Search Error", e);
        }
        return Collections.emptyList();
    }

    public String getLyrics(String lyricsId, String token) {
        if ("0".equals(lyricsId) || lyricsId == null) {
            log.info("VK Lyrics: Skip request, lyricsId is 0 or null");
            return null;
        }
        sleepIfNeeded();
        try {
            log.info("VK Lyrics: Requesting text for id {}", lyricsId);
            String url = String.format(
                "https://api.vk.com/method/audio.getLyrics?access_token=%s&v=%s&lyrics_id=%s",
                token, API_VERSION, lyricsId
            );
            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                String body = response.body().string();
                if (response.isSuccessful()) {
                    JsonNode root = mapper.readTree(body);
                    if (root.has("error")) {
                        log.warn("VK Lyrics API Error: {}", root.get("error"));
                        return null;
                    }
                    String text = root.path("response").path("text").asText();
                    return (text == null || text.isBlank()) ? null : text;
                } else {
                    log.warn("VK Lyrics HTTP Error: {}", response.code());
                }
            }
        } catch (Exception e) {
            log.error("VK Lyrics exception", e);
        }
        return null;
    }

    public String getDirectUrl(String trackIdRaw, String token) {
        sleepIfNeeded();
        try {
            String cleanId = extractCleanId(trackIdRaw);
            if (cleanId == null) return null;

            String url = String.format(
                "https://api.vk.com/method/audio.getById?access_token=%s&v=%s&audios=%s",
                token, API_VERSION, cleanId
            );

            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return null;
                JsonNode root = mapper.readTree(response.body().string());
                JsonNode items = root.path("response");
                if (items.isArray() && items.size() > 0) {
                    String mp3Url = items.get(0).path("url").asText();
                    if (mp3Url != null && !mp3Url.isBlank()) return mp3Url;
                }
            }
        } catch (Exception e) { log.error("VK GetUrl Error", e); }
        return null;
    }

    public YandexDto.Track getTrack(String trackIdRaw, String token) {
        sleepIfNeeded();
        try {
            String cleanId = extractCleanId(trackIdRaw);
            if (cleanId == null) return null;
            
            String url = String.format("https://api.vk.com/method/audio.getById?access_token=%s&v=%s&audios=%s", token, API_VERSION, cleanId);
            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return null;
                JsonNode root = mapper.readTree(response.body().string());
                JsonNode items = root.path("response");
                if (items.isArray() && items.size() > 0) {
                    JsonNode item = items.get(0);
                    YandexDto.Track t = new YandexDto.Track();
                    t.setId(trackIdRaw);
                    t.setTitle(item.path("title").asText());
                    YandexDto.Artist artist = new YandexDto.Artist();
                    artist.setName(item.path("artist").asText());
                    t.setArtists(List.of(artist));
                    t.setDurationMs(item.path("duration").asInt() * 1000);
                    return t;
                }
            }
        } catch (Exception e) { log.error("VK GetTrack Error", e); }
        return null;
    }
    
    private String extractCleanId(String raw) {
        if (raw.contains(":")) {
            String[] parts = raw.split(":");
            return parts.length > 1 ? parts[1] : null;
        } else {
            String[] parts = raw.split("_");
            if (parts.length >= 3) return parts[1] + "_" + parts[2];
        }
        return null;
    }

    public Path downloadTrack(String trackId, String token) throws IOException {
        String url = getDirectUrl(trackId, token);
        if (url == null) throw new IOException("VK API did not return a URL");
        Request dlReq = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();
        Path tempFile = Files.createTempFile("vk_", ".mp3");
        try (Response resp = httpClient.newCall(dlReq).execute()) {
            if (!resp.isSuccessful()) throw new IOException("Download failed");
            try (InputStream is = resp.body().byteStream()) {
                Files.copy(is, tempFile, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return tempFile;
    }
    
    public List<YandexDto.Track> getPlaylist(long ownerId, long albumId, String accessKey, String token) {
        sleepIfNeeded();
        try {
            String url = String.format(
                "https://api.vk.com/method/audio.get?access_token=%s&v=%s&owner_id=%d&album_id=%d&count=200",
                token, API_VERSION, ownerId, albumId
            );
            
            if (accessKey != null) {
                url += "&access_key=" + accessKey;
            }

            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return Collections.emptyList();
                
                JsonNode root = mapper.readTree(response.body().string());
                JsonNode items = root.path("response").path("items");
                
                List<YandexDto.Track> tracks = new ArrayList<>();
                if (items.isArray()) {
                    for (JsonNode item : items) {
                        YandexDto.Track t = new YandexDto.Track();
                        t.setTitle(item.path("title").asText());
                        
                        YandexDto.Artist artist = new YandexDto.Artist();
                        artist.setName(item.path("artist").asText());
                        t.setArtists(List.of(artist));
                        
                        t.setDurationMs(item.path("duration").asInt() * 1000);
                        tracks.add(t);
                    }
                }
                return tracks;
            }
        } catch (Exception e) {
            log.error("VK Playlist Error", e);
        }
        return Collections.emptyList();
    }
    
    public List<YandexDto.Track> getUserAudios(String token, int count) {
        sleepIfNeeded();
        try {
            String url = String.format(
                "https://api.vk.com/method/audio.get?access_token=%s&v=%s&count=%d",
                token, API_VERSION, count
            );

            Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return Collections.emptyList();
                
                JsonNode root = mapper.readTree(response.body().string());
                JsonNode items = root.path("response").path("items");
                List<YandexDto.Track> tracks = new ArrayList<>();

                if (items.isArray()) {
                    for (JsonNode item : items) {
                        if (!item.has("url") || item.get("url").asText().isEmpty()) continue;
                        tracks.add(mapJsonToTrack(item));
                    }
                }
                return tracks;
            }
        } catch (Exception e) {
            log.error("VK User Audios Error", e);
        }
        return Collections.emptyList();
    }

    private YandexDto.Track mapJsonToTrack(JsonNode item) {
        YandexDto.Track t = new YandexDto.Track();
        
        long lyricsId = item.has("lyrics_id") ? item.get("lyrics_id").asLong() : 0;
        String fullId = "vk_" + item.get("owner_id").asLong() + "_" + item.get("id").asLong() + "_" + lyricsId;
        
        t.setId(fullId);
        t.setTitle(item.path("title").asText());
        
        YandexDto.Artist artist = new YandexDto.Artist();
        artist.setName(item.path("artist").asText());
        t.setArtists(List.of(artist));
        
        t.setDurationMs(item.path("duration").asInt() * 1000);
        t.setDownloadUrl(item.path("url").asText());
        
        return t;
    }
}