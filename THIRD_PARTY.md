# Сторонние компоненты
- [youtubedl-android 0.18.1](https://github.com/yausername/youtubedl-android/tree/0.18.1) — GPL-3.0. Использованы оригинальные Maven AAR library / ffmpeg без внесения изменений; [исходники релиза](https://github.com/yausername/youtubedl-android/releases/tag/0.18.1), [рецепт сборки Python](https://github.com/yausername/youtubedl-android/blob/0.18.1/BUILD_PYTHON.md), [рецепт сборки FFmpeg](https://github.com/yausername/youtubedl-android/blob/0.18.1/BUILD_FFMPEG.md). Библиотека также включает QuickJS, Python, OpenSSL, зависимости; лицензии и исходники соответствующих версий нужно сохранить в комплекте публичного релиза.
- [yt-dlp 2026.12.12](https://github.com/yt-dlp/yt-dlp/tree/2026.12.12) — Unlicense для кода проекта; официальный zipapp может содержать дополнительные зависимости с собственными лицензиями. Скачивается только закреплённый файл [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12) с проверкой SHA-256.
- AndroidX/Jetpack Compose/WorkManager — Apache-2.0, Kotlin — Apache-2.0.
- Gradle Wrapper — Apache-2.0, официальная дистрибуция закреплена по SHA-256.

Seal и YTDLnis оценивались как альтернативные GPLv3 приложения; код, название и графика этих приложений не заимствовались.

Подробная карта аудита и проверенные хеши первоначальных архивов: [licenses/native-sources.json](licenses/native-sources.json), [статус аудита](licenses/README.md). Публичная публикация до завершения соответствующего исходного комплекта не разрешена. Закрытый debug-кандидат не является стабильным релизом.
