# Сборка
Структура проекта повторяет образец xzprimer (buildscript + AGP 8.12.0, Gradle wrapper 8.13, compileSdk/targetSdk 35).
1. Откройте папку nexus как проект в Android IDE (local.properties и gradle.properties — как в образце).
2. Build -> Build APK, установите APK.
3. Сохраните свой Master Prompt в корень проекта как PROJECT_SPEC.md.
Если сборка падает — пришлите текст ошибки целиком.

## Release-сборка
Release подписывается отладочным ключом (signingConfig signingConfigs.debug в app/build.gradle), поэтому APK устанавливается на телефон. Для публикации в магазин понадобится собственный ключ.
Файл: app/build/outputs/apk/release/app-release.apk (без слова unsigned в имени).
