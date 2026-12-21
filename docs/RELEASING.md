# Публикация обновлений GLWARP

Встроенная проверка обновлений в «Настройки → Приложение → Обновления» обращается к
публичному GitHub-репозиторию `skywhyzer/GLWARP`.

## Текущая версия

- `versionName = "0.0.1"` (`val appVersionName` в `app/build.gradle.kts`)
- `versionCode = 1`
- Перед каждым новым релизом увеличивайте `versionName` (например `0.0.2`) и обязательно
  `versionCode` на единицу.

## Правило релиза

1. Поднимите версию в `app/build.gradle.kts` (`appVersionName` и `versionCode`).
2. Закоммитьте изменения и создайте тег вида `v0.0.1` (тег должен совпадать с
   `v${appVersionName}` — это проверяет GitHub Actions).
3. Отправьте тег: `git push origin v0.0.1`.
4. Workflow `.github/workflows/release.yml` соберёт подписанный **universal APK**
   (все ABI в одном файле: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), проверит
   подпись и создаст GitHub Release с ассетом:
   ```text
   GLWARP v0.0.1.apk
   ```
   То есть имя файла всегда `GLWARP v<versionName>.apk`.
5. В описании релиза укажите изменения — приложение покажет их в карточке обновления.

## Подпись release-сборки

Для обновлений нужен постоянный release-ключ: Android не даст установить APK с другой
подписью поверх старой версии. Файлы `keystore/` и `keystore.properties` добавлены в
`.gitignore` и не должны попадать в репозиторий.

Локальная сборка: создайте `keystore/glwarp-release.jks` и `keystore.properties`:
```properties
storeFile=keystore/glwarp-release.jks
storePassword=...
keyAlias=glwarp
keyPassword=...
```

Для GitHub Actions добавьте секреты репозитория:
- `RELEASE_KEYSTORE_BASE64` — base64-содержимое `glwarp-release.jks`
  (`[Convert]::ToBase64String([IO.File]::ReadAllBytes("keystore/glwarp-release.jks"))`);
- `RELEASE_KEYSTORE_PASSWORD`;
- `RELEASE_KEY_ALIAS`;
- `RELEASE_KEY_PASSWORD`.

**Обязательно сохраните резервную копию keystore и паролей**: без них вы не сможете
выпускать обновления для уже установленной версии.

## Как работает автоустановка

- `GET https://api.github.com/repos/skywhyzer/GLWARP/releases?per_page=10` — выбирается
  последний стабильный не-draft релиз; если стабильных нет, берётся последний не-draft.
- Версия из `tag_name` сравнивается с `versionName` (`AppVersionComparator`).
- Кнопка «Скачать и установить» скачивает первый `.apk`-ассет релиза (то есть
  `GLWARP vX.Y.Z.apk`), показывает прогресс и позволяет отменить загрузку.
- Перед установкой проверяются:
  - SHA-256 из поля `digest` ассета, если GitHub его вернул;
  - имя пакета (`com.glwarp.app`) и то, что `versionCode` в APK больше установленного;
  - совпадение подписи APK с подписью установленного приложения.
- Затем открывается системный установщик Android. На Android 8+ требуется разрешение
  «Установка неизвестных приложений» для GLWARP — приложение само откроет нужный экран
  настроек и продолжит установку после возвращения.
- Полностью автоматическая (без подтверждения) установка невозможна без root/device-owner:
  это ограничение Android. Если релизов ещё нет, проверка смотрит теги репозитория.

## Google Play Защита

Убрать проверку Play Защиты из кода приложения нельзя — это системный механизм Google.
Что сделано, чтобы снизить риск блокировки и предупреждений:

- release-сборка подписывается постоянным release-ключом (не debug), `debuggable = false`;
- включены R8 (`isMinifyEnabled`) и удаление неиспользуемых ресурсов (`isShrinkResources`);
- из нативных библиотек удалены отладочные символы;
- APK перед установкой проверяется по SHA-256, `versionCode` и подписи;
- `targetSdk = 35`, установка идёт через штатный системный установщик Android.

Play Protect всё равно может показать стандартное предупреждение для APK не из Google Play.
При первом переходе со старой debug-сборки на release-подпись Android потребует удалить
приложение и установить релиз вручную — дальше обновления ставятся поверх без удаления.
