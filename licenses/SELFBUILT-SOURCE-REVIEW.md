# Проверка исходников конкретной ARM64-сборки Клипс

Внутренний APK `0e6fb1241acec98081d28cda24a8079ebbc642ef`, SHA256 `3efdf5488f0cb87e0587b550a0f601e6cc6304000376a88538e929b2697296a6` (74 020 654 bytes; debug, не релиз). Оригинальный upstream Maven native AAR отсутствует. Источники конкретной сборки собраны отдельно, только source evidence, не подтверждение права публичной публикации.

- Source-only run [51797131905](https://github.com/ivan-s-2001/klips/actions/runs/51797131905), успешен: **21/21** exact source archive SHA256; **7** exact Git source trees, в том числе release tag и release git-head yt-dlp; **3/3** actual source recipe patches apply-check, **34/34** native source notice SHA. Source tar собран дважды идентично по байтам. Закрытый draft id 497386817, asset 940954426: `klips-arm64-corresponding-source-review.tar.gz`, 168 300 455 bytes, SHA256 `bd41ca24db906e6e387d9df2fa7fc29765e0eaa365a813fc20c18e6fdd452236`. `SOURCE-MANIFEST.json` SHA256 `28c01c0b76041af88337e9b8f3ee302703b6ab821a18a599a5cfdaea58c00d13`. Не содержит APK/DEB.
- Фактический embedded yt-dlp 2026.12.12 zipapp SHA256 `64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf`. Release tag `86991dfea6bcfd83eb25c29579026f60460aed13`: 1041 из 1042 Python files byte-identical; единственный отсутствующий исходный файл — generated lazy_extractors.py. RELEASE_GIT_HEAD `0a046790f7f0bbf3b8e8e5d518ed3e1d4f7beb2e`: 1040 byte-identical, generated version.py отличается, generated lazy_extractors.py отсутствует. Все фактические текстовые constituents zipapp сохранены без запуска, both source trees retained.
- Source-only Java graph exact candidate debugRuntimeClasspath: 116 components, 116 POM, 115 direct POM licenses, 76 runtime artifacts, 58 embedded notices, zero resolution errors. Никаких старых youtubedl-android Maven AAR. `JAVA-RUNTIME-GRAPH.json` SHA256 `c907177984f578d75107249ca21a824f57ee8b47aaa3d8f5e952270319025f6b`. Важно: **58 notice files сохранены в исходном закрытом комплекте, не автоматически добавлены в уже собранный APK**. Для будущего release надо включить их в assets/лицензионную страницу, учитывая exclusion META-INF/LICENSE/NOTICE в Gradle packaging.

## 19 ранее отмеченных Java компонентов

12 AndroidX модулей: у всех точный разрешённый POM объявляет Apache-2.0, но artifact inventory не нашёл embedded notice. Официальный [AndroidX LICENSE.txt](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt) сохранён как upstream стандартный license text, **не как утверждение идентичности release source tree**. Точный первичный источник для каждого модуля — [AndroidX support repository](https://android.googlesource.com/platform/frameworks/support/), Google Maven published coordinate/source artifacts. Не найден корневой NOTICE.txt на указанной ветке, это не означает, что во всех версиях модулей отсутствовали module-specific notices.
- `androidx.annotation:annotation-experimental:1.4.1`
- `androidx.arch.core:core-common:2.2.0`
- `androidx.arch.core:core-runtime:2.2.0`
- `androidx.autofill:autofill:1.0.0`
- `androidx.concurrent:concurrent-futures-ktx:1.1.0`
- `androidx.concurrent:concurrent-futures:1.1.0`
- `androidx.customview:customview-poolingcontainer:1.0.0`
- `androidx.interpolator:interpolator:1.0.0`
- `androidx.startup:startup-runtime:1.1.1`
- `androidx.tracing:tracing-ktx:1.2.0`
- `androidx.tracing:tracing:1.2.0`
- `androidx.versionedparcelable:versionedparcelable:1.1.1`

Другие 6 компонентов с direct Apache-2.0 POM, exact release tag licenses/NOTICE:
- `org.jetbrains.kotlin:kotlin-stdlib:2.4.21`
- `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`
- `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0`
- `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.7.3`
- `org.jetbrains:annotations:23.0.0`
- `org.jspecify:jspecify:1.0.0`

`com.google.guava:listenablefuture:1.0`: прямой POM не повторяет лицензию, потому что наследует её. [Maven Central published POM](https://central.sonatype.com/artifact/com.google.guava/listenablefuture/1.0) показывает parent `guava-parent:26.0-android`, published license Apache-2.0, artifact содержит только Guava ListenableFuture. В приложении нужна атрибуция Guava Authors. Сохранены [Guava v26.0 parent POM](https://github.com/google/guava/blob/v26.0/pom.xml), [LICENSE](https://github.com/google/guava/blob/v26.0/COPYING) и [Android source interface with Apache-2.0 header](https://github.com/google/guava/blob/v26.0/android/guava/src/com/google/common/util/concurrent/ListenableFuture.java). Это evidence лицензии, не утверждение байт-идентичности standalone sources.jar (Maven direct download сейчас timed out).

## EJS точные constituents, источники и notices

Pinned source EJS 0.9.0 `5af8de3bb853104ef77f0718d3f08cd75e7735f6`. Upstream [README](https://github.com/yt-dlp/ejs/blob/5af8de3bb853104ef77f0718d3f08cd75e7735f6/README.md) и [package.json](https://github.com/yt-dlp/ejs/blob/5af8de3bb853104ef77f0718d3f08cd75e7735f6/package.json) подтверждают: Unlicense + astring 1.9.0 (MIT) + meriyah 7.4.2 (ISC). Actual shipped lib.min.js already has full MIT/ISC notice; source archives exact for all three and lockfiles retained in source-only bundle. Standalone exact license texts additionally saved here. Bundler esbuild 0.28.2, locked dependency set and [hatch_build.py](https://github.com/yt-dlp/ejs/blob/5af8de3bb853104ef77f0718d3f08cd75e7735f6/hatch_build.py) included in source tree. No need to fetch test player JS or protected media for license review. No byte-for-byte rebuild of generated minified JS performed; do not claim that. Unlicense/MIT/ISC notices and source availability are reviewed separately from reproducible-binary proof.

## Remaining exact gates

- `libandroidx.graphics.path.so` arm64 APK SHA256 `17ee8d0a8f3c2a7b7b2f0b4e1a93c09e4fbdd1c9bfb335fee238c2767c2c03c1`. Native UI dependency, not source-built downloader package. [Official graphics-path release](https://developer.android.com/jetpack/androidx/releases/graphics) and [native source/build script](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/graphics/graphics-path) exist under Apache-2.0; exact resolved artifact coordinate/hash must be retrieved from candidate Java graph before mapping to release-specific native source. No claim exact source attestation yet.
- Include all actual candidate Java artifact embedded notices (58) and supplemental source license texts in stable APK/license inventory; validate exact **releaseRuntimeClasspath** and resulting APK after final source integration. Debug graph may include test/debug-only artifacts not shipped in release. For source distribution review preserve exact linked runtime source links and required notices; additionally inspect optional third-party module notices. No blanket legal attestation.
- No physical ARM64 runtime test yet; x86 source-built Android emulator is independent compatibility evidence only.
- Permanent owner signing + final installer/update chain and corresponding-source availability required. `SOURCE-COMPLETE` remains absent. `publicReleaseAllowed=false`. No release publication.
