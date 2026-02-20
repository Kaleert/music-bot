package pro.kaleert.musicbot.bot.handlers;

import com.kaleert.nyagram.command.BotCommand;
import com.kaleert.nyagram.command.CommandHandler;
import com.kaleert.nyagram.command.CommandContext;
import com.kaleert.nyagram.util.HelpGenerator;
import lombok.RequiredArgsConstructor;

@BotCommand(description = "Справка")
@RequiredArgsConstructor
public class HelpHandler {

    private final HelpGenerator helpGenerator;

    @CommandHandler("/help")
    public void help(CommandContext ctx) {
        String helpText = helpGenerator.generate(ctx.getTelegramUser());
        
        String footer = """
            
            📥 <b>Экспорт плейлистов:</b>
            Пришлите ссылку на плейлист Яндекс или ВК, и я сделаю файл со списком треков.
            
            <i>Пример: /export https://music.yandex.ru/...</i>
            """;
            
        ctx.reply(helpText + footer);
    }
}