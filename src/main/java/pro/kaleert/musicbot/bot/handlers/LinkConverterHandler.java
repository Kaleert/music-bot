package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.send.SendChatAction;
import com.kaleert.nyagram.api.objects.replykeyboard.InlineKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import com.kaleert.nyagram.client.NyagramClient;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.event.EventType;
import com.kaleert.nyagram.event.NyagramEventHandler;
import lombok.RequiredArgsConstructor;
import pro.kaleert.musicbot.service.UserService;
import pro.kaleert.musicbot.service.vk.VkMusicService;
import pro.kaleert.musicbot.service.yandex.YandexDto;
import pro.kaleert.musicbot.service.yandex.YandexMusicService;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@BotCommand(description = "Конвертер ссылок")
@RequiredArgsConstructor
public class LinkConverterHandler {

    private final NyagramClient client;
    private final UserService userService;
    private final YandexMusicService yandexService;
    private final VkMusicService vkService;

    // Регулярки для треков
    private static final Pattern YA_TRACK = Pattern.compile("music\\.yandex\\.ru\\/album\\/\\d+\\/track\\/(\\d+)");
    // Ссылки ВК могут быть сложными, ищем просто audio-XXX_YYY
    private static final Pattern VK_TRACK = Pattern.compile("vk\\.com\\/.*audio(-?\\d+_\\d+)");

    // Обработчик сообщений с ссылками (вешается на MESSAGE)
    @NyagramEventHandler(EventType.MESSAGE)
    public void onMessage(com.kaleert.nyagram.api.objects.Update update) {
        if (update.getMessage() == null || !update.getMessage().hasText()) return;
        String text = update.getMessage().getText();
        
        Matcher yaMatcher = YA_TRACK.matcher(text);
        Matcher vkMatcher = VK_TRACK.matcher(text);

        CommandContext ctx = new CommandContext(update, client);

        if (yaMatcher.find()) {
            convertYandexToVk(ctx, yaMatcher.group(1));
        } else if (vkMatcher.find()) {
            // ID в ссылке: -123_456
            // В API нам нужно передать owner_id и id. 
            // Но мы не можем просто так получить инфу о треке по ID без токена, если он приватный.
            // Попробуем, если есть токен.
            // Формат для API: owner_id_id (без audio)
            convertVkToYandex(ctx, vkMatcher.group(1));
        }
    }

    private void convertYandexToVk(CommandContext ctx, String trackId) {
        String token = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);
        String vkToken = userService.getToken(ctx.getUserId(), UserService.ServiceType.VK);
        
        if (token == null || vkToken == null) return; // Молча игнорим, если нет токенов

        client.executeAsync(SendChatAction.builder().chatId(ctx.getChatId().toString()).action("typing").build());

        CompletableFuture.runAsync(() -> {
            try {
                // 1. Узнаем, что за трек в Яндексе
                YandexDto.Track yaTrack = yandexService.getTrack(trackId, token);
                if (yaTrack == null) return;

                // 2. Ищем его в ВК
                String query = yaTrack.getArtistName() + " - " + yaTrack.getTitle();
                List<YandexDto.Track> vkResults = vkService.search(query, vkToken);

                if (!vkResults.isEmpty()) {
                    YandexDto.Track bestMatch = vkResults.get(0);
                    
                    // Кнопка для скачивания из ВК
                    InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                        .inlineKeyboard(List.of(List.of(
                            InlineKeyboardButton.callback("📥 Скачать из ВК", "dl:idx:0") 
                            // Внимание: dl:idx работает с сессией. 
                            // Тут мы не сохраняем в сессию, поэтому лучше сделать отдельный callback или сразу /dl ID
                        )))
                        .build();
                        
                    // Проще отправить команду
                    String response = String.format(
                        "🔄 <b>Найдено в ВКонтакте:</b>\n\n🎵 %s - %s\n\n⬇️ Скачать: /dl %s",
                        bestMatch.getArtistName(), bestMatch.getTitle(), bestMatch.getId()
                    );
                    
                    ctx.reply(response, "HTML");
                } else {
                    ctx.reply("❌ Трек не найден в ВКонтакте.");
                }
            } catch (Exception ignored) {}
        });
    }

    private void convertVkToYandex(CommandContext ctx, String trackIdRaw) {
        String vkToken = userService.getToken(ctx.getUserId(), UserService.ServiceType.VK);
        String yaToken = userService.getToken(ctx.getUserId(), UserService.ServiceType.YANDEX);
        
        if (vkToken == null || yaToken == null) return;

        client.executeAsync(SendChatAction.builder().chatId(ctx.getChatId().toString()).action("typing").build());

        CompletableFuture.runAsync(() -> {
            try {
                // 1. Узнаем, что за трек в ВК. ID должен быть owner_id_id
                // Так как в SearchHandler мы добавляем prefix vk_, здесь нужно передать сырой owner_id_id в getTrack
                // Но наш getTrack ожидает специфичный формат. 
                // Создадим фиктивный ID для метода getTrack: vk_OWNER_ID_0
                String fixedId = "vk_" + trackIdRaw + "_0";
                
                YandexDto.Track vkTrack = vkService.getTrack(fixedId, vkToken);
                if (vkTrack == null) return;

                // 2. Ищем в Яндексе
                String query = vkTrack.getArtistName() + " - " + vkTrack.getTitle();
                List<YandexDto.Track> yaResults = yandexService.search(query, yaToken);

                if (!yaResults.isEmpty()) {
                    YandexDto.Track bestMatch = yaResults.get(0);
                    
                    String response = String.format(
                        "🔄 <b>Найдено в Яндекс.Музыке:</b>\n\n🎵 %s - %s\n\n⬇️ Скачать: /dl %s",
                        bestMatch.getArtistName(), bestMatch.getTitle(), bestMatch.getId()
                    );
                    ctx.reply(response, "HTML");
                } else {
                    ctx.reply("❌ Трек не найден в Яндекс.Музыке.");
                }
            } catch (Exception ignored) {}
        });
    }
}