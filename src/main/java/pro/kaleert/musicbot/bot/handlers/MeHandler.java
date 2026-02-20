package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.objects.replykeyboard.InlineKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import lombok.RequiredArgsConstructor;
import pro.kaleert.musicbot.entity.UserEntity;
import pro.kaleert.musicbot.service.UserService;

import java.util.List;
import java.util.stream.Collectors;

@BotCommand
@RequiredArgsConstructor
public class MeHandler {

    private final UserService userService;

    @CommandHandler("/me")
    public void me(CommandContext ctx) {
        // Обязательно синхронизируем данные (чтобы обновить username)
        UserEntity user = userService.syncUser(ctx.getTelegramUser());
        
        String yaToken = (user.getYandexToken() != null) ? "✅ Подключен" : "❌ Отсутствует";
        String vkToken = (user.getVkToken() != null) ? "✅ Подключен" : "❌ Отсутствует";
        
        String sharedStatus = "Нет";
        if (user.getUsingSharedTokenFrom() != null) {
            sharedStatus = "Использую токен ID: <code>" + user.getUsingSharedTokenFrom() + "</code>";
        }

        String allowedUsers = "Никому";
        if (!user.getAllowedSharedUsers().isEmpty()) {
            allowedUsers = user.getAllowedSharedUsers().stream()
                    .map(id -> "<code>" + id + "</code>")
                    .collect(Collectors.joining(", "));
        }

        String text = String.format("""
            👤 <b>Профиль:</b> %s
            🆔 ID: <code>%d</code>
            
            🎵 <b>Сервисы:</b>
            🔸 Яндекс: %s
            🔹 ВКонтакте: %s
            
            🤝 <b>Sharing:</b>
            Входящий: %s
            Исходящий: %s
            """, 
            ctx.getTelegramUser().getFirstName(),
            ctx.getUserId(),
            yaToken, vkToken, sharedStatus, allowedUsers
        );

        // Инлайн кнопки для управления
        InlineKeyboardMarkup markup = InlineKeyboardMarkup.builder()
                .inlineKeyboard(List.of(
                        List.of(InlineKeyboardButton.callback("🤝 Дать доступ", "me:share")),
                        List.of(InlineKeyboardButton.callback("🚫 Забрать доступ", "me:revoke"))
                ))
                .build();

        ctx.reply(text, "HTML", null, markup);
    }
}