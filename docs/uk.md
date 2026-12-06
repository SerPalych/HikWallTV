<p align="center"><img src="../app/src/main/res/drawable-xhdpi/hikwall_banner.png" width="200" alt="HikWall TV"></p>

<h1 align="center">HikWall TV</h1>

<p align="center"><strong>HikWall TV показує камери Hikvision наживо та відтворює записи з реєстратора на Android TV. Застосунок підключається до реєстратора за нативним протоколом Hikvision SDK. Для керування достатньо пульта.</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android_TV-10%2B-367D49" alt="Android TV 10+">
  <img src="https://img.shields.io/badge/ARM-armeabi--v7a-366695" alt="armeabi-v7a">
  <img src="https://img.shields.io/badge/i18n-17-7355A4" alt="17">
  <a href="../LICENSE"><img src="https://img.shields.io/badge/License-0BSD-AD7215" alt="0BSD"></a>
</p>

<p align="center"><a href="../README.md">English</a> · <strong>Українська</strong> · <a href="ar.md">العربية الفصحى</a> · <a href="ar-EG.md">مصري</a> · <a href="bn.md">বাংলা</a> · <a href="de.md">Deutsch</a> · <a href="es.md">Español</a> · <a href="fr.md">Français</a> · <a href="hi.md">हिन्दी</a> · <a href="id.md">Bahasa Indonesia</a> · <a href="ja.md">日本語</a> · <a href="mr.md">मराठी</a> · <a href="pcm.md">Naijá Pidgin</a> · <a href="pl.md">Polski</a> · <a href="pt.md">Português</a> · <a href="ur.md">اردو</a> · <a href="zh.md">简体中文</a></p>

<p align="center">
  <a href="https://github.com/SerPalych/HikWallTV/releases/latest/download/HikWallTV.apk"><img src="https://img.shields.io/badge/%D0%97%D0%B0%D0%B2%D0%B0%D0%BD%D1%82%D0%B0%D0%B6%D0%B8%D1%82%D0%B8%20APK-236BC1?style=for-the-badge" alt="Завантажити APK"></a>
  <a href="#setup"><img src="https://img.shields.io/badge/%D0%92%D1%81%D1%82%D0%B0%D0%BD%D0%BE%D0%B2%D0%BB%D0%B5%D0%BD%D0%BD%D1%8F-465366?style=for-the-badge" alt="Встановлення"></a>
</p>

## Шукаєте iVMS-4200 чи Hik-Connect для Android TV?

HikWall TV — незалежний клієнт для камер Hikvision на Android TV. Якщо ви шукаєте iVMS 4200 чи HikConnect для перегляду з пульта, тут можна дивитися камери наживо й відтворювати записи. Застосунок підключається напряму до доступного реєстратора або камери за обліковими даними пристрою та портом SDK.

## Вибір мови

Під час першого запуску виберіть мову або **Використовувати мову телевізора**. Якщо серед мов телевізора немає підтримуваної, застосунок використовує англійську. Змінити вибір можна у **Меню → Налаштування → Мова**. Оновлення поверх попередньої версії зберігає ваші реєстратори й папки.

<a id="setup"></a>

## Встановлення

1. Завантажте APK зі [сторінки релізів](https://github.com/SerPalych/HikWallTV/releases).
2. Відкрийте APK файловим менеджером на телевізорі. Якщо Android попросить дозвіл на встановлення, надайте його цьому файловому менеджеру.
3. Запустіть **HikWall TV → Меню → Пошук пристроїв**. Виберіть камеру або реєстратор і введіть облікові дані самого пристрою. Після входу застосунок імпортує канали реєстратора у власну папку.

Для віддаленого реєстратора виберіть **Додати реєстратор вручну**. Вкажіть доступну з телевізора IPv4-адресу або домен і порт SDK, налаштований для цього підключення. Стандартний порт — `8000`.

Збірка призначена для Android TV 10 або новішої версії з підтримкою 32-бітних застосунків ARM (`armeabi-v7a`). Ідентифікатор для встановлення та оновлень — `ua.kts.hikwalltv`.

## Перегляд із пульта

- **Наживо.** Виберіть реєстратор або папку на лівій панелі. Галочки визначають, які камери потрапляють у сітку. У папку можна додавати камери з різних реєстраторів.
- **Потік і звук.** За замовчуванням сітка використовує додатковий потік, а одна камера — основний. Утримуйте **OK** на камері, щоб вибрати потік, налаштувати звук або відкрити архів.
- **Архів.** Виберіть дату в календарі або переміщуйтеся по часовій шкалі пультом. Можна призупинити відтворення, перейти на п’ять секунд і переглядати кілька камер синхронно. Доступність записів, звуку й позначок руху залежить від даних реєстратора.

Наживо або в архіві утримуйте **OK** на кадрі й виберіть **На весь екран**. Натисніть **Назад**, щоб повернутися до попереднього вигляду.

## Дані на телевізорі

Адреси пристроїв, назви камер і папки зберігаються локально. Якщо ввімкнути **Запам’ятати пароль на цьому ТВ**, застосунок шифрує дані входу за допомогою AES-GCM із ключем в Android Keystore.

## Локальна збірка

Потрібні JDK 17, Android SDK Platform 34 і Build Tools 34.0.0. Поточна збірка призначена для Android 10 або новішого з підтримкою `armeabi-v7a`.

1. Вкажіть шлях до Android SDK через `ANDROID_HOME` або `sdk.dir` у локальному файлі `local.properties`.
2. З Android SDK 6.1.9.5 build 20220614 скопіюйте в `app/libs/` файл `HCNetSDK.jar` та файл `PlayerSDK_hcnetsdk.jar` під назвою `PlayerSDK.jar`. Додайте `AudioEngineSDK.jar`, `jna-5.17.0.aar` (Android AAR з Maven Central), `libvlc-all-3.6.5.aar`, `javacv-1.5.8.jar`, `javacpp-1.5.8.jar` і `ffmpeg-5.1.2-1.5.8.jar`. [Комплект Network SDK для Android](https://www.hikmicrotech.com/en_us/support/download-center/tool/)
3. У `app/src/main/jniLibs/armeabi-v7a/` помістіть відповідні нативні бібліотеки Hikvision, JavaCPP та FFmpeg разом з їхніми залежностями. Точні назви й контрольні суми файлів для перевіреної збірки наведено у [переліку залежностей](../dependencies.sha256).
4. З кореня проєкту виконайте `.\gradlew.bat assembleDebug` у Windows або `sh gradlew assembleDebug` у Linux чи macOS.

APK з’явиться у `app/build/outputs/apk/debug/app-debug.apk`. Для використання сторонніх SDK і бібліотек діють умови їхніх постачальників.

## Ліцензія

Авторський код і документація HikWall TV доступні за [ліцензією 0BSD](../LICENSE). Їх можна використовувати, змінювати й поширювати з будь-якою метою, зокрема комерційною. Для сторонніх компонентів діють власні ліцензії.
