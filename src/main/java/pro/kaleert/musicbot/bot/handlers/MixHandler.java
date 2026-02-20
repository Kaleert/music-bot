package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.send.SendAudio;
import com.kaleert.nyagram.api.methods.send.SendChatAction;
import com.kaleert.nyagram.api.objects.InputFile;
import com.kaleert.nyagram.client.NyagramClient;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.core.AsyncMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pro.kaleert.musicbot.service.UserService;
import pro.kaleert.musicbot.service.yandex.YandexDto;
import pro.kaleert.musicbot.service.yandex.YandexMusicService;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

@Slf4j
@BotCommand(description = "Случайный трек")
@RequiredArgsConstructor
public class MixHandler {

    private final YandexMusicService yandexService;
    private final UserService userService;
    private final NyagramClient client;
    private final Random random = new Random();

    @CommandHandler("/mix")
    @AsyncMode(AsyncMode.Mode.CONCURRENT)
    public void mix(CommandContext ctx) {      
        String token = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);
        
        ctx.reply("🎲 Выбираю случайный трек из чарта...").thenAccept(msg -> {
            CompletableFuture.runAsync(() -> {
                try {
                    client.executeAsync(SendChatAction.builder().chatId(ctx.getChatId().toString()).action("upload_voice").build());
                    
                    List<YandexDto.Track> chart = yandexService.getChart(token);
                    if (chart.isEmpty()) {
                        ctx.getClient().execute(new com.kaleert.nyagram.api.methods.updatingmessages.DeleteMessage(
                            ctx.getChatId().toString(), msg.getMessageId().intValue()
                        ));
                        ctx.reply("Не удалось получить чарт.");
                        return;
                    }

                    // Выбираем случайный трек
                    YandexDto.Track track = chart.get(random.nextInt(chart.size()));
                    
                    // Удаляем сообщение "Выбираю..."
                    ctx.getClient().execute(new com.kaleert.nyagram.api.methods.updatingmessages.DeleteMessage(
                        ctx.getChatId().toString(), msg.getMessageId().intValue()
                    ));

                    // Скачиваем и отправляем (логика как в SearchHandler, упрощенная)
                    downloadAndSend(ctx, track, token);

                } catch (Exception e) {
                    log.error("Mix error", e);
                }
            });
        });
    }

    private void downloadAndSend(CommandContext ctx, YandexDto.Track track, String token) {
        Path audioPath = null;
        Path coverPath = null;
        try {
            // Качаем
            audioPath = yandexService.downloadTrack(track.getId(), token);
            File audioFile = audioPath.toFile();

            // Обложка
            File thumbnailFile = null;
            if (track.getCoverUrl() != null) {
                coverPath = yandexService.downloadCover(track.getCoverUrl());
                if (coverPath != null) thumbnailFile = coverPath.toFile();
            }
            
            // Имя файла
            String artist = track.getArtistName();
            String title = track.getTitle();
            String safeFilename = (artist + " - " + title).replaceAll("[^a-zA-Z0-9а-яА-Я ._\\-]", "") + ".mp3";

            SendAudio.SendAudioBuilder audioBuilder = SendAudio.builder()
                    .chatId(ctx.getChatId().toString())
                    .audio(new InputFile(audioFile, safeFilename))
                    .title(title)
                    .performer(artist)
                    .duration(track.getDurationMs() / 1000)
                    .caption("🎲 Random Mix via @KaleertMusicBot");

            if (thumbnailFile != null) audioBuilder.thumbnail(new InputFile(thumbnailFile));

            client.execute(audioBuilder.build());

        } catch (Exception e) {
            ctx.reply("❌ Ошибка отправки трека: " + e.getMessage());
        } finally {
            try { if (audioPath != null) Files.deleteIfExists(audioPath); } catch (Exception ignored) {}
            try { if (coverPath != null) Files.deleteIfExists(coverPath); } catch (Exception ignored) {}
        }
    }
}