# Проверка сборки движка ARM64 из исходников — 25.12.2026

Рабочий процесс [51783001598](https://github.com/ivan-s-2001/klips/actions/runs/51783001598), job 160086565646, коммит `f9f0445224c1192df0e132200b390ec0551bc1a5`.

## Подтверждено
- Linux/amd64, Docker official `ghcr.io/termux/package-builder@sha256:670ab362bcc1d35872370544e2df3d413fb227c9ac15bbb28caa88eb65938dd8`, image config `sha256:a7731a52faa34e99cc4b2cb9caff460e5d31d73e07a002ecd350ff7dd0627729`.
- Termux source commit `8ddd9a7fc8e06330545487d81bb7591cb40f1aa6` checkout успешно. В контейнере отсутствовал r28c; архив NDK с зафиксированной SHA из официального setup-android-sdk установлен успешно, `Pkg.Revision = 28.2.13676358` и clang проверены.
- Первая попытка дошла до Termux buildorder, остановилась: `ERROR: Package ffmpeg depends on non-existing package ""`. В pinned buildorder.py строка явно пустого TERMUX_PKG_BUILD_DEPENDS трактуется как зависимость с пустым именем. Исправление удаляет строку переменной целиком.
- Компиляция не началась; выходных пакетов и проверенных бинарников нет. Исправление требует нового запуска с тем же точным digest. Успех preflight не равен успешной сборке или соблюдению лицензий.

Рабочий процесс имеет только contents:read; исходники приложены read-only. Не публикуются APK, DEB, ключи подписи. SOURCE-COMPLETE не установлен.

## Второй запуск

[51783365566](https://github.com/ivan-s-2001/klips/actions/runs/51783365566), job 160087746483, commit `ea27731ccf3a4620d5a97a8fda0f48bebecd73d3`: pinned Docker/SDK повторно поднялись. Preflight остановился до компиляции из-за ошибочно удвоенного escape `\\\\n` в собственном regular expression, поэтому строка не была удалена. Исправление заменяет regex на однозначный splitlines + проверку ровно одной строки (без regex escape). Компиляция и APK всё ещё не проверены. Public binary не опубликован.

## Локальная проверка перед единственной следующей попыткой

Фактический checkout pinned Termux: Python 3.12.16; HEAD и содержимое исходного ffmpeg/build.sh + scripts/buildorder.py сверены с git show HEAD. Вызван точный исправленный Python transform, перехвачен только write_text для исключения изменения оригинального checkout. Затем bash -n на resulting recipe, реальный upstream buildorder.py с подстановкой изменённого рецепта (остальное читалось из исходного tree).

```text
Prepared narrow FFmpeg recipe; review git diff before building. Not a tested configuration.
ACTUAL PARSED DEPS: ['libandroid-glob', 'libandroid-stub', 'libbz2', 'liblzma', 'openssl', 'zlib']
ORDER ffmpeg 7 lines
libandroid-glob                packages/libandroid-glob
libandroid-stub                packages/libandroid-stub
libbz2                         packages/libbz2
liblzma                        packages/liblzma
ORDER python 33 lines
libandroid-support             packages/libandroid-support
ncurses                        packages/ncurses
readline                       packages/readline
gdbm                           packages/gdbm
ORDER quickjs 0 lines

ORDER python-pycryptodomex 41 lines
libandroid-support             packages/libandroid-support
ncurses                        packages/ncurses
readline                       packages/readline
gdbm                           packages/gdbm
ORDER ca-certificates 0 lines

PINNED-EXACT-RECIPE-SHA256 e8fea8e05bc270f4d71fafaaabfc5f17614083618878ada49b401e31ef9b10dc
NEW-RECIPE-SHA256 bfd77f56942b20590a84d726d2d1eb8e5cadd6df23c56910cde6bb94dc83a3bf
PASS: actual pinned recipe, actual transformation code, bash syntax, actual upstream dependency parser 5/5

```

Оригинальная/изменённая SHA дополнительно проверяются в CI. Это не результат нативной компиляции.

## Третий запуск, фактическая сборка ARM64

[51784049946](https://github.com/ivan-s-2001/klips/actions/runs/51784049946), job 160089951039, commit `3a4f811ab0bd2340d3c509e003a07287b5f6cbaa`. Preflight SUCCESS: точная оригинальная и изменённая SHA, pinned контейнер, NDK и buildorder 5/5 подтверждены. Компиляция начата (12:22:01 UTC) и дошла до успешной сборки следующих девяти пакетов; строки Termux `termux - build of '<package>' done` подтверждены в оригинальном журнале:

| Пакет | Версия / ревизия pinned recipe | Завершение UTC |
|---|---|---|
| libandroid-glob | 0.6-3 | 12:22:15 |
| libandroid-stub | 28c | 12:22:29 |
| libbz2 | 1.0.8-8 | 12:22:34 |
| liblzma | 5.8.1-1 | 12:22:53 |
| ca-certificates | 1:2025.09.09 | 12:22:55 |
| zlib | 1.3.1-1 | 12:22:58 |
| openssl | 1:3.5.2 | 12:25:10 |
| ffmpeg | 7.1.1-6 (собственный узкий recipe) | 12:28:23 |
| libandroid-support | 29-1 (первый version component) | 12:28:26 |

FFmpeg: оригинальный source archive `ffmpeg-7.1.1.tar.xz` SHA256 `733984395e0dbbe5c046abda2dc49a5544e7e0e1e2366bba849222ae9e3a03b1`; pinned Termux checks download before build; compile log also reports `License: GPL version 3 or later`. Termux source commit, narrow recipe transformation and both exact recipe hashes recorded above. Эта сборка подтверждает практически осуществимую пересборку собственного урезанного FFmpeg из связанных исходников и патчей, но не attestation старых поставляемых Maven AAR. Для будущего распространения конкретного бинарника необходимо сохранить соответствующий source bundle, патчи и build scripts, проверить packaging, native dependency closure и A/V. 
CA PEM source archive hash `f290e6acaf904a4121424ca3ebdd70652780707e28e8af999221786b86bb1975` уже сопоставлен с точным Mozilla certdata и converter (см. FINAL-EVIDENCE-REVIEW). Остальные архивы pinned рецепт сверил до сборки. 

**Блокирующая ошибка:** при старте Python сборщик начал ncurses 6.5.20240831 rev3, который в pinned recipe загружает дополнительные определения терминала, в частности foot 1.24.0, через `x11-packages/foot/build.sh`. 
```text
Wrong checksum for https://codeberg.org/dnkl/foot/archive/1.24.0.tar.gz
Expected: db2266f1a541662187ded46648a52feb0f8761b26ef7a8360bf3ac8315321bef
Actual:   e86cf92895f16bbd3f02c6bae706717790f5a7a686bc37182d715a3defe73349
```
Checksum protection сработала правильно. Не менять ожидаемую SHA из-за этого сбоя и не выключать проверку. Безопасный следующий путь: найти оригинальную архивную копию с точной ожидаемой SHA через авторитетный источник; либо явно разработать и проверить отдельный сокращённый ncurses recipe без необязательного foot-specific terminfo (новая контролируемая модификация рецепта, не обход контрольной суммы), проверить совместимость Python curses/readline и Android runtime. Для текущей задачи больше запусков не выполнялось.

Итог: 2/5 target packages завершились (FFmpeg и CA); Python, QuickJS, Cryptodome не завершены. Нет полного runtime, не собран AAR/APK, не выполнен AV runtime test. Все бинарные intermediate outputs остались временными, runner container удалён; контрольные суммы окончательного полного output не сформированы. SOURCE-COMPLETE отсутствует. Public APK, подпись, стабильный релиз и автообновление не утверждаются.


## Узкая ncurses-ветка: проверка источников до CI

Компонент foot в исходном pinned ncurses recipe — только дополнительная база терминалов terminfo: три соответствующих последних элемента VERSION/SRCURL/SHA256, копирование foot entry из базы и отдельное построение foot/foot-direct. Klips не терминал; Python curses и readline используют библиотечный ABI, а не конкретные описания foot. Точная core ncurses source snapshot, compile flags, shared lib/symlink install, остальные терминалы и их SHA256 сохранены. Новый рецепт намеренно не использует архив foot и не раздаёт его содержимое; это отдельная изменённая сборка, не принятие архива со сломанной суммой.

Проверено на реальном pinned Termux checkout: exact HEAD, git show authoritative recipe, выполнялся новый Python transform с перехватом лишь write_text. Проверены bash syntax, реальное исполнение shell recipe для получения 5 original и 4 candidate version/URL/hash slots, первые четыре идентичны; оригинальный upstream buildorder на фактическом checkout 4/4.

```text
Pinned ncurses recipe narrowed: foot terminfo only omitted. 339972e72e6043c4c76e48fdb8242a7c712cb9b3b7fe74cd3d669681c2639582
V ['6.5.20240831', '9.31', '0.42.2', '0.15.1'] removed 1.24.0
U ['https://github.com/ThomasDickey/ncurses-snapshots/archive/a480458efb0662531287f0c75116c0e91fe235cb.tar.gz', 'https://dist.schmorp.de/rxvt-unicode/Attic/rxvt-unicode-9.31.tar.bz2', 'https://github.com/kovidgoyal/kitty/releases/download/v0.42.2/kitty-0.42.2.tar.xz', 'https://github.com/alacritty/alacritty/archive/refs/tags/v0.15.1.tar.gz'] removed https://codeberg.org/dnkl/foot/archive/1.24.0.tar.gz
H ['ec6122c3b8ab930d1477a1dbfd90299e9f715555a98b6e6805d5ae1b0d72becd', 'aaa13fcbc149fe0f3f391f933279580f74a96fd312d6ed06b8ff03c2d46672e8', '719796b6f67f81d212e80a5dcd51ba84cff54e009f32a728108f6854f00306a1', 'b814e30c6271ae23158c66e0e2377c3600bb24041fa382a36e81be564eeb2e36'] removed db2266f1a541662187ded46648a52feb0f8761b26ef7a8360bf3ac8315321bef
Dependency declarations unchanged []
ORDER ncurses 0 lines
ORDER python 33 lines
ORDER quickjs 0 lines
ORDER python-pycryptodomex 41 lines
SOURCE RECIPE SHA fe2c23834f8bc0b6674e3f38af3cc9b47e7e0dcdbfb271c09870f9a5661a28bd
NARROW RECIPE SHA 339972e72e6043c4c76e48fdb8242a7c712cb9b3b7fe74cd3d669681c2639582
PASS: core ncurses intact; original first 4 archive URLs/versions/checksums byte identical; dependency-order 4/4.

```

CI повторно сверяет обе exact SHA, повторно проверяет buildorder и запускает QuickJS перед FFmpeg/CA и Python/Cryptodome. Бюджет 60 мин, обычный официальный pinned Docker. Уже скомпилированные в текущем запуске пакеты по возможности сохраняются в отдельный *внутренний черновик* (draft=true до и после uploads, SHA assets), не в публичный GitHub Actions artifact или опубликованный релиз. Даже при частичной сборке это не релиз, не пакет установки; source review/linkage/runtime verification still required.


## Четвёртый запуск: QuickJS/FFmpeg/CA собраны и сохранены для проверки

[51787901581](https://github.com/ivan-s-2001/klips/actions/runs/51787901581), job 160102216051, commit `919781301bc1aa823c4cfe417e997d8d33fe0f59`.
Preflight SUCCESS. Точная переработанная ncurses собирается без foot archive; защищённая проверка четырёх остальных sources прошла, `termux - build of 'ncurses' done` 13:00:53 UTC, затем readline успешно 13:01:05.

Всего 28 уникальных пакетов завершили source build согласно журналу:
```text
quickjs, libandroid-glob, libandroid-stub, libbz2, liblzma, ca-certificates,
zlib, openssl, ffmpeg, libandroid-support, ncurses, readline, gdbm,
libandroid-posix-semaphore, libcrypt, libexpat, libffi, tcl, libsqlite,
brotli, libpng, freetype, ttf-dejavu, fontconfig, xorg-util-macros,
xorgproto, libxau, libxdmcp
```

3/5 целевых пакетов: QuickJS 1:20250426-1 (12:54:17 UTC), FFmpeg 7.1.1-6 (13:00:05), CA 1:2025.09.09 (13:00:06, также dependency build ранее). Python и Cryptodome не завершены.

Внутренний черновик с упакованными завершёнными прямыми target DEB и evidence создан и проверен API до и после upload: draft id `497331968`, asset id `940669235`, `klips-native-arm64-source-review.tar.gz`, bytes 11722745, SHA256 `361bfecd9ff8e978c34642c4d51e8eb471a6b092c2401d60806cdf66e04c625e`. **Не публиковать.** Вложенные данные (dpkg-deb metadata + contents validated):
| Package | SHA256 |
|---|---|
| ca-certificates-java_1:2025.09.09_all.deb | 846cbc7bd637cca8977d667afa4490500eed8eed4bb7c1effab509589533815d |
| ca-certificates_1:2025.09.09_all.deb | 8c0e2e3f5ddd66088948c9123f07bd76f3967f7b75ad4ade74260ee8ef297d34 |
| ffmpeg_7.1.1-6_aarch64.deb | fe39b9238eea413865029189954b03aebf5614dc4fd719aa617159f0d6fa7ce9 |
| quickjs_1:20250426-1_aarch64.deb | 94d4a1ebf8af077e7de2386bee0362305f499a38ed771f4e32850748e25a2f35 |

Recipe patch SHA256 `a80bf1ef26af003e97ce5bb146a28bbe79465bfd2b6b364104f2be4e0bd2b193`; архив содержит этот diff, source commit, pinned builder digest, NDK properties, build log, verified package hashes/inventory and INTERNAL REVIEW warning. Подпакеты зависимостей собраны, но `-F` не передал свой output directory в child processes: в этом архиве 4 DEB, а не все 28 пакетов. Не является полной dependency closure. На следующем запуске нужно собирать и включать стандартный Termux output directory для dependency DEB (после подтверждения точного пути), но только в internal draft.

**Новый конкретный blocker:** Python 3.12.11 pinned recipe имеет build dependency tk, требует `_tkinter` (включая tk/libx11/xcb dependencies). Сборка дошла до xcb-proto 1.17.0, исходный архив успешно загружен, затем:
```text
checking whether python3.12 version is >= 2.5... no
configure: error: Python interpreter is too old
```
Это не checksum mismatch, configure recipe явно задаёт `PYTHON=python${TERMUX_PYTHON_VERSION}` = python3.12. Pinned upstream setup-ubuntu предполагает Ubuntu 24.04 и python3.12-venv, а новый официальный builder digest из более поздней эпохи был проверен только на python3 (не python3.12). Пока не доказано, отсутствует ли интерпретатор вообще, выбирается несовместимый или ломается version probe.

Минимальный следующий путь: fail-closed preflight реального `command -v python3.12; python3.12 -c "import sys; assert sys.version_info[:2] == (3,12)"`, отдельно `/usr/bin/python3.12` (Termux crossenv применяет абсолютный путь), venv и host development features. Если точного интерпретатора нет, использовать pinned CPython 3.12.11 source SHA `c30bb24b7f1e9a19b11b55a546434f74e739bb4c271a3e3a80ff4380d49f7adb` для локального host build из проверенных исходников; venv/pip/host stdlib modules проверяются до target compile. Без подмены версий, без отключения integrity checks. Альтернатива для headless Klips — отдельный проверяемый CPython recipe без Tk GUI, явно отключающий только _tkinter и изменяющий список ожидаемых модулей; это не implemented/verified. Приоритет — сохранить полный Python recipe если возможно.

Не запущено новых CI, ничего не опубликовано, нет полностью собранного runtime/AAR/APK, SOURCE-COMPLETE отсутствует. Отдельно: secure signing по-прежнему должен быть завершён владельцем.


## Headless CPython: точное обоснование и локальная проверка

1. Исследовано содержимое фактического поставляемого Maven library AAR 0.18.1 (ранее SHA проверен). Реальные Python архивы arm64-v8a, armeabi-v7a и x86_64 не содержат _tkinter.so, tkinter, libtk/libtcl, turtle.py. Exact archive hashes: arm64 `7edecb6c9bd3a94456168d44911d8aea9f917bedef90c320a29500d92ac3eb62`, armv7 `4d860f1434442c69f128279705806916def2b323d1b43b7fa6ada7dfab0a0571`, x86_64 `27caa316e09681ada860fdb6b35c1914e541e266e674141361758ac127fe2f15`.
2. Проверен точный app-pinned yt-dlp zipapp (версия 2026.12.12, SHA `64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf`). AST всех 1047 Python modules: **0 imports _tkinter/tkinter/turtle/idlelib**. Это только загрузка открытого software zipapp, не пользовательское видео. Android native UI не использует Python GUI.
3. Официальный Python source `Python-3.12.11.tar.xz` реально получен и проверен SHA `c30bb24b7f1e9a19b11b55a546434f74e739bb4c271a3e3a80ff4380d49f7adb` (20,525,812 bytes); точный generated configure содержит `if test "$py_cv_module__tkinter" != "n/a"` и затем `MODULE__TKINTER_STATE`. Поэтому заранее устанавливаем `py_cv_module__tkinter=n/a` (не подмена configure version check).
4. Изменяем только pinned Termux Python recipe: удалить optional desktop Tk build dependency и suggestion, исключить GUI files, заменить post-massage check (6 required compiled extension checks intact; assert unexpected _tkinter absent). Исключаем ARM64 python-tkinter subpackage и не используемый fetchmail desktop GUI subpackage (у глобального dependency parser есть зависимость второго от первого). Остальные core source flags/checksums and dependencies остаются. Tcl остаётся только build dependency SQLite, это не Tk runtime.
5. Локальный реальный pinned checkout; exact recipes verified against git show; точный script transform executed with only write_text intercepted; bash -n; actual Termux dependency parser buildorder:
```text
packages/python/build.sh c68badf9283311d4028c85fc4f614a09d50076b019be64cb8483ba4312dfc011
packages/python/python-tkinter.subpackage.sh 30afcf7bb608cb647823a67c100f5477c7a9667c3db3665ef381cc660d42a777
packages/fetchmail/fetchmailconf.subpackage.sh f65c77afde4865cf92b0f14b72e92821405830c276bc435ddaa493a9dc1e447f
python original 33 ['libandroid-support', 'ncurses', 'readline', 'gdbm', 'libandroid-posix-semaphore', 'libbz2', 'ca-certificates', 'zlib', 'openssl', 'libcrypt', 'libexpat', 'libffi', 'liblzma', 'tcl', 'libsqlite', 'brotli', 'libpng', 'freetype', 'ttf-dejavu', 'fontconfig', 'xorg-util-macros', 'xorgproto', 'libxau', 'libxdmcp', 'xcb-proto', 'libxcb', 'xtrans', 'libx11', 'libxrender', 'libxft', 'libxext', 'libxss', 'tk']
python headless 15 ['libandroid-support', 'ncurses', 'readline', 'gdbm', 'libandroid-posix-semaphore', 'libbz2', 'ca-certificates', 'zlib', 'openssl', 'libcrypt', 'libexpat', 'libffi', 'liblzma', 'tcl', 'libsqlite']
python-pycryptodomex original 41 ['libandroid-support', 'ncurses', 'readline', 'gdbm', 'libandroid-posix-semaphore', 'libbz2', 'ca-certificates', 'zlib', 'openssl', 'libcrypt', 'libexpat', 'libffi', 'liblzma', 'tcl', 'libsqlite', 'brotli', 'libpng', 'freetype', 'ttf-dejavu', 'fontconfig', 'xorg-util-macros', 'xorgproto', 'libxau', 'libxdmcp', 'xcb-proto', 'libxcb', 'xtrans', 'libx11', 'libxrender', 'libxft', 'libxext', 'libxss', 'tk', 'python', 'make', 'libiconv', 'pcre2', 'resolv-conf', 'glib', 'pkg-config', 'python-pip']
python-pycryptodomex headless 23 ['libandroid-support', 'ncurses', 'readline', 'gdbm', 'libandroid-posix-semaphore', 'libbz2', 'ca-certificates', 'zlib', 'openssl', 'libcrypt', 'libexpat', 'libffi', 'liblzma', 'tcl', 'libsqlite', 'python', 'make', 'libiconv', 'pcre2', 'resolv-conf', 'glib', 'pkg-config', 'python-pip']
Tcl remains as SQLite build tool only (upstream libsqlite recipe build-dependency).
PASS: core source/module checks maintained; actual buildorder excludes Tk/X11 chain in both targets.

```
Original Python SHA `6ce511572bdeb84a16abc2bcc470d2ff0f0a2ce4e6eb03590b50462ab030da6c`, Tk subrecipe SHA `f993701621aa807a73fb8e62ae4660fadc366648d3ec26efc5f5c51b9cac0c8b`, unused fetchmailconf subrecipe SHA `a574e17dbe4ada9cbbfbe6ff59f99e23d56fcae8dad247cbd3f847f05fe369bb`. Modified hashes above verified in CI. No source integrity check disabled.
6. Host Python 3.12 remains required for CPython cross-build and crossenv. In pinned official immutable Docker verify /usr/bin/python3.12 + required stdlib and real venv. If missing build **host tool only** using the same exact CPython source tar SHA and verified source; never overwrite existing host interpreter; host binaries not shipped. Validate Python 3.12 imports and venv before compiling target. 
7. Focused workflow only CPython+Cryptodome and their dependencies (FFmpeg and QuickJS already preserved in previous draft). Export recursive TERMUX_OUTPUT_DIR and copy default output fallback into new internal draft with de-duplication, require both draft flag and SHA before/after. No public binary artifacts, no APK, no signer. 60 min bounded source compilation, no public release.


## Пятый запуск — CPython / Cryptodome SUCCESS

[51790312148](https://github.com/ivan-s-2001/klips/actions/runs/51790312148), job 160109899867, commit `309ea6f3dcdba10b034dfddef5c4bca86e906a31`: preflight, actual build, проверка 2/2 Python/Cryptodome target DEBs и 6/6 обяз. модуля, no Tk, verified internal draft preservation — все шаги SUCCESS. Доказательство из фактического downloaded archive: host Python 3.12.11; 24 уникальных source targets (core/dependency recipes) completed. 
Draft id 497350584 asset 940760327, `klips-python-arm64-source-review.tar.gz` 51,150,534B SHA256 `5161e2d0f48c88b387a991b7e7e6822ee0274128c0e73ab04bd7e7d74c527675`, draft=true. Реальный архив скачан из owner-only страницы и SHA/size совпали. В нём 51 DEB (including static/build-only/host-cross packages); сборочный patch SHA `d754024b3c51ce8dd48ad0ed464bb521f621864a14ec5d3a0493635660677844`.
Дополнительно первый внутренний draft (FFmpeg/QuickJS/CA) скачан, 11,722,745B SHA256 `361bfecd9ff8e978c34642c4d51e8eb471a6b092c2401d60806cdf66e04c625e`, 4 DEBs. 
Итог из двух verified source builds: 5/5 целевых пакетов. **НЕ** готовый Android runtime: см. конкретный closure ниже.

### Фактический ELF closure

Проверены внутренние SHA256 всех DEBs и архивов; `readelf -h -lW -d` на содержимом каждого ELF. Roots: 4 executables (Python/QuickJS/FFmpeg/FFprobe), все Python dynamic stdlib extensions, Cryptodome native modules и OpenSSL providers. Результат 120 roots, recursive closure 145 AArch64 ELFs из 18 runtime package providers, 0 ambiguous SONAMEs, все PT_LOAD ≥ 16KB. 14 host x86_64 files from glib-cross excluded; static/build tools excluded. Единственный missing non-system DT_NEEDED: `libandroid-glob.so` ← `lib/libavformat.so.61.7.100`. Android platform libraries `libandroid.so` / `libmediandk.so` и другие NDK system libs используются на телефоне; Termux host stub не должен входить в Android app.

Нужна только узкая сборка libandroid-glob 0.6-3; upstream рецепт целиком source-in-tree, BSD 3-Clause, pinned Termux tree object `2492d7d80a52d5f93c38a2ceb0d3be5a133a509e`. Source bytes verified via git show: 
```text
LICENSE 5bc2d38d50f282548a27f7dd8b3ac8f3ac696ba501aaacd2bba821b15b018dac
build.sh d21990594578e13a1b792508e023c9b385fd837c7f2ac0b851ada50a5c953132
glob.c d9c04df55f97bdc5335c3b76224b47a2b20ccef27c73103208f8074320aba014
glob.h ff4512c530aea288693f5be17e98c77faf7f449ea439df46164ad34aab197122
```
Only this missing runtime package is rebuilt; source and resulting DEB saved in new internal draft. No other ABI/Android build, no public artifact or signer. Static ELF alignment is not runtime test.


## Шестой запуск и финальный ARM64 staging

[51793062244](https://github.com/ivan-s-2001/klips/actions/runs/51793062244), job 160118679986, commit `3fc7bc42625a53c6ccef030514c26bebf6267687`: узкий source build libandroid-glob 0.6-3 SUCCESS, только необходимая библиотека. DEB SHA `3ade3c0c37f269d437b7bb728512b420a7cb0e9907f7bbe2a793d8c61e7f63f6`. Source tar SHA `eb78190f3d71b07c8d98bfc032a63e30aec9e9a767d59abdaff834a0100033ec`. Draft id 497358836 asset 940803313 bytes 24853 SHA `5db6d5a485f64999573e02f2fd0534d6f88567d60024c3124ce1535084a74d00`, verified draft=true before/after upload. Actual asset downloaded, SHA/length matches; no public binaries.

Нативный staging действительно собран локально из трёх exact internal bundles (FFmpeg+QuickJS, CPython+Cryptodome, glob), selected 20 DEB packages incl CA. `scripts/stage-arm64-runtime.py` / `licenses/arm64-runtime-inputs.json` pin exact package/input SHA and source/notice maps. Нет старых prebuilt runtime AAR, никакой host tool/glib-cross/static/Tk/Termux system stub в staging; Mutagen from pinned source checkout. Exact source-only evidence: `licenses/arm64-stage-review.json`. Две независимые локальные упаковки: 6 итоговых JNI bytes/SHA/size и весь initial runtime report идентичны; ZIP CRC проверены; независимый post-staging verifier проверил 146 exact ELFs SHA/ABI/DT_NEEDED, все PT_LOAD ≥16K, 53 safe relative symlinks, 3093 regular ZIP files. 120 roots, closure 146, 19 provider packages + CA, 0 unresolved or ambiguous libraries. Used system libs only libandroid/libc/libdl/libm/libmediandk. Static review is not device compatibility.
```text
ROOTS 120 CLOSURE 146 PROVIDERS ['ffmpeg', 'gdbm', 'libandroid-glob', 'libandroid-posix-semaphore', 'libandroid-support', 'libbz2', 'libcrypt', 'libexpat', 'libffi', 'liblzma', 'libsqlite', 'ncurses', 'ncurses-ui-libs', 'openssl', 'python', 'python-pycryptodomex', 'quickjs', 'readline', 'zlib'] MISSING {} SYSTEM ['libandroid.so', 'libc.so', 'libdl.so', 'libm.so', 'libmediandk.so']
{
  "status": "arm64-native-staging-only",
  "roots": 120,
  "elfCount": 146,
  "jni": {
    "libffmpeg.so": {
      "size": 315808,
      "sha256": "cbcc358ab11f6237bfaa44a39f70d0b0ad9e73c9cc6fc2227776cf692da55949"
    },
    "libffmpeg.zip.so": {
      "size": 10220039,
      "sha256": "bb454f3a9b25e9c49003324d74002bb117703f0522495721b2e760fb7aec0582"
    },
    "libffprobe.so": {
      "size": 232352,
      "sha256": "42ebb3774441c725cbc517af9da079bad7a141fbc1cb2b8049bb3b88fdaa8a24"
    },
    "libpython.so": {
      "size": 4384,
      "sha256": "58ba29cfc5a6d88281c07b2b480fb1d8cce1b78f280b002347f792cfd9cf5901"
    },
    "libpython.zip.so": {
      "size": 26429539,
      "sha256": "17c099ea863d65039ac7046f8bd6aa0750beca3a7cfd3f15994a908eeed82175"
    },
    "libqjs.so": {
      "size": 916104,
      "sha256": "a0fe160a8cd76eec34132f945664856e96687d701e3b1ff28dff44ea1fad13bc"
    }
  },
  "zipEntryCounts": {
    "python": 3121,
    "ffmpeg": 25
  },
  "systemLibrariesUsed": [
    "libandroid.so",
    "libc.so",
    "libdl.so",
    "libm.so",
    "libmediandk.so"
  ],
  "publicReleaseAllowed": false
}
DETERMINISTIC STAGING: six file SHA/size and entire report identical

```

Source review: 20 selected packages + Mutagen mapped; original primary archive bundle 67/67 verified, plus newly verified wcwidth archive and Readline patch now preserved in source repo with exact SHA, three build-only terminal source archives exact hashes (not shipped). Actual license notices from DEBs and source archives committed to `licenses/arm64-runtime-notices/`; CA exact Mozilla certdata + converter + MPL2 previously preserved, ncurses-ui-libs covered by parent ncurses source and notice. Java source/notice and whole-app packaging gate remains. Do not mark SOURCE-COMPLETE or publish.
```text
['wcwidth-v4', 12096, '08489e00f797ffb3b71f9c1894c83e5ebe12c90a2ee0e1f9dc7c6eb29a2ff1a8', True]
['readline-patch-001', 1846, '21f0a03106dbe697337cd25c70eb0edbaa2bdb6d595b45f83285cdd35bac84de', True]
['rxvt-terminfo', 880148, 'aaa13fcbc149fe0f3f391f933279580f74a96fd312d6ed06b8ff03c2d46672e8', True]
['kitty-terminfo', 12534304, '719796b6f67f81d212e80a5dcd51ba84cff54e009f32a728108f6854f00306a1', True]
['alacritty-terminfo', 1644635, 'b814e30c6271ae23158c66e0e2377c3600bb24041fa382a36e81be564eeb2e36', True]

```
Primary notice extraction evidence:
```text
('ffmpeg', 11019500, [('ffmpeg-7.1.1/COPYING.LGPLv2.1', 'b634ab5640e258563c536e658cad87080553df6f34f62269a21d554844e58bfe'), ('ffmpeg-7.1.1/COPYING.GPLv2', '8177f97513213526df2cf6184d8ff986c675afb514d4e68a404010521b880643'), ('ffmpeg-7.1.1/COPYING.LGPLv3', 'da7eabb7bafdf7d3ae5e9f223aa5bdc1eece45ac569dc21b3b037520b4464768'), ('ffmpeg-7.1.1/COPYING.GPLv3', '8ceb4b9ee5adedde47b31e975c1d90c73ad27b6b165a1dcd80c7c545eb65b903'), ('ffmpeg-7.1.1/LICENSE.md', 'cb48bf09a11f5fb576cddb0431c8f5ed0a60157a9ec942adffc13907cbe083f2')])
('gdbm', 1226591, [('gdbm-1.26/AUTHORS', '8cde0336b91402a25f82602d618612565ee171ecb7e7528f60a00782eba5511b'), ('gdbm-1.26/COPYING', '690d762f2e8e149ab1e2d6a409a3853b6151a2533b2382fae549a176d6bedecf')])
('readline', 3419642, [('readline-8.3/COPYING', '8ceb4b9ee5adedde47b31e975c1d90c73ad27b6b165a1dcd80c7c545eb65b903')])
('openssl', 53180161, [('openssl-3.5.2/AUTHORS.md', 'b9f638dfc06b59c2d3b808186c3b30f713805a5db390f5b77b1703ac58acb83e'), ('openssl-3.5.2/LICENSE.txt', '7d5450cb2d142651b8afa315b5f238efc805dad827d91ba367d8516bc9d49e7a')])
('libsqlite', 14393367, [('sqlite-src-3500400/LICENSE.md', 'a7a58d6022c090c528e3167026167b3141d682efc6a3c188b473ba59f1788fc7'), ('sqlite-src-3500400/src/sqlite.h.in', 'fa47420dea3f449c6d03f9189289b3fa3f026bbc1c982bb9589c973f16f58f16')])

```

Next integration: source-recompile pinned GPL wrapper without old JNI or dormant yt-dlp zipapp. Stage native-only ARM64 JNI (six files) and verify exact post-build bytes. Reuse Android app's verified pinned yt-dlp asset, hash-based extraction and relocated OpenSSL config/modules. Build isolated INTERNAL debug APK first; no public release, no stable signer. Real ARM64 runtime test on physical ARM64 device or supported host emulator with actual arm64 ABI/KVM readiness; x86_64 self-built runtime tests may verify same source behaviour but do not prove physical ARM64. 
