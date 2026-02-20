package pro.kaleert.musicbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

@SpringBootApplication
public class MusicBotApplication {

    public static void main(String[] args) {
        setupConfig();
        SpringApplication.run(MusicBotApplication.class, args);
    }

    @SuppressWarnings("unchecked")
    private static void setupConfig() {
        File configFile = new File("config.yml");
        
        // 1. Распаковка конфига
        if (!configFile.exists()) {
            try (InputStream in = MusicBotApplication.class.getResourceAsStream("/config.yml")) {
                if (in != null) {
                    Files.copy(in, configFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    System.out.println("⚠️ Created default config.yml. Please fill it and restart!");
                    System.exit(0);
                }
            } catch (Exception e) {
                e.printStackTrace();
                System.exit(1);
            }
        }

        // 2. Чтение и проброс в System Properties для Spring
        try {
            ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
            Map<String, Object> config = mapper.readValue(configFile, Map.class);
            
            Map<String, Object> bot = (Map<String, Object>) config.get("bot");
            Map<String, Object> db = (Map<String, Object>) config.get("database");

            System.setProperty("BOT_TOKEN", (String) bot.get("token"));
            System.setProperty("BOT_USERNAME", (String) bot.get("username"));
            System.setProperty("BOT_ADMIN_ID", String.valueOf(bot.get("admin-id")));

            System.setProperty("DB_HOST", (String) db.get("host"));
            System.setProperty("DB_PORT", String.valueOf(db.get("port")));
            System.setProperty("DB_NAME", (String) db.get("name"));
            System.setProperty("DB_USER", (String) db.get("user"));
            System.setProperty("DB_PASS", (String) db.get("password"));

        } catch (Exception e) {
            System.err.println("❌ Failed to parse config.yml");
            e.printStackTrace();
            System.exit(1);
        }
    }
}