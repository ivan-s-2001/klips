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
