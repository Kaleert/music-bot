package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.updatingmessages.EditMessageText;
import com.kaleert.nyagram.api.objects.replykeyboard.InlineKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import com.kaleert.nyagram.callback.annotation.Callback;
import com.kaleert.nyagram.callback.annotation.CallbackVar;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.fsm.SessionManager;
import com.kaleert.nyagram.fsm.UserSession;
import lombok.RequiredArgsConstructor;
import pro.kaleert.musicbot.service.UserService;
import pro.kaleert.musicbot.service.yandex.YandexDto;
import pro.kaleert.musicbot.service.yandex.YandexMusicService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@BotCommand(description = "Топ чарты")
@RequiredArgsConstructor
public class ChartHandler {

    private final YandexMusicService yandexService;
    private final UserService userService;
    private final SessionManager sessionManager;

    private static final int PAGE_SIZE = 10;

    @CommandHandler("/top")
    public void showTop(CommandContext ctx) {
        CompletableFuture<com.kaleert.nyagram.api.objects.message.Message> loadingFuture = ctx.reply("🏆 Загружаю Чарт...");
        
        CompletableFuture.runAsync(() -> {
            try {
                String token = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);
                List<YandexDto.Track> chart = yandexService.getChart(token);
                
                if (chart.isEmpty()) {
                    loadingFuture.thenAccept(msg -> 
                        ctx.getClient().execute(EditMessageText.builder()
                            .chatId(ctx.getChatId().toString())
                            .messageId(msg.getMessageId().intValue())
                            .text("❌ Не удалось загрузить чарт.")
                            .build())
                    );
                    return;
                }
                
                // Сохраняем ВСЕ треки в сессию
                UserSession session = sessionManager.getSession(ctx.getUserId());
                if (session == null) session = sessionManager.startSession(ctx.getUserId(), ctx.getChatId(), null);
                
                session.putData("searchResults", chart);
                session.putData("searchType", "YANDEX"); // Тип для скачивания
                session.putData("searchQuery", "TOP 100"); // Для заголовка (опционально)
                sessionManager.updateState(ctx.getUserId(), session.getState());

                // Отправляем первую страницу
                loadingFuture.thenAccept(msg -> 
                    sendChartPage(ctx, chart, 0, msg.getMessageId().intValue())
                );

            } catch (Exception e) {
                // Ignore
            }
        });
    }

    @Callback("chart:nav:{page}")
    public void onChartNav(CommandContext ctx, @CallbackVar("page") int page) {
        UserSession session = sessionManager.getSession(ctx.getUserId());
        if (session == null || session.getData("searchResults", List.class) == null) {
            ctx.reply("⚠️ Сессия истекла.");
            return;
        }
        @SuppressWarnings("unchecked")
        List<YandexDto.Track> tracks = (List<YandexDto.Track>) session.getData("searchResults", List.class);
        
        // Редактируем сообщение
        int msgId = ctx.getUpdate().getCallbackQuery().getMessage().getMessageId().intValue();
        sendChartPage(ctx, tracks, page, msgId);
    }

    private void sendChartPage(CommandContext ctx, List<YandexDto.Track> tracks, int page, int messageId) {
        int total = tracks.size();
        int start = page * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, total);
        
        StringBuilder sb = new StringBuilder("🏆 <b>Топ Чарт Яндекс.Музыки</b>\n\n");

        for (int i = start; i < end; i++) {
            YandexDto.Track t = tracks.get(i);
            sb.append(String.format("<b>%d.</b> %s – %s\n", 
                i + 1, 
                escapeHtml(t.getArtistName()), 
                escapeHtml(t.getTitle())
            ));
        }

        // Кнопки для скачивания (используем тот же формат dl:idx, что и в поиске)
        List<List<InlineKeyboardButton>> rows = new ArrayList<>();
        List<InlineKeyboardButton> numRow = new ArrayList<>();

        for (int i = start; i < end; i++) {
            numRow.add(InlineKeyboardButton.callback(String.valueOf(i + 1), "dl:idx:" + i));
            if (numRow.size() == 5) {
                rows.add(new ArrayList<>(numRow));
                numRow.clear();
            }
        }
        if (!numRow.isEmpty()) rows.add(numRow);

        // Навигация
        List<InlineKeyboardButton> navRow = new ArrayList<>();
        if (page > 0) navRow.add(InlineKeyboardButton.callback("⬅️", "chart:nav:" + (page - 1)));
        
        int totalPages = (int) Math.ceil((double) total / PAGE_SIZE);
        navRow.add(InlineKeyboardButton.callback(String.format("📄 %d/%d", page + 1, totalPages), "ignore"));
        
        if (end < total) navRow.add(InlineKeyboardButton.callback("➡️", "chart:nav:" + (page + 1)));
        rows.add(navRow);
        
        rows.add(List.of(InlineKeyboardButton.callback("❌ Закрыть", "delete_msg")));

        ctx.getClient().execute(EditMessageText.builder()
                .chatId(ctx.getChatId().toString())
                .messageId(messageId)
                .text(sb.toString())
                .parseMode("HTML")
                .replyMarkup(InlineKeyboardMarkup.builder().inlineKeyboard(rows).build())
                .build());
    }

    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}