# Клипс 0.1.3: фактическая проверка уведомлений

Android 15 x86_64, page size 4096: GitHub Actions run 51825456370,
commit b42acedfd889fe4b87d8a51576b9ac2491123eb3. Source-built native runtime,
никаких внешних роликов. 38 файлов app/src/main/java, res и manifest совпали
с ARM64 feature branch по Git blob SHA.

* 15 стандартных Android instrumentation cases PASS.
* 3 notification cases PASS: самостоятельный complete+cancel в одном процессе,
  отдельный complete и отдельный active cancel.
* Физическое нажатие видимого системного уведомления, настоящий Android
  chooser и чтение независимым test receiver именно сохранённого content URI
  с read grant, обе дорожки audio/video, отдельный UID.
* Повторная отправка того же URL дедуплицируется во время активной загрузки;
  после завершения и реального WorkInfo terminal новый запрос успешно
  запускается и отменяется действием уведомления.
* Сценарий fallback при запрете notifications и прежние native synthetic A/V
  tests остаются обязательными.
* ARM64 физическое устройство пока не проверено. APK требует постоянную
  подпись и отдельный exact source/notice review перед публикацией.

Internal draft 497585970: JSON asset 942005753 SHA256
33d1f9f900548a9d158f19dfa0b8b4249dd4f84df7ff9e64cb3c1e54082c9631.
Raw asset 942005823 SHA256
7f4fe5cb47e253e6812ac472b2d223ab39127bd6c761d9ebdbe0be4d391577c4.
