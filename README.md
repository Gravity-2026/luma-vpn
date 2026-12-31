# Luma VPN

Простой Android VPN-клиент для серверов и подписок панели **3x-ui**. Ядро — **sing-box-lx 1.15.0-lx.1-rc.18** (с XHTTP, AmneziaWG и MASQUE). Версия приложения: 1.1.0.

- [Техническое задание](docs/TZ.md)
- Поддерживаемые протоколы: VLESS (TLS/REALITY/Vision/XHTTP/WS/gRPC/HTTP2/HTTPUpgrade/QUIC), VMess, Trojan, Shadowsocks (включая 2022), Hysteria2, Hysteria v1 (базово), TUIC v5, WireGuard, AmneziaWG, MASQUE (формат 3x-ui, HTTP/3 и HTTP/2, Basic-авторизация).
- Подписки 3x-ui (обычный/base64 список ссылок, `vpn://`), заголовки `Subscription-Userinfo`, `Profile-Update-Interval`, `Profile-Title` и др.
- Автообновление подписок: при запуске, возврате в приложение, появлении/смене сети, периодически в фоне (WorkManager, 6 ч), вручную.
- Три темы: «Белая», «Чёрная», «Милая». Главный экран: большая кнопка подключения по центру, карточка профиля под ней.
- Добавление подписки/подключения: QR-код, буфер обмена, ручной ввод.

## Сборка

Требования: JDK 17+ (проверялось на JDK 21), Android SDK с платформами `android-35` и `build-tools;35.0.0`, Gradle 8.11.1 (или Android Studio с поддержкой AGP 8.7.3).

```bash
# указать путь к Android SDK
echo "sdk.dir=/path/to/android-sdk" > local.properties

./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk

./gradlew testDebugUnitTest
```

Файл `app/libs/libbox.aar` (≈114 МБ) не хранится в репозитории из-за ограничения GitHub на размер файла: Gradle сам скачает его из релиза sing-box-lx 1.15.0-lx.1-rc.18 при первой сборке. Заменять ядро официальным sing-box нельзя. Для сборки нужен доступ в интернет.

Release-сборка подписана локальным debug-ключом, чтобы APK можно было установить напрямую. Для публикации в магазине приложений замените ключ на свой.

## Ограничения v1.0

- Не поддерживаются: MTProto (`tg://proxy`), MASQUE WARP-ссылки с ключами ECDSA, JSON-подписки Xray и Clash/Mihomo YAML, mKCP, TCP с `headerType=http`, Hysteria2 `obfs=gecko`.
- Ключи и ссылки хранятся в локальном JSON без шифрования.
- Нет раздельного туннелирования по приложениям.

## Состояние проверки

- `assembleDebug` — успешно, APK собран.
- `testDebugUnitTest` — 21 тест, 0 ошибок (включая MASQUE h3/h2).
- 12 сгенерированных конфигураций прошли `sing-box-lx check` 1.15.0-lx.1-rc.18.
- Работа VPN-туннеля, QR-сканера, буфера обмена и интерфейса на реальном устройстве/эмуляторе **не проверялась** в среде сборки.
