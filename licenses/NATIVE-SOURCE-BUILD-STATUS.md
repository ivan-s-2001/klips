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