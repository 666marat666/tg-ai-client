# TG AI Client — приватный Android-клиент Telegram с индексацией и AI-анализом

Минималистичный Android-клиент на базе **TDLib (MTProto)**, **Jetpack Compose (Material 3 Dark)** и **Room + FTS4**, который позволяет:
- Открывать чаты и **пассивно** индексировать историю в локальную SQLite БД **в режиме невидимки** (без вызова `openChat` / `viewMessages` — собеседник не видит статус «прочитано»).
- Скачивать историю целиком или инкрементально (только новые сообщения), с опциональной загрузкой фото, голосовых (`.ogg`) и файлов в `ForegroundService`.
- Мгновенно искать по проиндексированным сообщениям через полнотекстовый поиск **FTS4** и экспортировать чат в `.txt` или `.json`.
- Анализировать переписку через **Google Gemini (AI Studio)** (включая прикрепление скачанных голосовых `.ogg` и фото в `inline_data`) и **OpenAI / OpenAI-compatible API** (OpenAI, OpenRouter, локальный Ollama / LM Studio).

---

## Установка на Android за 3 шага (без ADB и Android Studio)

### Шаг 1. Получите `api_id` и `api_hash` для Telegram
1. Откройте [my.telegram.org](https://my.telegram.org) и войдите по номеру телефона.
2. Перейдите в **API development tools** и создайте любое приложение (название/платформа не критичны).
3. Сохраните полученные `App api_id` (число) и `App api_hash` (строка).

### Шаг 2. Скачайте готовый `.apk` прямо с телефона
- Откройте в браузере телефона раздел **Releases** этого репозитория:
  `https://github.com/666marat666/tg-ai-client/releases/latest`
- Или скачайте напрямую:
  `https://github.com/666marat666/tg-ai-client/releases/latest/download/tg-ai-client.apk`
- *(Альтернатива)* Вкладка **Actions → Build Android APK → последний запуск → Artifacts → `tg-ai-client-apk`*.

### Шаг 3. Установите и войдите
1. Нажмите на скачанный файл `tg-ai-client.apk` в загрузках браузера.
2. Если Android попросит — разрешите установку из неизвестных источников для браузера и нажмите **Установить**.
3. Запустите **TG AI Client**, введите `api_id` и `api_hash`, пройдите вход по номеру телефона / коду / 2FA, а в **Настройках** добавьте API-ключ Gemini (из [Google AI Studio](https://aistudio.google.com/apikey)) или OpenAI.

---

## Локальная сборка (опционально)
```bash
./gradlew assembleDebug
```

## Приватность и безопасность
- В коде нет захардкоженных ключей Telegram или AI-провайдеров.
- Все ключи (`api_id`, `api_hash`, Gemini/OpenAI API keys) хранятся локально в `EncryptedSharedPreferences`.
- Запросы к Telegram выполняются напрямую через встроенный `libtdjni.so` (`io.github.tdlib-android:core`), а запросы к AI — напрямую с устройства на указанный вами endpoint.
