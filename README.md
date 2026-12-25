# IPSW iOS 12.5.8 — загрузчик + эмулятор (симуляция) для Android

Android-приложение (Kotlin + Jetpack Compose), которое:
- скачивает оригинальный IPSW **iOS 12.5.8 (16H88)** для **iPhone 6 Plus (iPhone7,1)**;
- проверяет SHA-1/SHA-256;
- позволяет **импортировать IPSW** и читает из него `BuildManifest.plist` (версия/сборка/устройство);
- запускает **симулятор интерфейса iOS 12.5.8** (экран блокировки, домашний экран, встроенные демо-приложения);
- позволяет импортировать `.ipa` файлы: читает `Info.plist` и иконку, показывает приложение на домашнем экране и открывает его в демо-режиме.

## Важно (честно)

Это **не** настоящий запуск iOS/IPA-бинарей на Android. Реальное выполнение невозможно без ядра iOS, драйверов Apple, подписи и среды UIKit/Metal. Приложение делает симуляцию интерфейса и инспекцию реальных файлов IPSW/IPA.

## IPSW

- Источник: https://ipsw.me/install/iPhone7,1/16H88/ (прямая ссылка Apple CDN берётся автоматически)
- Файл: `iPhone_5.5_12.5.8_16H88_Restore.ipsw`, 3 185 161 646 байт (~2,97 ГиБ)
- SHA-1: `2e1341e2ced0205fa73dc13e676ec3a680e946e9`
- SHA-256: `2fffa7ea14ff3ebbac6db8e3589a31f387a45b9ef2f2387767a529f62c122b74`

## Сборка

```sh
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

APK: `app/build/outputs/apk/debug/` и `app/build/outputs/apk/release/`.

## GitHub Actions

Workflow `.github/workflows/android.yml` собирает debug/release APK на push в `main` и публикует их в релиз.
