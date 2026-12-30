# OpenFlux Android

**Русский** | [English](README.en.md)

Android-клиент для [OpenFlux](https://github.com/wlruscfd/openflux-server) на Kotlin и Jetpack Compose (`minSdk 26`, `targetSdk 35`, встраивает Go-ядро `openflux.aar`). Работает в связке с вашим выходным узлом [openflux-server](https://github.com/wlruscfd/openflux-server) или [openflux-relay](https://github.com/wlruscfd/openflux-relay); серверную инфраструктуру помогает развернуть [openflux-deploy](https://github.com/wlruscfd/openflux-deploy).

## Возможности

- **Два режима работы:** системный VPN (`OpenFluxVpnService`, быстрая плитка `OpenFluxTileService`) или локальный SOCKS5-прокси (по умолчанию `127.0.0.1:1080`, порт настраивается).
- **Раздельное туннелирование:** по приложениям (исключить выбранные / только выбранные) и по доменам/сайтам (`SiteSplitTunnelScreen`).
- **Профили и ссылки:** ручные профили и ключи панели управления, автовыбор живого профиля (`ProfileBalancer`), импорт/экспорт `openflux://import?data=...` и QR-сканер, опциональное E2E-шифрование по токену ключа.
- **Транспорты:** по умолчанию `dion` (`dion_guests` 1–4 потока), а также `mailru`, `mts`, `telemost`, `ktalk`, `cupsonline`, `avito`, `bitrix`, `pruffme`, `ok`, `script` и динамические подписанные пакеты из [openflux-transports](https://github.com/wlruscfd/openflux-transports) (`catalog.json`). Устаревшие типы (`yandex`, `vyandex`/`volga`, `yandex_multistream`, `boards`, `oneme`/`max`, `direct`) отклоняются при импорте и подключении.
- **Развёртывание и капча:** встроенная вкладка SSH-деплоя серверов (через `openflux-deploy`), WebView-решение капчи / вход OK и отправка cookies на выходной узел.

## Быстрый старт и сборка

Требуются Android SDK 35, JDK 17 и готовый `app/app/libs/openflux.aar` (уже присутствует для сборки APK или пересобирается из `server/bridge/`):

```bash
# 1. При изменении Go-ядра пересобрать openflux.aar из ../server
(cd ../server && bash build_android_aar.sh ../app/app/libs)

# 2. Собрать debug APK (app/app/build/outputs/apk/debug/app-debug.apk)
./gradlew :app:assembleDebug
```

Из корня рабочего пространства OpenFlux для воспроизводимой сборки AAR: `./tools/Build-Component.ps1 -Component aar -Source server`. Для release-сборки (`./gradlew :app:assembleRelease`) нужен файл подписи `keystore/keystore.properties` (вне Git).

## Проверка

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest
```

Также пакет DION в assets (`app/app/src/main/assets/transports/dion.flux`) проверяется из [openflux-transports](https://github.com/wlruscfd/openflux-transports): `python tools/check.py --app ../app`.

## Структура

| Путь | Назначение |
| --- | --- |
| `app/src/main/java/org/openflux/app/data/` | Модели профилей (`Profile`, `ProfileDeepLink`), настройки, балансировщик, автообновление транспортов |
| `app/src/main/java/org/openflux/app/vpn/` | VPN/SOCKS5-сервисы, машина состояний подключения, health-check и callback Go-моста |
| `app/src/main/java/org/openflux/app/ui/` | Экраны Jetpack Compose (дом, логи, профили/QR, SSH-деплой, настройки/split-tunnel) |
| `app/src/main/java/org/openflux/app/deploy/` | Клиентский оркестратор SSH-установки VPS |
| `app/src/main/assets/transports/` | Встроенный подписанный пакет `dion.flux` и публичный ключ подписи |
| `app/libs/` | Скомпилированный `openflux.aar` |

## Ограничения

- **IPv4 внутри VPN:** Go `gateway` принимает в gVisor только IPv4 (`TCP`/`UDP` + DNS-перехват); пакеты IPv6 отбрасываются (fail-closed) во избежание утечек мимо туннеля.
- **ABI релизного APK:** `app/build.gradle.kts` ограничивает `ndk.abiFilters` архитектурой `arm64-v8a`.
- **Публичных узлов нет:** нужен собственный выходной узел или рабочая ссылка комнаты/документа. Учёт трафика и управление ключами зависят от панели `controlplane` в `openflux-server`.

## Лицензия и благодарности

GNU General Public License v3.0 or later ([LICENSE](LICENSE), [COPYRIGHT](COPYRIGHT), [NOTICE](NOTICE)). Репозиторий форка: [wlruscfd/openflux-app](https://github.com/wlruscfd/openflux-app); опирается на идеи [damnurmum/OpenFlux-Android](https://github.com/damnurmum/OpenFlux-Android) и ядро [p1neappleXpress/OpenFlux](https://github.com/p1neappleXpress/OpenFlux).
