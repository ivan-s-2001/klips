# Сторонние компоненты
- [youtubedl-android, исходный код 0.18.1](https://github.com/yausername/youtubedl-android/tree/d725d5c9a18c3a99a13ee0308bf78275dc310760) — GPL-3.0. В этом внутреннем ARM64-кандидате Kotlin wrapper перекомпилирован из проверенных исходников, без оригинальных Maven library/ffmpeg AAR, dormant zipapp и сетевого updater. Native Python, QuickJS, FFmpeg и зависимости пересобраны из закреплённых исходников Termux; [карта источников и SHA](licenses/arm64-runtime-inputs.json), [изменения wrapper](licenses/SELFBUILT-WRAPPER.md). Полная проверка физического Android и общий публичный source/signing gate ещё не завершены.
- [yt-dlp 2026.12.12](https://github.com/yt-dlp/yt-dlp/tree/2026.12.12) — Unlicense для кода проекта; официальный zipapp может содержать дополнительные зависимости с собственными лицензиями. Скачивается только закреплённый файл [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12) с проверкой SHA-256.
- AndroidX/Jetpack Compose/WorkManager — Apache-2.0, Kotlin — Apache-2.0.
- Gradle Wrapper — Apache-2.0, официальная дистрибуция закреплена по SHA-256.

Seal и YTDLnis оценивались как альтернативные GPLv3 приложения; код, название и графика этих приложений не заимствовались.

Подробная карта аудита и проверенные хеши первоначальных архивов: [licenses/native-sources.json](licenses/native-sources.json), [статус аудита](licenses/README.md). Публичная публикация до завершения соответствующего исходного комплекта не разрешена. Закрытый debug-кандидат не является стабильным релизом.
