# Техническая проверка перед публикацией Клипса 0.1.3

Шаблон evidence оставляет SHA/размер подписанного APK и SHA AndroidManifest.xml
пустыми до фактической офлайн-подписи владельцем/его уполномоченным агентом.
Вписать только измеренные значения, затем проверить ВСЕ реальные файлы.

```bash
python3 scripts/check-selfbuilt-public-source-0.1.3.py \
  --evidence selfbuilt-release-0.1.3-evidence.json \
  --parts /path/to/parts --apk Klips-0.1.3.apk \
  --unsigned Klips-arm64-release-unsigned.apk --apksigner /path/to/official/apksigner.jar
```

Команда без --approval обязана закончиться PUBLIC RELEASE BLOCKED после
верификации технических доказательств. Владелец отдельно подтверждает
публикацию именно новой версии и accompanying source; согласие на 0.1.2 не
переиспользуется. Для публикации нужно подставить approval record,
привязанный к exact version, appCommit, SHA подписанного APK и SHA evidence,
с approvedAction "publish exact Klips 0.1.3 and accompanying source".
Никакого утверждения личной байт-проверки владельцем, если он проверил только
техническое резюме.

Точные native source и graphics source уже опубликованы вместе с 0.1.2:
их неизменённые байты, fresh app source и fresh notices 0.1.3 проверяются
по полной хеш-схеме. Native archive/patches and dependency notices проверены
предыдущей фактической ревизией; direct notification tests now 3/3 и прежние
стандартные 15/15 x86 Android 15. ARM64 hardware runtime not tested.
