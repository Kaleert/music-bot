package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.AnswerInlineQuery;
import com.kaleert.nyagram.api.methods.send.SendAudio;
import com.kaleert.nyagram.api.methods.send.SendChatAction;
import com.kaleert.nyagram.api.methods.updatingmessages.DeleteMessage;
import com.kaleert.nyagram.api.methods.updatingmessages.EditMessageText;
import com.kaleert.nyagram.api.objects.InputFile;
import com.kaleert.nyagram.api.objects.Update;
import com.kaleert.nyagram.api.objects.message.Message;
import com.kaleert.nyagram.api.objects.inlinequery.inputmessagecontent.InputTextMessageContent;
import com.kaleert.nyagram.api.objects.inlinequery.result.*;
import com.kaleert.nyagram.api.objects.replykeyboard.InlineKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import com.kaleert.nyagram.client.NyagramClient;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandArgument;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.callback.annotation.Callback;
import com.kaleert.nyagram.callback.annotation.CallbackVar;
import com.kaleert.nyagram.core.AsyncMode;
import com.kaleert.nyagram.event.EventType;
import com.kaleert.nyagram.event.NyagramEventHandler;
import com.kaleert.nyagram.fsm.SessionManager;
import com.kaleert.nyagram.fsm.UserSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pro.kaleert.musicbot.service.UserService;
import pro.kaleert.musicbot.service.lyrics.ExternalLyricsService;
import pro.kaleert.musicbot.service.vk.VkMusicService;
import pro.kaleert.musicbot.service.yandex.YandexDto;
import pro.kaleert.musicbot.service.yandex.YandexMusicService;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Slf4j
@BotCommand
@RequiredArgsConstructor
public class SearchHandler {

    private final NyagramClient client;
    private final YandexMusicService yandexService;
    private final VkMusicService vkService;
    private final UserService userService;
    private final SessionManager sessionManager;
    private final ExternalLyricsService externalLyricsService;
    private final ExportHandler exportHandler;

    private static final int PAGE_SIZE = 10;

    // --- ЛС ПОИСК ---
    @NyagramEventHandler(EventType.MESSAGE)
    public void onMessage(Update update) {
        Message msg = update.getMessage();
        if (msg == null || !msg.hasText()) return;
        String text = msg.getText();
        
        if (text.startsWith("/")) return; 
        if (!msg.getChat().isUserChat()) return;

        UserSession session = sessionManager.getSession(update.getFromId());
        if (session != null && session.getState() != null && session.getState().startsWith("WAITING_FOR_")) return;

        CommandContext ctx = new CommandContext(update, client);

        if (ExportHandler.VK_PLAYLIST_REGEX.matcher(text).find() || 
            ExportHandler.YA_PLAYLIST_REGEX.matcher(text).find()) {
            
            exportHandler.processUrl(ctx, text);
            return;
        }

        // Иначе -> обычный поиск
        performSearch(ctx, text);
    }

    @CommandHandler("/find")
    public void searchCommand(CommandContext ctx, @CommandArgument(value = "query", required = false) String... queryParts) {
        String query = (queryParts != null && queryParts.length > 0) ? String.join(" ", queryParts) : "";
        if (query.isBlank()) { ctx.reply("🔍 Введите название трека."); return; }
        performSearch(ctx, query);
    }

    @AsyncMode(AsyncMode.Mode.CONCURRENT)
    private void performSearch(CommandContext ctx, String query) {
        String vkToken = userService.getToken(ctx.getUserId(), UserService.ServiceType.VK);
        String yaToken = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);

        if (vkToken == null && yaToken == null) {
            ctx.reply("❌ Нет подключенных сервисов. Используйте /auth");
            return;
        }

        // 1. Отправляем "Ищу...", сохраняем Future
        CompletableFuture<Message> loadingFuture = ctx.reply("🔍 Ищу: " + escapeHtml(query) + "...");
        
