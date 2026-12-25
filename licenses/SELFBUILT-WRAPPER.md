# Внутренняя ARM64 сборка Клипс из исходников

**Статус:** закрытая debug-проверка. Не стабильный релиз и не автоматическое обновление. Отдельный package ID `app.falseheat.clips.arm64audit`, ARM64-only; не перезаписывает предыдущий debug или основной app.

## Источники wrapper

GPL-3.0: [yausername/youtubedl-android pinned commit d725d5c](https://github.com/yausername/youtubedl-android/tree/d725d5c9a18c3a99a13ee0308bf78275dc310760); оригинальный GPL license сохранён в `selfbuilt-wrapper-original/LICENSE`. Шесть исходных Kotlin файлов скопированы без изменений, их exact Git object SHA проверены против pinned commit. `YoutubeDL.kt` модифицирован; оригинальная точная версия сохранена в `selfbuilt-wrapper-original/YoutubeDL.kt.txt`, новый код рядом с исходными классами. `scripts/check-selfbuilt-wrapper.py` фиксирует exact Git blob hashes + SHA изменённых файлов/layout.

Изменения:
- удалены Maven binary AAR dependency, оригинальный dormant raw zipapp, online updater, неиспользуемые getInfo/version wrapper API. Сохраняются вызовы Klips execute/request/progress/response/cancel.
- Только проверенная native source staging: шесть файлов JNI для arm64-v8a, берутся из трёх закрытых SHA-pinned bundles и exact Mutagen source. Подробнее `arm64-runtime-inputs.json`, `arm64-stage-review.json`. Старые native AAR и host libraries не входят.
- Приложение само проверяет SHA executable и вложенных native ZIP, использует content-hash-specific temp/atomic extraction, 250 MiB bound, 10k entries, traversal/duplicates/safe verified symlinks. Нет смешивания с предыдущей распакованной библиотекой.
- Python home, TLS cert, relocated OPENSSL_CONF и OPENSSL_MODULES, LD_LIBRARY_PATH, disabled user site path; используется тот же app-pinned yt-dlp zipapp SHA и никакой автоматической загрузки неопределённой версии.
- ProcessBuilder передаёт аргументы напрямую; удалён неработающий shell pstree/kill с UUID вместо PID. Parent process cancellation remains, lifecycle/child cancellation must be verified on actual runtime. Прежние URL/access limits, MediaStore, share flow и UI не переписывались.

## Воспроизведение

Скачать **только авторизованные внутренние** source-build inputs в соответствии с `licenses/arm64-runtime-inputs.json`, checkout точного Mutagen. Выполнить `scripts/stage-arm64-runtime.py` и `scripts/verify-staged-arm64-runtime.py`; шесть SHA должны совпасть с `arm64-stage-review.json`. Затем `KLIPS_SELFBUILT_RUNTIME_DIR=<staging>` и Gradle debug build. Android lint/unit tests и компиляция instrumentation tests не являются Android execution test. APK проверяется на точную ARM64 native inventory, pinned yt-dlp asset, source-recompiled classes, ZIP CRC/ELF alignment, version и debug signature. Только PRIVATE GitHub draft, не Actions artifact.

## Runtime test до выпуска

1. Реальный ARM64 Android: авторизованное физическое устройство или arm64 emulator на ARM host с проверенным KVM/SDK, boot health и ARM64 ABI. Не выдавать x86 translation за ARM64 physical test.
2. Runtime version + Python stdlib modules/SSL, QuickJS, FFmpeg encoders/decoders; автономные progressive MP4 и separate DASH video/audio synthetic files, MediaExtractor обе дорожки, Share URI grant + return to source, cancellation while FFmpeg is active, foreground/background/permission and failed link UX.
3. Реальный 16KB page size smoke при наличии устройства. Static PT_LOAD alignment alone insufficient. 
4. Stable same-package update/migration with owner permanent signer; currently debug candidate distinct package/signature. Public source/notice and signing gate remains blocked until complete app artifact audit.
