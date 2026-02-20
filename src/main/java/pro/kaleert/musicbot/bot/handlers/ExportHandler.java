package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.send.SendDocument;
import com.kaleert.nyagram.api.objects.InputFile;
import com.kaleert.nyagram.client.NyagramClient;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandArgument;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pro.kaleert.musicbot.service.UserService;
import pro.kaleert.musicbot.service.vk.VkMusicService;
import pro.kaleert.musicbot.service.yandex.YandexDto;
import pro.kaleert.musicbot.service.yandex.YandexMusicService;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@BotCommand(description = "Экспорт плейлистов")
@RequiredArgsConstructor
public class ExportHandler {

    private final NyagramClient client;
    private final UserService userService;
    private final YandexMusicService yandexService;
    private final VkMusicService vkService;

    // ОБНОВЛЕННАЯ РЕГУЛЯРКА: ищет паттерн "audio_playlist" с ID в любой части ссылки
    // audio_playlist(OWNER)_(ID)(?:[ /%_](ACCESS_KEY))?
    public static final Pattern VK_PLAYLIST_REGEX = Pattern.compile("audio_playlist(-?\\d+)_(\\d+)(?:[\\/%_]([a-zA-Z0-9]+))?");
    
    // Yandex
    public static final Pattern YA_PLAYLIST_REGEX = Pattern.compile("music\\.yandex\\.ru\\/users\\/([^\\/]+)\\/playlists\\/(\\d+)");

    @CommandHandler("/export")
    public void export(CommandContext ctx, @CommandArgument("url") String url) {
        processUrl(ctx, url);
    }

    public void processUrl(CommandContext ctx, String url) {
        Matcher vkMatcher = VK_PLAYLIST_REGEX.matcher(url);
        Matcher yaMatcher = YA_PLAYLIST_REGEX.matcher(url);

        if (vkMatcher.find()) {
            handleVk(ctx, vkMatcher);
        } else if (yaMatcher.find()) {
            handleYandex(ctx, yaMatcher);
        } else {
            ctx.reply("❌ Ссылка не распознана. Поддерживаются плейлисты ВК и Яндекс.");
        }
    }

    private void handleVk(CommandContext ctx, Matcher matcher) {
        String token = userService.getToken(ctx.getUserId(), UserService.ServiceType.VK);
        if (token == null) {
            ctx.reply("❌ Нужна авторизация ВК (/auth) для экспорта.");
            return;
        }

        long ownerId = Long.parseLong(matcher.group(1));
        long albumId = Long.parseLong(matcher.group(2));
        String accessKey = matcher.group(3); // Может быть null

        ctx.reply("⏳ Загружаю список треков из ВК...");

        CompletableFuture.runAsync(() -> {
            List<YandexDto.Track> tracks = vkService.getPlaylist(ownerId, albumId, accessKey, token);
            createAndSendFile(ctx, tracks, "vk_playlist.txt");
        });
    }

    private void handleYandex(CommandContext ctx, Matcher matcher) {
        String token = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);
        
        String user = matcher.group(1);
        String kind = matcher.group(2);

        ctx.reply("⏳ Загружаю список треков из Яндекс...");

        CompletableFuture.runAsync(() -> {
            List<YandexDto.Track> tracks = yandexService.getPlaylist(user, kind, token);
            createAndSendFile(ctx, tracks, "yandex_playlist.txt");
        });
    }

    private void createAndSendFile(CommandContext ctx, List<YandexDto.Track> tracks, String filename) {
        if (tracks.isEmpty()) {
            ctx.reply("❌ Плейлист пуст, недоступен или скрыт.");
            return;
        }

        File tempFile = null;
        try {
            tempFile = Files.createTempFile("export_", ".txt").toFile();
            try (FileWriter writer = new FileWriter(tempFile)) {
                for (YandexDto.Track t : tracks) {
                    writer.write(t.getArtistName() + " - " + t.getTitle() + "\n");
                }
            }

            client.execute(SendDocument.builder()
                    .chatId(ctx.getChatId().toString())
                    .document(new InputFile(tempFile, filename))
                    .caption("✅ Экспорт завершен: " + tracks.size() + " треков.")
                    .build());

        } catch (Exception e) {
            log.error("Export error", e);
            ctx.reply("❌ Ошибка экспорта: " + e.getMessage());
        } finally {
            if (tempFile != null) tempFile.delete();
        }
    }
}