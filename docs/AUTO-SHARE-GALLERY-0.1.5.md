# Клипс 0.1.5: лента и автоматическая отправка

Принципы ленты (не копирование внешнего UI): Apple Photos
https://support.apple.com/guide/iphone/iph7d24753a5/ios
https://support.apple.com/guide/iphone/sort-and-filter-the-photo-library-iph2e66e2f2c/ios.
Дизайн остается OpenMemeBand, опенсорс и лицензии .4 неизменны.

- Плотная компактная квадратная сетка; крупный режим сохраняет пропорции.
  Даты добавления (Сегодня/Вчера/дата), newest/oldest; сортировка названиями
  плоская. Фильтры источников по canonical URL, поиск по названию и источнику,
  опции по требованию, выбранное сохраняется. Никаких названий под каждой
  миниатюрой; название доступно TalkBack/поиску, источник слева сверху,
  длительность справа снизу. Long-press/context menu для действий, явное
  подтверждение удаления. Состояние сетки сохраняется при preview.
- Просмотр: вертикальный snap как Reels в порядке текущей фильтрованной ленты.
  VerticalPager, только settled page владеет VideoView; соседние страницы
  показывают локальные thumbnails, при drag прежний decoder освобождается.
  Auto-loop, tap pause/resume, back в сохранённую позицию ленты, no crop,
  нижняя подпись источника/времени/названия, справа компактные share/more,
  без счётчиков/социальных функций. Доступные previous/next actions,
  сохранение текущего id/позиции/паузы при recreation.
- По умолчанию «Сразу поделиться»: после явного системного Share с валидной
  ссылкой и согласием сразу ставим в очередь, передаем durable queue ID в
  обычный компактный full-screen Activity (не overlay). Прогресс и отмена.
  Автозапуск chooser только когда Activity RESUMED, фокус фактический,
  устройство интерактивно и разблокировано, видео готово и со звуком.
- «Загрузка в фоне»: проверенный .3/.4 no-display путь, возвращает исходное
  приложение, уведомление по завершении. Когда видимый flow ушел в фон,
  автоматическое открытие выключено; notification PendingIntent direct
  activity остаётся явным пользовательским action. Никаких background launches.
- Durable claim share_pending в существующей SQLite схеме предотвращает
  повторный chooser при rotation/двух Activity/notification race; failure
  восстанавливает pending, при process death после claim файл остаётся доступен
  явной отправкой через галерею. ViewModel сохраняет решение при configuration
  change, новый процесс не восстанавливает автоматически ранее разрешённый launch.
  Беззвучный источник требует явного выбора. История/медиа/настройки сохраняются.
- Альбомы — отдельная .6, не смешивать с лентой/share-flow.

Проверки: строгие routing/foreground guards, chronology source filtering,
actual preview swipe/recreation, foreground automatic chooser actual receiver
URI/audio/video/source return, delayed background no launch, explicit cancel,
legacy background notification actual tap & active progress/cancel. Только
локальные синтетические видео; реальный вход/DRM/чужой медиаконтент не загружаются.