        loadingFuture.thenAccept(loadingMsg -> {
            CompletableFuture.runAsync(() -> {
                try {
                    List<YandexDto.Track> allTracks = new ArrayList<>();
                    
                    CompletableFuture<List<YandexDto.Track>> vkFuture = CompletableFuture.supplyAsync(() -> 
                        (vkToken != null) ? vkService.search(query, vkToken) : new ArrayList<>()
                    );
                    CompletableFuture<List<YandexDto.Track>> yaFuture = CompletableFuture.supplyAsync(() -> 
                        (yaToken != null) ? yandexService.search(query, yaToken) : new ArrayList<>()
                    );

                    CompletableFuture.allOf(vkFuture, yaFuture).join();
                    allTracks.addAll(yaFuture.get());
                    allTracks.addAll(vkFuture.get());

                    if (allTracks.isEmpty()) {
                        // Редактируем сообщение на ошибку
                        client.execute(EditMessageText.builder()
                            .chatId(ctx.getChatId().toString())
                            .messageId(loadingMsg.getMessageId().intValue())
                            .text("Ничего не найдено 😔")
                            .build());
                        return;
                    }

                    UserSession session = sessionManager.getSession(ctx.getUserId());
                    if (session == null) session = sessionManager.startSession(ctx.getUserId(), ctx.getChatId(), null);

                    session.putData("searchResults", allTracks);
                    session.putData("searchQuery", query);
                    sessionManager.updateState(ctx.getUserId(), session.getState());

                    // Передаем ID сообщения для редактирования
                    sendPage(ctx, allTracks, 0, query, allTracks.size(), loadingMsg.getMessageId().intValue());

                } catch (Exception e) {
                    log.error("Search error", e);
                }
            });
        });
    }

    private void sendPage(CommandContext ctx, List<YandexDto.Track> tracks, int page, String query, int total, Integer editMessageId) {
        int start = page * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, tracks.size());
        
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("🔍 <b>%s</b>\n", escapeHtml(query)));
        sb.append(String.format("Результаты %d-%d из %d\n\n", start + 1, end, total));

        for (int i = start; i < end; i++) {
            YandexDto.Track t = tracks.get(i);
            String source = t.getId().startsWith("vk") ? "VK" : "YA";
            sb.append(String.format("<b>%d.</b> [%s] %s – %s\n", i + 1, source, escapeHtml(t.getArtistName()), escapeHtml(t.getTitle())));
        }

        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        List<InlineKeyboardButton> numRow = new ArrayList<>();
        for (int i = start; i < end; i++) {
            numRow.add(InlineKeyboardButton.callback(String.valueOf(i + 1), "dl:idx:" + i));
            if (numRow.size() == 5) { rows.add(new ArrayList<>(numRow)); numRow.clear(); }
        }
        if (!numRow.isEmpty()) rows.add(numRow);

        List<InlineKeyboardButton> navRow = new ArrayList<>();
        if (page > 0) navRow.add(InlineKeyboardButton.callback("⬅️", "nav:" + (page - 1)));
        navRow.add(InlineKeyboardButton.callback(String.format("📄 %d/%d", page + 1, (int) Math.ceil((double)total / PAGE_SIZE)), "ignore"));
        if (end < total) navRow.add(InlineKeyboardButton.callback("➡️", "nav:" + (page + 1)));
        rows.add(navRow);
        rows.add(List.of(InlineKeyboardButton.callback("❌ Закрыть", "delete_msg")));

        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder().inlineKeyboard(rows).build();

        // ЛОГИКА ОТПРАВКИ: Если передан editMessageId (первый поиск) или это callback (пагинация) -> Редактируем
        if (editMessageId != null) {
            client.execute(EditMessageText.builder()
                    .chatId(ctx.getChatId().toString())
                    .messageId(editMessageId)
                    .text(sb.toString())
                    .parseMode("HTML")
                    .replyMarkup(markup).build());
        } else if (ctx.getUpdate().getCallbackQuery() != null) {
            client.execute(EditMessageText.builder()
                    .chatId(ctx.getChatId().toString())
                    .messageId(ctx.getUpdate().getCallbackQuery().getMessage().getMessageId().intValue())
                    .text(sb.toString())
                    .parseMode("HTML")
                    .replyMarkup(markup).build());
        } else {
            // На всякий случай fallback
            ctx.reply(sb.toString(), "HTML", null, markup);
        }
    }

    @Callback("nav:{page}")
    public void onNavigation(CommandContext ctx, @CallbackVar("page") int page) {
        UserSession session = sessionManager.getSession(ctx.getUserId());
        if (session == null || session.getData("searchResults", List.class) == null) { ctx.reply("⚠️ Сессия истекла."); return; }
        List<YandexDto.Track> tracks = (List<YandexDto.Track>) session.getData("searchResults", List.class);
        String query = (String) session.getData("searchQuery", String.class);
        sendPage(ctx, tracks, page, query, tracks.size(), null); // null ID -> редактируем текущее (через callback context)
    }

    @AsyncMode(AsyncMode.Mode.CONCURRENT) 
    @Callback("dl:idx:{index}")
    public void onDownloadClick(CommandContext ctx, @CallbackVar("index") int index) {
        UserSession session = sessionManager.getSession(ctx.getUserId());
        if (session == null || session.getData("searchResults", List.class) == null) { ctx.reply("⚠️ Сессия истекла."); return; }
        List<YandexDto.Track> tracks = (List<YandexDto.Track>) session.getData("searchResults", List.class);
        if (index < 0 || index >= tracks.size()) return;
        ctx.getClient().execute(com.kaleert.nyagram.api.methods.AnswerCallbackQuery.ok(ctx.getUpdate().getCallbackQuery().getId()));
        processDownload(ctx, tracks.get(index).getId());
    }

    // --- ЛИРИКА (C FALLBACK) ---
    @Callback("txt:{data}")
    public void onLyricsClick(CommandContext ctx, @CallbackVar("data") String trackId) {
        String callbackId = ctx.getUpdate().getCallbackQuery().getId();
        // Сразу гасим часики
        try { ctx.getClient().execute(com.kaleert.nyagram.api.methods.AnswerCallbackQuery.ok(callbackId)); } catch (Exception ignored) {}

        boolean isVk = trackId.startsWith("vk");
        UserService.ServiceType type = isVk ? UserService.ServiceType.VK : UserService.ServiceType.YANDEX;
        String token = userService.getToken(ctx.getUserId(), type);

        if (token == null) {
            ctx.getClient().execute(com.kaleert.nyagram.api.methods.AnswerCallbackQuery.alert(callbackId, "Нет авторизации"));
            return;
        }

        CompletableFuture.runAsync(() -> {
            String lyrics = null;
            String artist = null;
            String title = null;

            if (isVk) {
                // trackId = vk_owner_id_lyricsId
                String[] parts = trackId.split("_");
                if (parts.length >= 4) {
                     String lyricsId = parts[3];
                     // 1. Пробуем родную лирику ВК
                     if (!"0".equals(lyricsId)) {
                         lyrics = vkService.getLyrics(lyricsId, token);
                     }
                }
                // Получаем инфу для внешнего поиска, если родной нет
                if (lyrics == null) {
                    var info = vkService.getTrack(trackId, token);
                    if (info != null) {
                        artist = info.getArtistName();
                        title = info.getTitle();
                    }
                }
            } else {
                // 1. Пробуем родную лирику Яндекса
                lyrics = yandexService.getLyrics(trackId, token);
                if (lyrics == null) {
                    var info = yandexService.getTrack(trackId, token);
                    if (info != null) {
                        artist = info.getArtistName();
                        title = info.getTitle();
                    }
                }
            }

            // 2. Если родной нет, пробуем внешний сервис
            if (lyrics == null && artist != null && title != null) {
                log.info("[LYRICS] Native missing. Trying External for: {} - {}", artist, title);
                lyrics = externalLyricsService.searchLyrics(artist, title);
            }

            if (lyrics == null || lyrics.isBlank()) {
                ctx.getClient().execute(com.kaleert.nyagram.api.methods.AnswerCallbackQuery.alert(callbackId, "Текст не найден 😔"));
                return;
            }
            
            String safeLyrics = escapeHtml(lyrics);
            if (safeLyrics.length() > 3000) safeLyrics = safeLyrics.substring(0, 3000) + "...";
            String text = String.format("📜 <b>Текст песни:</b>\n<blockquote expandable>%s</blockquote>", safeLyrics);
            
            InlineKeyboardMarkup closeBtn = InlineKeyboardMarkup.builder()
                .inlineKeyboard(List.of(List.of(InlineKeyboardButton.callback("❌ Закрыть", "delete_msg"))))
                .build();
            
            ctx.reply(text, "HTML", null, closeBtn);
        });
    }

    private void processDownload(CommandContext ctx, String trackId) {
        boolean isVk = trackId.startsWith("vk");
        UserService.ServiceType type = isVk ? UserService.ServiceType.VK : UserService.ServiceType.YANDEX;
        String token = userService.getToken(ctx.getUserId(), type);

        try { ctx.deleteMessage(null); } catch (Exception ignored) {}
        client.executeAsync(SendChatAction.builder().chatId(ctx.getChatId().toString()).action("upload_voice").build());

        if (token == null) { ctx.reply("❌ Нет авторизации."); return; }

        CompletableFuture.runAsync(() -> {
            Path audioPath = null;
            Path coverPath = null;
            try {
                YandexDto.Track trackInfo;
                if (isVk) {
                    trackInfo = vkService.getTrack(trackId, token);
                    if (trackInfo == null) trackInfo = new YandexDto.Track();
                } else {
                    trackInfo = yandexService.getTrack(trackId, token);
                }

                String artist = (trackInfo != null && trackInfo.getArtistName() != null) ? trackInfo.getArtistName() : "Unknown";
                String title = (trackInfo != null && trackInfo.getTitle() != null) ? trackInfo.getTitle() : "Track";
                String safeFilename = (artist + " - " + title).replaceAll("[^a-zA-Z0-9а-яА-Я ._\\-]", "") + ".mp3";

                if (isVk) audioPath = vkService.downloadTrack(trackId, token);
                else audioPath = yandexService.downloadTrack(trackId, token);
                
                File audioFile = audioPath.toFile();
                if (!audioFile.exists() || audioFile.length() == 0) throw new IllegalStateException("Файл пуст.");

                File thumbnailFile = null;
                if (!isVk && trackInfo != null && trackInfo.getCoverUrl() != null) {
                    coverPath = yandexService.downloadCover(trackInfo.getCoverUrl());
                    if (coverPath != null) thumbnailFile = coverPath.toFile();
                }

                SendAudio.SendAudioBuilder audioBuilder = SendAudio.builder()
                        .chatId(ctx.getChatId().toString())
                        .audio(new InputFile(audioFile, safeFilename))
                        .title(title)
                        .performer(artist)
                        .duration(trackInfo != null ? trackInfo.getDurationMs() / 1000 : 0);

                if (thumbnailFile != null) audioBuilder.thumbnail(new InputFile(thumbnailFile));
                
                if (trackId.length() < 55) { 
                    audioBuilder.replyMarkup(InlineKeyboardMarkup.builder()
                        .inlineKeyboard(List.of(List.of(InlineKeyboardButton.callback("📜 Текст", "txt:" + trackId))))
                        .build());
                }

                client.execute(audioBuilder.build());

            } catch (Exception e) {
                log.error("Download failed", e);
                ctx.reply("❌ Ошибка: " + escapeHtml(e.getMessage()));
            } finally {
                try { if (audioPath != null) Files.deleteIfExists(audioPath); } catch (Exception ignored) {}
                try { if (coverPath != null) Files.deleteIfExists(coverPath); } catch (Exception ignored) {}
            }
        });
    }

    @Callback("delete_msg")
    public void onDeleteCallback(CommandContext ctx) {
                // Удаляем команду пользователя, чтобы не мусорить
        try { client.execute(new DeleteMessage(ctx.getChatId().toString(), ctx.getUpdate().getCallbackQuery().getMessage().getMessageId().intValue())); } catch (Exception ignored) {}
    }
    
    @Callback("ignore")
    public void onIgnore(CommandContext ctx) {
        ctx.getClient().execute(com.kaleert.nyagram.api.methods.AnswerCallbackQuery.ok(ctx.getUpdate().getCallbackQuery().getId()));
    }
    
    @CommandHandler
    public void handleFallback(CommandContext ctx) {
        String text = ctx.getText();
        if (text != null && text.startsWith("/dl_")) processDownload(ctx, text.substring(4));
    }
    
    @NyagramEventHandler(EventType.INLINE_QUERY)
    public void handleInline(Update update) {
        String queryRaw = update.getInlineQuery().getQuery();
        String id = update.getInlineQuery().getId();
        Long userId = update.getInlineQuery().getFrom().getId();
        
        if (queryRaw.trim().equals(":random")) {
            handleRandomInline(id, userId);
            return;
        }

        // 2. MY MUSIC MODE (:my)
        if (queryRaw.trim().equals(":my")) {
            handleMyMusicInline(id, userId);
            return;
        }
        
        if (queryRaw.isEmpty()) return;

        // Определяем приоритет (vk: или src:vk)
        boolean isVkForce = queryRaw.toLowerCase().startsWith("vk:") || queryRaw.toLowerCase().startsWith("src:vk");
        String query;
        if (queryRaw.toLowerCase().startsWith("src:vk")) query = queryRaw.substring(6).trim();
        else if (queryRaw.toLowerCase().startsWith("vk:")) query = queryRaw.substring(3).trim();
        else query = queryRaw;

        String vkToken = userService.getToken(userId, UserService.ServiceType.VK);
        String yaToken = userService.getToken(userId, UserService.ServiceType.YANDEX);
        
        if (vkToken == null && yaToken == null) {
            client.execute(AnswerInlineQuery.builder().inlineQueryId(id).results(List.of(
                InlineQueryResultArticle.builder().id("auth").title("🔒 Нужна авторизация").inputMessageContent(InputTextMessageContent.of("/auth")).build()
            )).cacheTime(0).isPersonal(true).build());
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                List<YandexDto.Track> tracks = new ArrayList<>();
                
                // Если форсирован ВК - ищем только там, иначе ищем везде (где есть токены)
                if (isVkForce && vkToken != null) {
                     tracks.addAll(vkService.search(query, vkToken));
                } else {
                     // Параллельный поиск
                     CompletableFuture<List<YandexDto.Track>> vkF = CompletableFuture.supplyAsync(() -> 
                         (vkToken != null) ? vkService.search(query, vkToken) : new ArrayList<>()
                     );
                     CompletableFuture<List<YandexDto.Track>> yaF = CompletableFuture.supplyAsync(() -> 
                         (yaToken != null) ? yandexService.search(query, yaToken) : new ArrayList<>()
                     );
                     CompletableFuture.allOf(vkF, yaF).join();
                     tracks.addAll(yaF.get());
                     tracks.addAll(vkF.get());
                }
                
                int limit = Math.min(tracks.size(), 50);
                
                // ВАЖНО: Используем обычный stream, так как для ВК у нас УЖЕ есть ссылки!
                List<InlineQueryResult> results = tracks.subList(0, limit).stream()
                    .map(track -> {
                        try {
                            String directUrl = track.getDownloadUrl(); // <-- БЕРЕМ СРАЗУ ИЗ DTO!
                            
                            // Если в DTO пусто (например, Яндекс), то пытаемся получить (но это будет медленно)
                            if (directUrl == null) {
                                boolean isTrackVk = track.getId().startsWith("vk");
                                String token = isTrackVk ? vkToken : yaToken;
                                if (token == null) return null;
                                
                                if (isTrackVk) directUrl = vkService.getDirectUrl(track.getId(), token);
                                else directUrl = yandexService.getDirectUrl(track.getId(), token);
                            }
                            
                            if (directUrl == null) return null;

                            return InlineQueryResultAudio.builder()
                                    .id(track.getId())
                                    .audioUrl(directUrl)
                                    .title(track.getTitle() != null ? track.getTitle() : "Track")
                                    .performer(track.getArtistName() != null ? track.getArtistName() : "Artist")
                                    .audioDuration(track.getDurationMs() / 1000)
                                    .thumbnailUrl(track.getCoverUrl())
                                    .build();
                        } catch (Exception e) { return null; }
                    })
                    .filter(java.util.Objects::nonNull)
                    .map(item -> (InlineQueryResult) item)
                    .toList();

                client.execute(AnswerInlineQuery.builder()
                        .inlineQueryId(id)
                        .results(results)
                        .cacheTime(300)
                        .isPersonal(true)
                        .build());

            } catch (Exception e) {
                log.error("Inline error", e);
            }
        });
    }

    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
    
    private void handleRandomInline(String queryId, Long userId) {
        String token = userService.getToken(userId, UserService.ServiceType.YANDEX);
        // Для чарта токен не критичен, но желателен
        
        CompletableFuture.runAsync(() -> {
            try {
                List<YandexDto.Track> chart = yandexService.getChart(token);
                if (chart.isEmpty()) return;

                // Берем случайный трек
                java.util.Collections.shuffle(chart);
                YandexDto.Track track = chart.get(0);

                String directUrl = yandexService.getDirectUrl(track.getId(), token);
                if (directUrl == null) return;

                InlineQueryResult r = InlineQueryResultAudio.builder()
                        .id(track.getId())
                        .audioUrl(directUrl)
                        .title("🎲 " + track.getTitle())
                        .performer(track.getArtistName())
                        .audioDuration(track.getDurationMs() / 1000)
                        .thumbnailUrl(track.getCoverUrl())
                        .build();

                client.execute(AnswerInlineQuery.builder()
                        .inlineQueryId(queryId)
                        .results(List.of(r))
                        .cacheTime(5) // Не кэшируем надолго, чтобы рандом работал
                        .isPersonal(true)
                        .build());
            } catch (Exception ignored) {}
        });
    }

    private void handleMyMusicInline(String queryId, Long userId) {
        String vkToken = userService.getToken(userId, UserService.ServiceType.VK);
        
        if (vkToken == null) {
            // Предлагаем авторизацию
             client.execute(AnswerInlineQuery.builder()
                .inlineQueryId(queryId)
                .results(List.of(
                    InlineQueryResultArticle.builder().id("auth").title("🔒 Нужна авторизация ВК").inputMessageContent(InputTextMessageContent.of("/auth")).build()
                )).cacheTime(0).isPersonal(true).build());
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                // Получаем 50 последних аудиозаписей пользователя
                List<YandexDto.Track> tracks = vkService.getUserAudios(vkToken, 50);
                
                List<InlineQueryResult> results = tracks.stream()
                    .map(track -> {
                         // URL уже есть в DTO (мы его добавили в getUserAudios)
                         if (track.getDownloadUrl() == null) return null;
                         
                         return InlineQueryResultAudio.builder()
                                .id(track.getId())
                                .audioUrl(track.getDownloadUrl())
                                .title(track.getTitle())
                                .performer(track.getArtistName())
                                .audioDuration(track.getDurationMs() / 1000)
                                .build();
                    })
                    .filter(java.util.Objects::nonNull)
                    .map(item -> (InlineQueryResult) item)
                    .toList();

                client.execute(AnswerInlineQuery.builder()
                        .inlineQueryId(queryId)
                        .results(results)
                        .cacheTime(300)
                        .isPersonal(true)
                        .build());
            } catch (Exception ignored) {}
        });
    }
}