package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.api.objects.message.Message;
// Импортируем сам интерфейс
import com.kaleert.nyagram.api.objects.message.origin.MessageOrigin; 

import com.kaleert.nyagram.api.objects.replykeyboard.ReplyKeyboardMarkup;
import com.kaleert.nyagram.api.objects.replykeyboard.ReplyKeyboardRemove;
import com.kaleert.nyagram.api.objects.replykeyboard.buttons.KeyboardButton;
import com.kaleert.nyagram.callback.annotation.Callback;
import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.fsm.SessionManager;
import com.kaleert.nyagram.fsm.UserSession;
import com.kaleert.nyagram.fsm.annotation.StateAction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import pro.kaleert.musicbot.entity.UserEntity;
import pro.kaleert.musicbot.service.UserService;

import java.util.List;
import java.util.Optional;

@Slf4j
@BotCommand
@RequiredArgsConstructor
public class ShareHandler {

    private final UserService userService;
    private final SessionManager sessionManager;

    @CommandHandler("/share")
    public void startShare(CommandContext ctx) {
        startShareFsm(ctx, true);
    }

    @CommandHandler("/revoke")
    public void startRevoke(CommandContext ctx) {
        startShareFsm(ctx, false);
    }

    @Callback("me:share")
    public void onShareCallback(CommandContext ctx) {
        startShareFsm(ctx, true);
    }

    @Callback("me:revoke")
    public void onRevokeCallback(CommandContext ctx) {
        startShareFsm(ctx, false);
    }

    private void startShareFsm(CommandContext ctx, boolean isShare) {
        if (isShare && !userService.hasOwnTokens(ctx.getUserId())) {
            ctx.reply("⛔ <b>Ошибка доступа</b>\nВы используете чужой токен. Вы не можете делиться доступом с другими.", "HTML");
            return;
        }

        String action = isShare ? "SHARE" : "REVOKE";
        sessionManager.startSession(ctx.getUserId(), ctx.getChatId(), "WAITING_FOR_USER_INPUT");
        
        UserSession session = sessionManager.getSession(ctx.getUserId());
        session.putData("action", action);

        String text = isShare 
            ? "🤝 <b>Предоставление доступа</b>\n\nПришлите <b>ID</b>, <b>@username</b> пользователя или <b>перешлите его сообщение</b> сюда."
            : "🚫 <b>Отзыв доступа</b>\n\nПришлите <b>ID</b> или <b>@username</b> пользователя.";

        ReplyKeyboardMarkup kb = ReplyKeyboardMarkup.builder()
                .keyboard(List.of(List.of(KeyboardButton.text("Отмена"))))
                .resizeKeyboard(true)
                .oneTimeKeyboard(true)
                .build();

        ctx.reply(text, "HTML", null, kb);
    }

    @StateAction(value = "WAITING_FOR_USER_INPUT", clearAfter = true)
    public void handleInput(CommandContext ctx, UserSession session) {
        String text = ctx.getText();
        
        // 1. Отмена
        if (text != null && (text.equalsIgnoreCase("Отмена") || text.equals("/cancel"))) {
            sessionManager.clearSession(ctx.getUserId());
            ctx.reply("❌ Отменено.", "HTML", null, ReplyKeyboardRemove.builder().removeKeyboard(true).build());
            return;
        }

        Long targetId = null;
        String targetName = "Unknown";

        Message msg = ctx.getUpdate().getMessage();

        // 2. Пробуем достать из Forward
        MessageOrigin origin = msg.getForwardOrigin();
        
        if (origin != null && "user".equals(origin.getType())) {
            if (origin instanceof MessageOrigin.MessageOriginUser userOrigin) {
                // ПРОВЕРКА НА NULL
                if (userOrigin.senderUser() != null) {
                    targetId = userOrigin.senderUser().getId();
                    targetName = userOrigin.senderUser().getFirstName();
                }
            }
            // Также обработаем скрытого пользователя (Hidden User)
            else if (origin instanceof MessageOrigin.MessageOriginHiddenUser hiddenOrigin) {
                ctx.reply("❌ Пользователь скрыл свой профиль при пересылке. Пожалуйста, отправьте его ID или @username вручную.", 
                          "HTML", null, ReplyKeyboardRemove.builder().removeKeyboard(true).build());
                return;
            }
        }
        
        // 3. Если форвард не помог, парсим текст
        if (targetId == null && text != null) {
            String cleanText = text.trim();
            Optional<UserEntity> userOpt = userService.findUser(cleanText);
            
            if (userOpt.isPresent()) {
                targetId = userOpt.get().getId();
                targetName = userOpt.get().getUsername() != null ? "@" + userOpt.get().getUsername() : String.valueOf(targetId);
            } else {
                try {
                    targetId = Long.parseLong(cleanText);
                    targetName = String.valueOf(targetId);
                } catch (NumberFormatException ignored) {}
            }
        }

        if (targetId == null) {
            sessionManager.updateState(ctx.getUserId(), "WAITING_FOR_USER_INPUT");
            ctx.reply("❌ Не удалось определить пользователя.\n\n" +
                      "1. Перешлите сообщение пользователя.\n" +
                      "2. Или введите его цифровой ID.\n" +
                      "3. Или введите @username (если он уже пользовался ботом).");
            return;
        }

        if (targetId.equals(ctx.getUserId())) {
            sessionManager.clearSession(ctx.getUserId());
            ctx.reply("🗿 Вы указали свой собственный ID.", "HTML", null, 
                      ReplyKeyboardRemove.builder().removeKeyboard(true).build());
            return;
        }

        String action = (String) session.getData("action", String.class);
        
        try {
            if ("SHARE".equals(action)) {
                userService.shareToken(ctx.getUserId(), targetId);
                ctx.reply("✅ Доступ предоставлен пользователю <b>" + targetName + "</b> [" + targetId + "]", "HTML", null, 
                          ReplyKeyboardRemove.builder().removeKeyboard(true).build());
            } else {
                userService.revokeToken(ctx.getUserId(), targetId);
                ctx.reply("🚫 Доступ отозван у пользователя <b>" + targetName + "</b> [" + targetId + "]", "HTML", null, 
                          ReplyKeyboardRemove.builder().removeKeyboard(true).build());
            }
        } catch (Exception e) {
            ctx.reply("❌ Ошибка: " + e.getMessage(), "HTML", null, 
                      ReplyKeyboardRemove.builder().removeKeyboard(true).build());
        }
    }
}