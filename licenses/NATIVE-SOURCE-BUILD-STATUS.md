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
