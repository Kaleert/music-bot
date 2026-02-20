package pro.kaleert.musicbot.service.yandex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;

@Slf4j
@Service
@RequiredArgsConstructor
public class YandexMusicService {

    private final OkHttpClient httpClient = new OkHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();
    
    private static final String API_URL = "https://api.music.yandex.net";
    
    // Константы для мобильного API (спасибо за реверс!)
    private static final String LYRICS_SALT = "p93jhgh689SBReK6ghtw62";
    private static final String MOBILE_USER_AGENT = "YandexMusicAndroid/24023231";

    public List<YandexDto.Track> search(String query, String token) {
        if (token == null) return Collections.emptyList();
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            Request request = new Request.Builder()
                    .url(API_URL + "/search?type=track&text=" + encoded + "&page=0")
                    .header("Authorization", "OAuth " + token)
                    .header("User-Agent", "Yandex-Music-Client")
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null) return Collections.emptyList();
                
                YandexDto.SearchResponse resp = mapper.readValue(response.body().string(), YandexDto.SearchResponse.class);
                if (resp.getResult() != null && resp.getResult().getTracks() != null) {
                    return resp.getResult().getTracks().getResults();
                }
            }
        } catch (Exception e) {
            log.error("Yandex Search Error", e);
        }
        return Collections.emptyList();
    }

    // --- ЛИРИКА (V4 - SIGNED MOBILE API) ---
    public String getLyrics(String trackId, String token) {
        try {
            // 1. Подготовка подписи
            long timeStamp = System.currentTimeMillis() / 1000;
            String signData = trackId + timeStamp;
            String sign = hmacSha256(signData, LYRICS_SALT);

            // 2. Запрос на получение downloadUrl
            HttpUrl url = HttpUrl.parse(API_URL + "/tracks/" + trackId + "/lyrics").newBuilder()
                    .addQueryParameter("format", "TEXT")
                    .addQueryParameter("timeStamp", String.valueOf(timeStamp))
                    .addQueryParameter("sign", sign)
                    .build();

            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", "OAuth " + token)
                    .header("X-Yandex-Music-Client", MOBILE_USER_AGENT) // Важный хедер
                    .get()
                    .build();

            String downloadUrl = null;

            try (Response response = httpClient.newCall(request).execute()) {
                String body = response.body().string();
                if (!response.isSuccessful()) {
                    log.warn("[YANDEX] Lyrics API failed: {} - {}", response.code(), body);
                    return null;
                }
                
                JsonNode root = mapper.readTree(body);
                // Ищем result -> downloadUrl
                if (root.has("result") && root.get("result").has("downloadUrl")) {
                    downloadUrl = root.get("result").get("downloadUrl").asText();
                } else {
                    log.info("[YANDEX] No lyrics downloadUrl found for {}", trackId);
                    return null;
                }
            }

            if (downloadUrl == null) return null;

            // 3. Скачивание самого текста по S3 ссылке
            Request dlRequest = new Request.Builder().url(downloadUrl).get().build();
            try (Response response = httpClient.newCall(dlRequest).execute()) {
                if (response.isSuccessful()) {
                    return response.body().string();
                } else {
                    log.warn("[YANDEX] Failed to download lyrics text: {}", response.code());
                }
            }

        } catch (Exception e) {
            log.error("[YANDEX] Lyrics Error", e);
        }
        return null;
    }
    
    // Генерация подписи HMAC-SHA256 + Base64
    private String hmacSha256(String data, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] hmacData = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hmacData);
        } catch (Exception e) {
            throw new RuntimeException("Failed to calculate HMAC", e);
        }
    }

    public YandexDto.Track getTrack(String trackId, String token) {
        try {
            Request request = new Request.Builder().url(API_URL + "/tracks/" + trackId).header("Authorization", "OAuth " + token).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return null;
                var node = mapper.readTree(response.body().string());
                var resultNode = node.get("result");
                if (resultNode != null && resultNode.isArray() && resultNode.size() > 0) {
                    return mapper.treeToValue(resultNode.get(0), YandexDto.Track.class);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public String getDirectUrl(String trackId, String token) throws IOException {
        String infoUrl = API_URL + "/tracks/" + trackId + "/download-info";
        Request infoReq = new Request.Builder().url(infoUrl).header("Authorization", "OAuth " + token).get().build();
        String downloadXmlUrl;
        try (Response resp = httpClient.newCall(infoReq).execute()) {
            if (!resp.isSuccessful()) return null;
            String json = resp.body().string();
            int start = json.indexOf("https://");
            if (start == -1) return null;
            int end = json.indexOf("\"", start);
            downloadXmlUrl = json.substring(start, end);
        }
        Request xmlReq = new Request.Builder().url(downloadXmlUrl + "&format=json").get().build();
        YandexDto.ConcreteDownloadInfo dlInfo;
        try (Response resp = httpClient.newCall(xmlReq).execute()) {
             dlInfo = mapper.readValue(resp.body().string(), YandexDto.ConcreteDownloadInfo.class);
        }
        String signSalt = "XGRlBW9FXlekgbPr";
        String hash = md5(signSalt + dlInfo.getPath().substring(1) + dlInfo.getS());
        return String.format("https://%s/get-mp3/%s/%s%s", dlInfo.getHost(), hash, dlInfo.getTs(), dlInfo.getPath());
    }

    public Path downloadTrack(String trackId, String token) throws IOException {
        String finalUrl = getDirectUrl(trackId, token);
        if (finalUrl == null) throw new IOException("Cannot get download URL");
        return downloadFile(finalUrl, "track_" + trackId, ".mp3");
    }
    
    public Path downloadCover(String url) {
        try { return downloadFile(url, "cover", ".jpg"); } catch (IOException e) { return null; }
    }

    private Path downloadFile(String url, String prefix, String suffix) throws IOException {
        Request dlReq = new Request.Builder().url(url).get().build();
        Path tempFile = Files.createTempFile("ym_" + prefix, suffix);
        try (Response resp = httpClient.newCall(dlReq).execute()) {
            if (!resp.isSuccessful()) throw new IOException("Download failed");
            try (InputStream is = resp.body().byteStream()) {
                Files.copy(is, tempFile, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return tempFile;
    }
    
    private String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] array = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : array) sb.append(Integer.toHexString((b & 0xFF) | 0x100), 1, 3);
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
    
    public List<YandexDto.Track> getChart(String token) {
        //log.info("[YANDEX] Requesting Chart...");
        try {
            // Используем общий эндпоинт чарта
            String url = API_URL + "/landing3/chart";
            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", token != null ? "OAuth " + token : "") 
                    .header("User-Agent", "Yandex-Music-Client")
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                String body = response.body().string();
                
                if (!response.isSuccessful()) {
                    log.warn("[YANDEX] Chart failed: {} - {}", response.code(), body);
                    return Collections.emptyList();
                }
                
                JsonNode root = mapper.readTree(body);
                JsonNode result = root.path("result");
                List<YandexDto.Track> tracks = new ArrayList<>();

                // Вариант 1: result.chart (Array) -> item.track
                JsonNode chartNode = result.path("chart");
                
                // Вариант 2: result.chart.tracks (Array)
                if (chartNode.isObject() && chartNode.has("tracks")) {
                    chartNode = chartNode.path("tracks");
                }
                
                // Вариант 3: result.tracks (Array) - резервный
                if (chartNode.isMissingNode() || (chartNode.isArray() && chartNode.isEmpty())) {
                    chartNode = result.path("tracks");
                }

                if (chartNode.isArray()) {
                    for (JsonNode item : chartNode) {
                        try {
                            // Трек может быть внутри поля "track" или самим объектом
                            JsonNode trackNode = item.has("track") ? item.get("track") : item;
                            
                            // Проверяем, похож ли узел на трек (есть ID и title)
                            if (trackNode.has("id") && trackNode.has("title")) {
                                YandexDto.Track t = mapper.treeToValue(trackNode, YandexDto.Track.class);
                                tracks.add(t);
                            }
                        } catch (Exception e) {
                            log.warn("Failed to parse track in chart item");
                        }
                    }
                }
                
                if (tracks.isEmpty()) {
                    // Если все стратегии провалились, выводим JSON для отладки
                    String debugJson = body.length() > 500 ? body.substring(0, 500) + "..." : body;
                    log.warn("[YANDEX] Parsed 0 tracks. Unknown JSON structure: {}", debugJson);
                } else {
                    //log.info("[YANDEX] Parsed {} tracks from chart", tracks.size());
                }

                return tracks;
            }
        } catch (Exception e) {
            log.error("Yandex Chart Error", e);
        }
        return Collections.emptyList();
    }
    
    public List<YandexDto.Track> getPlaylist(String ownerName, String kind, String token) {
        try {
            // endpoint: /users/{owner}/playlists/{kind}
            String url = String.format("%s/users/%s/playlists/%s", API_URL, ownerName, kind);
            
            Request request = new Request.Builder()
                    .url(url)
                    .header("Authorization", token != null ? "OAuth " + token : "")
                    .header("User-Agent", "Yandex-Music-Client")
                    .get()
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (!response.isSuccessful()) return Collections.emptyList();
                
                JsonNode root = mapper.readTree(response.body().string());
                JsonNode tracksNode = root.path("result").path("tracks"); // Массив объектов { track: {...} }
                
                List<YandexDto.Track> tracks = new ArrayList<>();
                if (tracksNode.isArray()) {
                    for (JsonNode item : tracksNode) {
                        if (item.has("track")) {
                            YandexDto.Track t = mapper.treeToValue(item.get("track"), YandexDto.Track.class);
                            tracks.add(t);
                        }
                    }
                }
                return tracks;
            }
        } catch (Exception e) {
            log.error("Yandex Playlist Error", e);
        }
        return Collections.emptyList();
    }
}