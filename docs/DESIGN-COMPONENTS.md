# Единая дизайн-система Клипса

Источник: OpenMemeBand commit cee9eec048529736d842c415d21ecf5612049f84;
MIT для производных UI-компонентов, SIL OFL 1.1 для неизменённых TTF.
Клипс остаётся самостоятельным Android-приложением: нет медицинской логики,
внешних зависимостей от OpenMemeBand, изменений native runtime/queue/notifications.

- `KlipsDesign.kt`: общие семантические light/dark palette, Nunito для
  интерфейса и Bricolage Grotesque для чисел/длительности; 30/800 root, 22/800
  pushed, 26/800 sheet, 16/800 card, 15/800 row, 13/600 meta.
- `KlipsComponents.kt`: hero36, tile32, group28, banner24, inner20,
  small16, sheet32; 16dp gutter, 12dp rhythm, 48dp touch targets.
  Root/pushed adaptive headers, pill action, borderless choice, filled fields,
  groups and adaptive trailing action. Не копировать стили по экранам.
- Галерея остаётся центром приложения: реальные thumbnail/aspect ratios,
  легкие media overlays, поиск и сортировка, native player, protected delete.
  Добавление ссылки в root header, не FAB поверх duration badges.
- Загрузки, незавершённые отправки, обновления, настройки и full-screen
  fallback share use same roles. Video player alone stays black with
  readable scrim for overlay controls.
- При 1.3x+ шрифте на узком экране header/actions stack, gallery switches
  to larger tiles, primary buttons use min height not fixed height.
  Нет обводок на cards/chips; focused field retains blue indicator.
- APK embeds MIT and OFL in license assets and open-source license dialog.
  Font exact git blobs: Nunito 2ec1f4b0676c83ef33049db87b311171699e9192,
  Bricolage 9a4ca271ff84357bb8f8830ce71b85ea3571f731.

Проверки до релиза: default/large font, narrow 320dp, portrait/landscape,
light/dark real screenshots with synthetic fixtures; search, sort, add,
cancel, delete protection, player/share, settings/license, navigation.

- Источник видео: маленький оригинальный логотип в левом верхнем углу
  thumbnail, без текстового дублирования; длительность справа внизу.
  Строгий локальный URI parser + matching stored platform, неизвестный
  источник не маркируется. TalkBack читает «Источник: ...».

- Поле и лист добавления имеют явное закрытие (48dp), выбор сортировки
  применяется реальным нажатием пункта, никаких системных Back из ассетов.
- Исправлена фактическая гонка progress foreground notification: Android
  WorkManager является единственным владельцем, onProgress coalesced и
  последовательные suspend setForeground; монотонный процент до 99,
  100 только после проверки объединённого файла. Collector закрывается и
  завершается перед MediaStore publication; cancel/errors не маскируются.
  Android docs: https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running
  Диагностика run51829919236 показала ACTIVE25, RUNNING, actual notification0.
