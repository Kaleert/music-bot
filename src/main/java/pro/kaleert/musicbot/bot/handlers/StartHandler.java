package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import lombok.RequiredArgsConstructor;

@BotCommand
@RequiredArgsConstructor
public class StartHandler {

    @CommandHandler("/start")
    public void onStart(CommandContext ctx) {
        String botUsername = System.getProperty("BOT_USERNAME", "bot");
        // Заменяем < и > на &lt; и &gt;, чтобы не ломать HTML парсер Телеграма
        String text = """
            👋 <b>Привет! Я Музыкальный Бот.</b>
            
            Я умею искать и скачивать музыку из Яндекс.Музыки.
            
            🛠 <b>Как пользоваться:</b>
            1. Сначала авторизуйся: /auth
            2. Ищи музыку в ЛС: <code>/find &lt;название&gt;</code>
            3. Или используй инлайн режим: введи <code>@%s Nirvana</code> в любом чате.
            
            ⚠️ Для работы инлайн режима я должен быть авторизован.
            """.formatted(botUsername);

        ctx.reply(text);
    }
}