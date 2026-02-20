# 🎵 KSongs Bot

![Java 21](https://img.shields.io/badge/Java-21-orange?style=flat-square&logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-green?style=flat-square&logo=springboot)
![Nyagram](https://img.shields.io/badge/Nyagram-1.1.2-blue?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-lightgrey?style=flat-square)

Современный, быстрый и многофункциональный Telegram бот для поиска, прослушивания и скачивания музыки из **Яндекс.Музыки** и **ВКонтакте**.

Построен на базе реактивного фреймворка **[Nyagram](https://nyagram.kaleert.pro)**, использует **Virtual Threads** для высокой производительности и **MySQL** для хранения данных.

---

## 🔥 Возможности

### 🔍 Поиск и Скачивание
*   **Мульти-поиск:** Ищет треки сразу во всех подключенных сервисах (Яндекс + ВК).
*   **Умный Инлайн-режим:**
    *   `@bot query` — поиск треков с мгновенной отправкой.
    *   `@bot :random` — случайный трек из Топ-100 чарта.
    *   `@bot :my` — быстрый доступ к вашим аудиозаписям ВК.
*   **Качественные метаданные:** В ЛС бот скачивает файл, прописывает правильные **Artist**, **Title** и вшивает **Обложку альбома** перед отправкой.

### 📜 Работа с текстами (Lyrics)
*   **Multi-Source:** Ищет тексты песен в 4-х источниках:
    1.  Нативный текст из Яндекс/ВК.
    2.  **Lrclib** (база Spotify/Apple Music).
    3.  **Genius** (через API и парсинг).
    4.  **Musixmatch** / **Text-You** (через DuckDuckGo).
*   **Удобство:** Текст отправляется в сворачиваемой цитате, чтобы не засорять чат.

### 🛠 Инструменты
*   **Smart Link Converter:** Скиньте ссылку на трек из Яндекса — бот найдет его в ВК (и наоборот).
*   **Playlist Export:** Экспорт списка треков из плейлистов в `.txt` файл.
*   **Token Sharing:** Вы можете дать другу доступ к своему аккаунту (токену), чтобы он мог пользоваться ботом без авторизации.
*   **Top Charts:** Просмотр и скачивание топ-чарта Яндекс.Музыки.

---

## 🚀 Установка и Запуск

### Требования
*   Java 21+
*   MySQL 8.0+
*   Токен Telegram бота

### 1. Сборка
```bash
# Клонирование репозитория
git clone https://github.com/your-username/music-bot.git
cd music-bot

# Сборка проекта (используется локальная версия Nyagram)
./gradlew build
```

### 2. Первый запуск (Генерация конфига)
Запустите JAR файл. При первом запуске он создаст файл `config.yml` и завершит работу.
```bash
java -jar build/libs/music-bot-1.0.0.jar
```

### 3. Настройка
Откройте созданный `config.yml` и заполните данные:

```yaml
bot:
  token: "YOUR_TELEGRAM_BOT_TOKEN"
  username: "YourBotName"
  admin-id: 123456789 # Ваш ID

database:
  host: "localhost"
  port: 3306
  name: "musicbot"
  user: "root"
  password: "password"

# Опционально: настройки прокси или таймаутов
```

### 4. Настройка @BotFather
Для корректной работы инлайн-режима:
1.  Откройте @BotFather.
2.  `/mybots` -> Выберите бота -> **Bot Settings**.
3.  **Inline Mode** -> **Turn On**.
4.  (Опционально) **Inline Feedback** -> **100%** (для сбора статистики).

### 5. Запуск
```bash
java -jar build/libs/music-bot-1.0.0.jar
```

---

## 🎮 Команды

| Команда | Описание |
| :--- | :--- |
| `/start` | Приветствие и инструкция. |
| `/auth` | Авторизация в сервисах (Яндекс / ВК). |
| `/me` | Профиль, статус токенов и управление доступом. |
| `/find <query>` | Поиск трека в ЛС (с красивыми метаданными). |
| `/dl <id>` | Скачать трек по ID (или ссылке). |
| `/top` | Топ-100 чарт Яндекс.Музыки. |
| `/mix` | Случайный трек из чарта. |
| `/export <url>` | Экспорт плейлиста в текстовый файл. |
| `/share` | Меню шеринга (дать доступ другу). |
| `/revoke` | Меню отзыва доступа. |

---

## 🔑 Получение Токенов

Бот работает от имени пользователя, поэтому требуются токены.

### Яндекс.Музыка
1.  Перейдите по [ссылке авторизации](https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d).
2.  Нажмите "Войти".
3.  Скопируйте URL из адресной строки и отправьте боту в `/auth`.

### ВКонтакте
Для работы аудио API требуется токен от приложения **Kate Mobile**.
1.  Перейдите по [ссылке авторизации ВК](https://oauth.vk.com/authorize?client_id=2685278&scope=audio,offline&redirect_uri=https://oauth.vk.com/blank.html&display=page&response_type=token&revoke=1).
2.  Разрешите доступ.
3.  Скопируйте URL из адресной строки (содержит `access_token`) и отправьте боту.

---

## 🛠 Технологии

*   **Language:** Java 21
*   **Framework:** [Nyagram 1.1.2](https://nyagram.kaleert.pro) (Spring Boot 3 wrapper)
*   **Database:** MySQL (Hibernate/JPA)
*   **HTTP:** OkHttp 4 + Jsoup (для парсинга)
*   **Concurrency:** Virtual Threads (Project Loom)

---

## 🤝 Вклад в проект

Pull Requests приветствуются! Если вы нашли баг или хотите добавить новый источник музыки (SoundCloud, Spotify), смело открывайте Issue.

---

<div align="center">
    <strong>Powered by Nyagram Framework</strong><br>
    Made with ❤️
</div>