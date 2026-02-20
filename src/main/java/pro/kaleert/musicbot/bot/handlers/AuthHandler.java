package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.methods.send.SendMessage;
import com.kaleert.nyagram.api.objects.replykeyboard.ReplyKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.ReplyKeyboardRemove;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.KeyboardButton;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.fsm.SessionManager;
import com.kaleert.nyagram.fsm.UserSession;
import com.kaleert.nyagram.fsm.annotation.StateAction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pro.kaleert.musicbot.service.UserService;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@BotCommand(description = "Авторизация")
@RequiredArgsConstructor
public class AuthHandler {

    private final SessionManager sessionManager;
    private final UserService userService;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("access_token=([^&]+)|([a-zA-Z0-9_\\-]{10,})");

    @CommandHandler("/auth")
    public void startAuth(CommandContext ctx) {
        ReplyKeyboardMarkup keyboard = ReplyKeyboardMarkup.builder()
                .keyboard(List.of(
                        List.of(KeyboardButton.text("Яндекс"), KeyboardButton.text("ВКонтакте")),
                        List.of(KeyboardButton.text("Отмена"))
                ))
                .resizeKeyboard(true)
                .oneTimeKeyboard(true)
                .build();

        sessionManager.startSession(ctx.getUserId(), ctx.getChatId(), "WAITING_FOR_SERVICE");
        ctx.reply("Выберите сервис для авторизации:", "HTML", null, keyboard);
    }

    @StateAction(value = "WAITING_FOR_SERVICE")
    public void processService(CommandContext ctx, UserSession session) {
        String text = ctx.getText();
        if (text == null) return;
        
        // Отмена
        if (text.equalsIgnoreCase("Отмена") || text.equals("/cancel")) {
            cancel(ctx);
            return;
        }
        
        // Если прислали команду, выходим из FSM и даем ядру обработать её
        if (text.startsWith("/")) {
            sessionManager.clearSession(ctx.getUserId());
            ctx.reply("⚠️ Авторизация прервана командой.");
            return;
        }

        String lower = text.toLowerCase();
        
        if (lower.contains("яндекс") || lower.contains("yandex")) {
            session.putData("service", "YANDEX");
            sessionManager.updateState(ctx.getUserId(), "WAITING_FOR_TOKEN");
            sendGuide(ctx, "https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d");
            
        } else if (lower.contains("вконтакте") || lower.contains("vk")) {
            session.putData("service", "VK");
            sessionManager.updateState(ctx.getUserId(), "WAITING_FOR_TOKEN");
            sendGuide(ctx, "https://oauth.vk.com/authorize?client_id=2685278&scope=audio,offline&redirect_uri=https://oauth.vk.com/blank.html&display=page&response_type=token&revoke=1");
            
        } else {
            // Если текст не распознан, повторяем вопрос
            ctx.reply("🤷‍♂️ Не понял. Нажмите кнопку <b>Яндекс</b> или <b>ВКонтакте</b>.", "HTML");
        }
    }

    private void sendGuide(CommandContext ctx, String url) {
        ReplyKeyboardMarkup keyboard = ReplyKeyboardMarkup.builder()
                .keyboard(List.of(List.of(KeyboardButton.text("Отмена"))))
                .resizeKeyboard(true).build();

        String msg = String.format("🔗 <a href=\"%s\">Получить токен</a>\n\nСкопируйте ссылку из адресной строки и пришлите сюда.", url);
        
        try {
            ctx.getClient().execute(SendMessage.builder()
                    .chatId(ctx.getChatId().toString())
                    .text(msg)
                    .parseMode("HTML")
                    .replyMarkup(keyboard)
                    .build());
        } catch (Exception e) {
            log.error("Failed to send auth guide", e);
            ctx.reply("Ошибка отправки: " + e.getMessage());
        }
    }

    @StateAction(value = "WAITING_FOR_TOKEN", clearAfter = true)
    public void processToken(CommandContext ctx, UserSession session) {
        String text = ctx.getText();
        if (text == null) return;
        
        if (text.equalsIgnoreCase("Отмена") || text.equals("/cancel")) {
            cancel(ctx);
            return;
        }

        Matcher matcher = TOKEN_PATTERN.matcher(text.trim());
        String token = null;
        if (matcher.find()) {
            token = (matcher.group(1) != null) ? matcher.group(1) : matcher.group(2);
        }

        if (token == null || token.length() < 10) {
            sessionManager.updateState(ctx.getUserId(), "WAITING_FOR_TOKEN");
            ctx.reply("❌ Токен не найден. Пришлите полную ссылку.");
            return;
        }

        String serviceType = (String) session.getData("service", String.class);
        UserService.ServiceType type = "VK".equals(serviceType) ? UserService.ServiceType.VK : UserService.ServiceType.YANDEX;
        
        userService.saveToken(ctx.getUserId(), type, token);
        ctx.reply("✅ <b>" + type + " токен сохранен!</b>", "HTML", null, ReplyKeyboardRemove.builder().removeKeyboard(true).build());
    }

    private void cancel(CommandContext ctx) {
        sessionManager.clearSession(ctx.getUserId());
        ctx.reply("❌ Отменено.", "HTML", null, ReplyKeyboardRemove.builder().removeKeyboard(true).build());
    }
}