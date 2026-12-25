# IPSW iOS 12.5.8 — загрузчик для Android

Android-приложение (Kotlin + Jetpack Compose), которое скачивает оригинальный IPSW
**iOS 12.5.8 (16H88)** для **iPhone 6 Plus (iPhone7,1)**.

- Источник: https://ipsw.me/install/iPhone7,1/16H88/ — приложение берёт со страницы прямую ссылку Apple CDN
  (резерв: `https://updates.cdn-apple.com/2026WinterFCS/fullrestores/047-28560/F34191C2-8CF5-4B8F-BCFB-2BDEEC68D668/iPhone_5.5_12.5.8_16H88_Restore.ipsw`).
- Файл: `iPhone_5.5_12.5.8_16H88_Restore.ipsw`, 3 185 161 646 байт (~2,97 ГиБ).
- Сохранение: в общую папку **«Загрузки»** (`Download/`) через MediaStore (Android 10+; на старых версиях — `Download/`, если выдано разрешение, иначе папка загрузок приложения).
- Докачка по HTTP Range, пауза/продолжение, автоповтор при обрыве соединения, проверка свободного места.
- После загрузки SHA-1 и SHA-256 сверяются с данными ipsw.me; без совпадения файл удаляется.
  - SHA-1: `2e1341e2ced0205fa73dc13e676ec3a680e946e9`
  - SHA-256: `2fffa7ea14ff3ebbac6db8e3589a31f387a45b9ef2f2387767a529f62c122b74`
  - MD5: `7121e33fd451b68fddd45cce4e86f64a`

Приложение **только скачивает IPSW**. Установить прошивку на iPhone можно с компьютера:
Finder / Apple Devices / iTunes (Shift + «Восстановить») или
`idevicerestore -e iPhone_5.5_12.5.8_16H88_Restore.ipsw`.

## Сборка

```sh
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

APK: `app/build/outputs/apk/debug/` и `app/build/outputs/apk/release/`.
Release подписан отладочным ключом (подходит для личной установки, не для Google Play).

## GitHub Actions

Workflow `.github/workflows/android.yml` запускается на каждый push в `main` (и вручную):
собирает debug и release APK, выкладывает их в артефакты `iOS12.5.8-IPSW-Downloader`
и обновляет релиз `v1.0.0` с APK во вложениях.

## Структура

- `app/src/main/java/com/ios12/ipsw/IpswRepository.kt` — получение ссылки/сумм с ipsw.me, HTTP-клиент, SHA-1/SHA-256.
- `app/src/main/java/com/ios12/ipsw/IpswDownloadManager.kt` — загрузка в MediaStore/файл, пауза, докачка, проверка.
- `app/src/main/java/com/ios12/ipsw/MainActivity.kt` — единственный экран на Compose.
