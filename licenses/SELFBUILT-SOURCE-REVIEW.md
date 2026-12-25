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

## Точная проверка AndroidX graphics и Guava после получения фактического графа

Metadata-only [run 51799196726](https://github.com/ivan-s-2001/klips/actions/runs/51799196726), все шаги SUCCESS. Без сборки/подписи APK, скачиваем только первичные software artifacts. Native AAR был проверен во временном каталоге и удалён, не сохранён в новом source draft.

- Exact resolved coordinate `androidx.graphics:graphics-path:1.1.0`. Google Maven AAR 49094 bytes SHA256 `d031370d45ba4129a175fe9de913328a512b01a3c267e0eaf6b9b759f35842ae` совпадает с сохранённым actual debug graph. Внутренний `jni/arm64-v8a/libandroidx.graphics.path.so` byte-for-byte совпадает с APK и графом: `17ee8d0a8f3c2a7b7b2f0b4e1a93c09e4fbdd1c9bfb335fee238c2767c2c03c1`. POM exact graph SHA `5f190798b00fe8fd49887962f2f9b7aab4315491f9087d8935449399bedbd3de`, SCM official https://android.googlesource.com/platform/frameworks/support.
- Exact Google Maven [sources.jar](https://dl.google.com/dl/android/maven2/androidx/graphics/graphics-path/1.1.0/graphics-path-1.1.0-sources.jar) 16280 bytes SHA256 `18745465f8ec21337325b45682b2c5bd223413d756820faa27466aee42ee0790`, publisher checksum SHA1 `d7dc0ee95a9cbcb410583968fba43030a4cb93d0` verified. Contains seven files incl exact META-INF/androidx/graphics/graphics-path/LICENSE.txt; native C++ not included in Maven sources.jar.
- [Official 1.1.0 release notes](https://developer.android.com/jetpack/androidx/releases/graphics) link actual source change range ending commit `1c44f0be720ff16cd30357ad2375239bf97a1da8`. Physically fetched [official release module source archive](https://android.googlesource.com/platform/frameworks/support/+archive/1c44f0be720ff16cd30357ad2375239bf97a1da8/graphics/graphics-path.tar.gz) 31660 bytes SHA256 `810d76fd50a64b851545797ca5d8564f30844cb7ed199d9e9cb55dce7fecf4a0`, checked tar entries and native source/build contents: pathway.cpp, Conic.cpp/h, PathIterator.cpp/h, Path.h, CMakeLists.txt, libandroidx.graphics.path.map, math headers. This establishes published release module source availability and actual AAR native identity in the candidate; no independent AndroidX native recompilation or byte-identical source-build claim.
- `com.google.guava:listenablefuture:1.0`: actual POM SHA256 `53873caf26bc1ed8a567ea6c939ab2aaa3f47a5e32d5cade95ddf5080d23238a` exact graph, inherited parent `guava-parent:26.0-android`. Published [standalone sources.jar](https://repo.maven.apache.org/maven2/com/google/guava/listenablefuture/1.0/listenablefuture-1.0-sources.jar) verified official SHA1 `0be1234988ac73d61e52e35a912169b06020caa7`, 4021 bytes SHA256 `3d1bd8d4a39b293612a40e547ec51d9ce34fa638d7adeae83871cdbe2923b161`. Exact ListenableFuture.java extracted SHA256 `25e03c1f9be77fe9e7d324c80acca5579f3d3c318dfd04dc7cb6b94f7bf91808`, source contains Guava Authors Apache-2.0 license header.
- All source/notice and POM bytes preserved in owner-only draft id 497399487, asset 941022093 `graphics-java-source-review.tar.gz` 60778 bytes SHA256 `8a7f0317bbade8149e536e98cb52afda77832746269352909d1bb8fb3b5ad8aa`, manifest asset 941022215 `GRAPHICS-JAVA-SOURCE-REVIEW.json` 5541 bytes SHA256 `a1b32e7274440476299fad4368bc4cdc8e87db4728194f26f42bbac21877a9d4`. No public release.

Earlier unresolved AndroidX artifact identification/source availability and Guava standalone exact source are now resolved by this evidence; restrictions remain for actual final release variant, embedding notices, source package review and external distribution, permanent signing, actual ARM64 device runtime. `SOURCE-COMPLETE` remains absent.

## Подготовка встраиваемых уведомлений для следующей сборки

`gradle/runtime-notices.gradle` формирует per-variant generated assets из actual debugRuntimeClasspath/releaseRuntimeClasspath artifacts: JAR/AAR and nested classes/libs JAR, exact embedded license/NOTICE/AL2.0 etc bytes, stable filenames and exact SHA/size/coordinate index. Ничего не копирует из бинарной библиотеки кроме license/notice text; output only under build/generated, dependency version selection does not change. `scripts/verify-runtime-notice-assets.py` compares exact graph notice entries to actual generated assets or packaged APK; fails if an expected notice missing/modified. Static source supplement and upstream primary notices copied by existing `prepareLicenseAssets`. Existing internal ARM64 APK unchanged; this change awaits actual Android build and releaseRuntimeClasspath metadata validation. No public binary/distribution clearance.
