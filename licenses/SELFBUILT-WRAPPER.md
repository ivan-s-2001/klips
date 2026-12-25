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


## Фактический результат внутреннего APK

CI [51795294185](https://github.com/ivan-s-2001/klips/actions/runs/51795294185), job 160125793117, исходный commit `0e6fb1241acec98081d28cda24a8079ebbc642ef`.
- Проверка owner-only draft inputs, wrapper source Git blob hashes, 34 source notice SHA and exact staging input recipe — SUCCESS.
- CI воспроизвёл те же шесть JNI SHA + 146 AArch64 native ELFs and 53 aliases.
- Gradle build SUCCESS in 3m18s: 14/14 unit tests, 0 failures/errors/skips; lintDebug passed; assembleDebug and assembleDebugAndroidTest succeeded. Инструментальные Android tests **не запускались**.
- Полный APK ZIP CRC, exact native JNI SHA, two nested ZIP CRC, pinned yt-dlp zipapp, no dormant raw zipapp, source wrapper DEX descriptors: SUCCESS. Native inventory only arm64-v8a with 7 entries (6 source-built runtime files + separately licensed AndroidX graphics path native library). All direct ELF LOAD alignments >= 16KB. Static 16KB is not real-device proof.
- Версия `app.falseheat.clips.arm64audit`, code 2, name `0.1.1-arm64-audit`. V2 debug signer SHA256 `0c77e31c83dee5034ad3d5966081c91db31e048d72b365eb324119b9955c9ade`. **Не постоянная подпись**.
- Internal draft id 497375649, asset 940891776, APK `Klips-arm64-audit-debug.apk` 74,020,654 bytes SHA256 `3efdf5488f0cb87e0587b550a0f601e6cc6304000376a88538e929b2697296a6`. Draft=true, all six asset SHA/size confirmed before/after upload. Owner-only URL: [черновик](https://github.com/ivan-s-2001/klips/releases/tag/untagged-85df48b3f7ca5fef7799).
- Independently downloaded actual APK via authenticated owner release, exact size/SHA match. Parsed APK v2 signing block, verified RSA PKCS1v1.5 SHA256 signature (algorithm 0x0103) and independently recomputed 73-chunk signed content digest from the received bytes; exact certificate SHA above. CRC, ABI, six exact staged native bytes and nested archives all verified again. No install or runtime run.
- Review asset `SELFBUILT-REVIEW.json` size1740 SHA256 `dfeda7742f070d81107e07913ffd6c948ae77e00aae48ed2f122fa0d400309d7`; `UNIT-TESTS.json` size100 SHA256 `5c224f68d2b8d22ed11ed1347f5b81781f69637876964696d2eaa37438b8cdf6`.

**Next gate:** actual ARM64 device runtime smoke/AV/Share/cancellation. No new CI launched pending device result. Separate package means this debug trial does not overwrite existing Klips; no stable signer, no SOURCE-COMPLETE, no public binary release. 

## Изменение в 0.1.8 — локальное объединение MP4
В адаптированный GPL-3.0-or-later wrapper добавлен fixed-argv метод `muxLocalMp4`: только соседние локальные cache файлы MOV/MP4, только file/pipe, без URL или произвольных параметров, map видео/звука, copy и faststart. Прежние самособранные native ELF, архивы, исходные рецепты и SHA бинарных файлов не менялись. Изменился только Kotlin wrapper SHA256: `f577c742bbbaf97ec1a9ce907f992a8d8e0c9233ed4a69aa2ce065760152c44f` (Git blob 8b81137e718b4992ad7c3d31a764dbde197145f8). Исходник идет в точном архиве приложения и остается GPL-3.0-or-later. Оригинальный upstream файл и его лицензия сохранены без изменений.
