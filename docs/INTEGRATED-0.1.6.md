# Клипс 0.1.6 — единый проверяемый релиз

Объединяет OpenMemeBand design system, фактическое исправление foreground
notification progress, режим автоматической отправки видимого flow,
media-first ленту, вертикальный Reels-style просмотр и отдельные альбомы.
Публичные .4/.5 не выпускаются; обновление с 0.1.3/code4 на 0.1.6/code7.

- Альбомы: автоматические коллекции только из реальных сохраненных роликов
  по canonical source (YouTube/Instagram/TikTok/Facebook/Другие при наличии).
  Свои альбомы — название, обложка из реальной миниатюры, число видео,
  создание/переименование/защищенное удаление. Одна запись клипа может быть
  в нескольких альбомах; никаких копий MediaStore.
- SQLite v5 migration adds only albums and album_members with composite key,
  unique normalized custom name, foreign keys CASCADE links. Удаление альбома
  только связи; удаление видео удаляет его membership, остальные файлы/история
  не затрагиваются. Add/remove deltas transactional; invalid/deleted clips
  cannot resurrect.
- Альбомы — отдельный root tab. В деталях та же grid/media tile, no queue or
  update banners. В ленте long press, в Reels отдельное действие «В альбом»;
  выбор нескольких пользовательских альбомов, no mixing with share flow.
  Reels vertical swipe uses current filtered or album order.
- Upgrade proof: actual old 0.1.3 source-compatible x86 debug package/code4,
  same ephemeral test signer (not production key), actual MediaStore A/V
  records + prefs, adb install -r code7 (no uninstall/clear), schema4->5,
  verified same URI, title, created, quality, pending, audio/video, preferences;
  new album membership persists and deletion preserves the old media.
  Physical ARM64 production update remains device verification; permanent
  signer checked and never embedded in repo.
